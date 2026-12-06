package com.pixelclawd.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

class ClawdAccessibilityService : AccessibilityService() {

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    @Volatile
    private var scanScheduled = false

    private val scanRunnable = Runnable {
        scanScheduled = false
        collectPlatforms()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        workerThread = HandlerThread("ClawdAccWorker").apply { start() }
        workerHandler = Handler(workerThread!!.looper)
        PlatformRegistry.isAccessibilityConnected = true
        val dm = resources.displayMetrics
        PlatformRegistry.screenWidth = dm.widthPixels
        PlatformRegistry.screenHeight = dm.heightPixels
        workerHandler?.post(scanRunnable)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null) {
            when (event.eventType) {
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                    PlatformRegistry.lastTypingTimeMs = SystemClock.uptimeMillis()
                }
                AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                    if (event.packageName?.toString() != packageName) {
                        PlatformRegistry.lastNotificationTimeMs = SystemClock.uptimeMillis()
                    }
                }
            }
        }
        val h = workerHandler ?: return
        if (!scanScheduled) {
            scanScheduled = true
            h.postDelayed(scanRunnable, 120L)
        }
    }

    override fun onInterrupt() {
        PlatformRegistry.isAccessibilityConnected = false
        PlatformRegistry.isKeyboardVisible = false
    }

    override fun onDestroy() {
        workerHandler?.removeCallbacks(scanRunnable)
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        PlatformRegistry.isAccessibilityConnected = false
        PlatformRegistry.isKeyboardVisible = false
        PlatformRegistry.platforms = emptyList()
        super.onDestroy()
    }

    private fun collectPlatforms() {
        val result = ArrayList<Rect>(64)
        val screenW = PlatformRegistry.screenWidth.coerceAtLeast(320)
        val screenH = PlatformRegistry.screenHeight.coerceAtLeast(480)
        var keyboardOpen = false

        try {
            val allWindows = windows
            if (!allWindows.isNullOrEmpty()) {
                val sorted = allWindows.sortedByDescending { it.layer }
                val occluders = ArrayList<Rect>()

                for (win in sorted) {
                    if (win.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        keyboardOpen = true
                        val kbBounds = Rect()
                        win.getBoundsInScreen(kbBounds)
                        if (kbBounds.width() > 100 && kbBounds.height() > 100) {
                            result.add(kbBounds)
                            occluders.add(kbBounds)
                        }
                        continue
                    }

                    val root = win.root ?: continue
                    val pkg = root.packageName?.toString()
                    if (pkg == packageName) continue

                    val winBounds = Rect()
                    win.getBoundsInScreen(winBounds)

                    if (win.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                        win.type == AccessibilityWindowInfo.TYPE_SYSTEM ||
                        win.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                    ) {
                        traverseNode(root, result, occluders, screenW, screenH, depth = 0, insideClickable = false)
                    }

                    if (winBounds.width() > 80 && winBounds.height() > 80 &&
                        !(winBounds.width() > screenW * 0.95f && winBounds.height() > screenH * 0.95f)
                    ) {
                        occluders.add(winBounds)
                    }
                }
            } else {
                val root = rootInActiveWindow
                if (root != null && root.packageName?.toString() != packageName) {
                    traverseNode(root, result, emptyList(), screenW, screenH, depth = 0, insideClickable = false)
                }
            }
        } catch (_: Throwable) {
        }

        PlatformRegistry.isKeyboardVisible = keyboardOpen
        PlatformRegistry.platforms = result
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        out: MutableList<Rect>,
        occluders: List<Rect>,
        screenW: Int,
        screenH: Int,
        depth: Int,
        insideClickable: Boolean
    ) {
        if (depth > 22 || out.size >= 85) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val w = rect.width()
        val h = rect.height()

        var addedThisNode = false
        val isScrollableContainer = node.isScrollable
        val cls = node.className?.toString() ?: ""

        val isOuterInteractive =
            !isScrollableContainer &&
                (node.isClickable ||
                    node.isLongClickable ||
                    node.isCheckable ||
                    cls.contains("Menu", ignoreCase = true) ||
                    cls.contains("Button", ignoreCase = true) ||
                    cls.contains("Card", ignoreCase = true))

        if (!insideClickable && w >= 56 && h >= 28 && rect.top >= 60 && rect.bottom <= screenH) {
            val isFullScreenContainer = w > screenW * 0.90f && h > screenH * 0.65f
            if (!isFullScreenContainer && !isCoveredByPopup(rect, occluders)) {
                val isLeafBubble =
                    !isScrollableContainer &&
                        node.childCount in 0..3 &&
                        (!node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()) &&
                        h in 32..(screenH / 2)

                if (isOuterInteractive || isLeafBubble) {
                    out.add(rect)
                    addedThisNode = true
                }
            }
        }

        val childInsideClickable = insideClickable || (addedThisNode && isOuterInteractive)
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            traverseNode(child, out, occluders, screenW, screenH, depth + 1, childInsideClickable)
        }
    }

    private fun isCoveredByPopup(rect: Rect, occluders: List<Rect>): Boolean {
        if (occluders.isEmpty()) return false
        val cx = rect.centerX()
        val cy = rect.centerY()
        for (occ in occluders) {
            if (occ.contains(cx, cy)) return true
        }
        return false
    }
}
