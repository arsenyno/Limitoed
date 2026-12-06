package com.pixelclawd.overlay

import android.graphics.Rect

object PlatformRegistry {
    @Volatile
    var platforms: List<Rect> = emptyList()

    @Volatile
    var isAccessibilityConnected: Boolean = false

    @Volatile
    var isKeyboardVisible: Boolean = false

    @Volatile
    var lastTypingTimeMs: Long = 0L

    @Volatile
    var lastNotificationTimeMs: Long = 0L

    @Volatile
    var screenWidth: Int = 1080

    @Volatile
    var screenHeight: Int = 1920
}
