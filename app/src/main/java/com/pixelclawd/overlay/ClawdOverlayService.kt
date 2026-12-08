package com.pixelclawd.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * [AI / DEV ARCHITECTURE NOTE — ClawdOverlayService.kt]
 * Главный Foreground-сервис оверлея. Управляет двумя окнами WindowManager:
 * 1. [clawdView] — полноэкранный прозрачный слой отрисовки (FLAG_NOT_TOUCHABLE | FLAG_LAYOUT_NO_LIMITS).
 * 2. [touchView] — компактное интерактивное окно размером со спрайт Клодика, перехватывающее тапы,
 *    удержание (приплющивание -> поглаживание) и перетаскивание/бросок.
 *
 * КЛЮЧЕВЫЕ МЕХАНИЗМЫ И ОСОБЕННОСТИ РЕАЛИЗАЦИИ:
 * - Реальные размеры экрана ([updateScreenDimensions]): используются `currentWindowMetrics` (API 30+) или
 *   `defaultDisplay.getRealMetrics`, а также обрабатывается [onConfigurationChanged] и смена ориентации
 *   прямо в игровом цикле [tick], чтобы при открытии горизонтальных приложений Клодик не улетал за экран.
 * - Нижняя граница пола (`floorY`): вычисляется от реального низа экрана (`screenH - feetOffset - config.bottomFloorMarginPx`),
 *   что позволяет Клодику сидеть прямо на самой нижней грани дисплея (при отступе 0).
 * - Защита от выключенного экрана и карманной тряски ([onSensorChanged]): проверяется `powerManager.isInteractive`,
 *   а также сбрасывается дельта акселерометра после долгого простоя, чтобы телефон не вибрировал в кармане.
 * - Зона клавиатуры ([getEffectiveFloorY] и фильтрация платформ): если `config.avoidKeyboardEnabled == true`
 *   и `PlatformRegistry.isKeyboardVisible == true`, пол поднимается выше клавиатуры (оценивается по нижним
 *   платформам/окнам или ~42% высоты экрана), а платформы внутри зоны клавиатуры игнорируются.
 * - Злость и приплющивание: при `ACTION_DOWN` включается `setTouchSquash(true)` (кадр `jump_front/9.png`);
 *   при начале движения (`isDragging`) или поглаживания (`isPetting`) приплющивание снимается. Счётчик
 *   `consecutiveLowTapCount` сбрасывается при срабатывании злости или высоком прыжке.
 */
class ClawdOverlayService : Service(), SensorEventListener {

    private lateinit var windowManager: WindowManager
    private lateinit var clawdView: ClawdSpriteView
    private lateinit var touchView: View
    private lateinit var touchParams: WindowManager.LayoutParams
    private var powerManager: PowerManager? = null
    private val handler = Handler(Looper.getMainLooper())

    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private var lastAccelX = 0f
    private var lastAccelY = 0f
    private var lastAccelZ = 0f
    private var hasAccelBaseline = false
    private var lastAccelEventMs = 0L
    private var lastShakeTimeMs = 0L

    private var screenW = 1080
    private var screenH = 1920
    private val canvasLoc = IntArray(2)

    private var config = ClawdBehaviorConfig()

    private var posX = 300f
    private var posY = 400f
    private var vx = 180f
    private var vy = 0f
    private var gravityPx = 1500f

    private var isGrounded = false
    private var isThrown = false
    private var climbGraceTimer = 0f
    private var currentPlatform: Rect? = null
    private var pendingClimbPlatform: Rect? = null
    private var pendingClimbTargetPosY: Float? = null

    private var isWalking = true
    private var actionTimer = 2.6f
    private var randomJumpTimer = 6.0f
    private var idlePhraseTimer = 7.5f

    private var isDragging = false
    private var isPetting = false
    private var hasBounced = false
    private var touchStartX = 0f
    private var touchStartY = 0f
    private var lastTouchRawX = 0f
    private var lastTouchRawY = 0f
    private var lastTouchMoveMs = 0L
    private var petHeartAccum = 0f
    private var petVibAccum = 0f
    private var dragStartPosX = 0f
    private var dragStartPosY = 0f
    private var velocityTracker: VelocityTracker? = null

    // Счётчик частых одиночных нажатий без высокого прыжка (после 5 нажатий на 6-е Клодик злится)
    private var consecutiveLowTapCount = 0
    private var lastLowTapTimeMs = 0L
    private var touchDownWasJumpBusy = false

    private var lastFrameMs = 0L
    private var lastTouchSyncX = -9999
    private var lastTouchSyncY = -9999

    private val startPettingRunnable = Runnable {
        if (!isDragging && !clawdView.isJumpBusy()) {
            isPetting = true
            isWalking = false
            consecutiveLowTapCount = 0
            petHeartAccum = 0.65f
            petVibAccum = 0.65f
            clawdView.setTouchSquash(false)
            clawdView.setPetting(true, 1.0f)
            clawdView.spawnHeartBurst(2)
            triggerHaptic(config.vibPetMs)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs) / 1000f).coerceIn(0.004f, 0.05f)
            lastFrameMs = now

            // Отслеживаем поворот экрана (в т.ч. когда горизонтальное приложение меняет ориентацию)
            updateScreenDimensions(clampPosition = true)

            if (climbGraceTimer > 0f) {
                climbGraceTimer -= dt
            }

            val climbCompleted = clawdView.stepAnimation(dt)
            if (climbCompleted && pendingClimbTargetPosY != null) {
                posY = pendingClimbTargetPosY!!
                currentPlatform = pendingClimbPlatform
                isGrounded = true
                isThrown = false
                vy = 0f
                hasBounced = false
                climbGraceTimer = 0.45f
                pendingClimbTargetPosY = null
                pendingClimbPlatform = null
                clawdView.setFallingState(false)
            }

            if (isPetting) {
                petHeartAccum += dt * 1.4f
                if (petHeartAccum >= 1.0f) {
                    petHeartAccum -= 1.0f
                    clawdView.spawnHeartBurst(1)
                }
                petVibAccum += dt * 2.2f
                if (petVibAccum >= 1.0f) {
                    petVibAccum -= 1.0f
                    triggerHaptic(config.vibPetMs)
                }
            } else if (!isDragging) {
                stepPhysics(dt)
            }

            clawdView.getLocationOnScreen(canvasLoc)
            clawdView.drawX = posX - canvasLoc[0]
            clawdView.drawY = posY - canvasLoc[1]
            clawdView.invalidate()

            syncTouchTarget()
            handler.postDelayed(this, 16L)
        }
    }

    /**
     * Обновляет реальные размеры экрана (с учётом поворота в ландшафт и системных панелей).
     * При смене размеров или ориентации удерживает Клодика внутри видимых границ экрана.
     */
    private fun updateScreenDimensions(clampPosition: Boolean) {
        if (!::windowManager.isInitialized) return
        val newW: Int
        val newH: Int
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            newW = bounds.width()
            newH = bounds.height()
        } else {
            val size = Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay?.getRealSize(size)
            if (size.x > 0 && size.y > 0) {
                newW = size.x
                newH = size.y
            } else {
                val dm = resources.displayMetrics
                newW = dm.widthPixels
                newH = dm.heightPixels
            }
        }

        if (newW > 0 && newH > 0 && (newW != screenW || newH != screenH)) {
            screenW = newW
            screenH = newH
            PlatformRegistry.screenWidth = screenW
            PlatformRegistry.screenHeight = screenH

            if (clampPosition && ::clawdView.isInitialized) {
                val bodyW = clawdView.bodyWidth()
                val feetOffset = clawdView.feetOffsetFromTop()
                val minX = 4f
                val maxX = (screenW - bodyW - 4f).coerceAtLeast(minX)
                val maxY = (screenH - feetOffset - config.bottomFloorMarginPx).coerceAtLeast(40f)
                posX = posX.coerceIn(minX, maxX)
                posY = posY.coerceIn(40f, maxY)
                currentPlatform = null
                pendingClimbPlatform = null
                pendingClimbTargetPosY = null
                lastTouchSyncX = -9999
                lastTouchSyncY = -9999
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateScreenDimensions(clampPosition = true)
    }

    private fun triggerHaptic(durationMs: Int) {
        // Не вибрируем, если экран выключен или виброотклик отключён в настройках
        if (!config.vibrationEnabled || durationMs <= 0) return
        if (powerManager?.isInteractive == false) return
        ClawdVibrator.vibrate(this, durationMs)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return

        // Игнорируем тряску, когда экран телефона выключен (защита от вибрации и подпрыгиваний в кармане)
        if (powerManager?.isInteractive == false) {
            hasAccelBaseline = false
            return
        }

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val now = SystemClock.uptimeMillis()

        // Если давно не было замеров (например, после разблокировки экрана), обновляем базовую точку без рывка
        if (!hasAccelBaseline || now - lastAccelEventMs > 400L) {
            lastAccelX = x
            lastAccelY = y
            lastAccelZ = z
            lastAccelEventMs = now
            hasAccelBaseline = true
            return
        }
        lastAccelEventMs = now

        if (now - lastShakeTimeMs > 650L) {
            val deltaX = x - lastAccelX
            val deltaY = y - lastAccelY
            val deltaZ = z - lastAccelZ
            val speed = hypot(hypot(deltaX, deltaY), deltaZ)

            // Порог тряски повышен до 19.5f, чтобы обычная ходьба с телефоном не подбрасывала Клодика
            if (speed > 19.5f) {
                lastShakeTimeMs = now
                handler.removeCallbacks(startPettingRunnable)
                isPetting = false
                clawdView.setTouchSquash(false)
                clawdView.setPetting(false)

                val launchVx = if (config.newPhysicsEnabled) {
                    -x * 220f
                } else {
                    (-x * 160f).coerceIn(-2800f, 2800f)
                }
                val launchVy = if (config.newPhysicsEnabled) {
                    y * 160f - 1100f
                } else {
                    (y * 120f - 900f).coerceIn(-3000f, 1500f)
                }
                vx = launchVx
                vy = launchVy
                isThrown = true
                hasBounced = true
                isGrounded = false
                currentPlatform = null
                pendingClimbPlatform = null
                pendingClimbTargetPosY = null
                isWalking = false
                clawdView.setWalking(false, vx >= 0f)
                clawdView.clearJumpState()
                clawdView.setFallingState(true, vx)
            }
        }
        lastAccelX = x
        lastAccelY = y
        lastAccelZ = z
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun sayActionPhrase(type: PhraseRepository.ActionType) {
        if (!config.phrasesEnabled) return
        val phrase = PhraseRepository.pickRandom(this, type, clawdView.getCurrentPhrase())
        if (!phrase.isNullOrBlank()) {
            clawdView.showPhrase(phrase, config.phraseShowDurationSec)
        }
    }

    private fun syncTouchTarget() {
        val targetX = (posX - canvasLoc[0]).toInt()
        val targetY = (posY - canvasLoc[1]).toInt()
        if (abs(targetX - lastTouchSyncX) >= 4 || abs(targetY - lastTouchSyncY) >= 4) {
            lastTouchSyncX = targetX
            lastTouchSyncY = targetY
            touchParams.x = targetX
            touchParams.y = targetY
            try {
                windowManager.updateViewLayout(touchView, touchParams)
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Возвращает Y-координату верхней границы клавиатуры (если включён запрет зоны клавиатуры и она открыта).
     */
    private fun getKeyboardSafeCeilingY(): Float? {
        if (!config.avoidKeyboardEnabled || !PlatformRegistry.isKeyboardVisible) return null
        // Стандартная высота клавиатуры ~40-44% высоты экрана; если внизу экрана есть платформы приложения,
        // берём самую нижнюю из них в районе середины экрана как границу над клавиатурой.
        val defaultKbTop = screenH * 0.56f
        val appBottomPlat = PlatformRegistry.platforms
            .filter { it.bottom in (screenH * 0.42f).toInt()..(screenH * 0.68f).toInt() && it.width() >= screenW * 0.5f }
            .maxByOrNull { it.bottom }
        return appBottomPlat?.bottom?.toFloat() ?: defaultKbTop
    }

    private fun findReachablePlatformDirectlyAbove(): Rect? {
        val platforms = PlatformRegistry.platforms
        if (platforms.isEmpty()) return null

        val kbTopY = getKeyboardSafeCeilingY()
        val feetOffset = clawdView.feetOffsetFromTop()
        val bodyW = clawdView.bodyWidth()
        val bodyCenterX = posX + clawdView.bodyLeftOffset() + bodyW / 2f
        val currentFeetY = posY + feetOffset

        val minClimbPx = 2.5f * config.pixelSize
        val maxClimbPx = (config.jumpHeightMaxPx.coerceAtLeast(16) + 8) * config.pixelSize.toFloat()

        var bestRect: Rect? = null
        var bestDelta = Float.MAX_VALUE

        for (rect in platforms) {
            if (kbTopY != null && rect.top >= kbTopY - 4f) continue
            if (bodyCenterX < rect.left + 6f || bodyCenterX > rect.right - 6f) continue
            val cur = currentPlatform
            if (cur != null && abs(cur.top - rect.top) <= 12) continue

            val deltaUp = currentFeetY - rect.top.toFloat()
            if (deltaUp in minClimbPx..maxClimbPx && deltaUp < bestDelta && rect.top >= 80) {
                bestDelta = deltaUp
                bestRect = rect
            }
        }
        return bestRect
    }

    private fun triggerAutoJump() {
        isWalking = false
        isThrown = false
        clawdView.setFallingState(false)
        clawdView.setWalking(false, vx >= 0f)

        val upperPlat = findReachablePlatformDirectlyAbove()
        if (upperPlat != null) {
            val feetOffset = clawdView.feetOffsetFromTop()
            val targetPosY = upperPlat.top.toFloat() - feetOffset
            val climbDelta = (posY - targetPosY).coerceAtLeast(0f)
            pendingClimbPlatform = upperPlat
            pendingClimbTargetPosY = targetPosY
            clawdView.startJumpAnimation(climbDeltaScreenPx = climbDelta, movingRight = (vx >= 0f))
        } else {
            pendingClimbPlatform = null
            pendingClimbTargetPosY = null
            clawdView.startJumpAnimation(climbDeltaScreenPx = 0f, movingRight = (vx >= 0f))
        }
    }

    private fun handleUserTap() {
        val now = SystemClock.uptimeMillis()

        // Если нажали повторно, пока Клодик ещё в процессе прыжка -> высокий прыжок на 20-30 пикселей!
        if (clawdView.isJumpBusy()) {
            if (!clawdView.isHighJumpActive()) {
                consecutiveLowTapCount = 0
                pendingClimbPlatform = null
                pendingClimbTargetPosY = null
                clawdView.boostToHighJump()
                triggerHaptic(config.vibTapMs)
                if (clawdView.isAngryState()) {
                    sayActionPhrase(PhraseRepository.ActionType.ANGRY)
                } else {
                    sayActionPhrase(PhraseRepository.ActionType.TAP)
                }
            }
            return
        }

        if (!isGrounded) return

        // Проверяем частоту нажатий (если между тапами прошло больше 2.5 сек, серия сбрасывается)
        if (now - lastLowTapTimeMs > 2500L) {
            consecutiveLowTapCount = 0
        }
        lastLowTapTimeMs = now

        // Если злость включена: после 5 частых нажатий без высокого прыжка на 6-е нажатие Клодик злится!
        if (config.angerEnabled && consecutiveLowTapCount >= 5) {
            consecutiveLowTapCount = 0
            isWalking = false
            isThrown = false
            pendingClimbPlatform = null
            pendingClimbTargetPosY = null
            clawdView.setFallingState(false)
            clawdView.setWalking(false, vx >= 0f)
            clawdView.setAngry(true, config.phraseShowDurationSec.coerceAtLeast(3.2f))
            triggerHaptic(config.vibBounceMs)
            sayActionPhrase(PhraseRepository.ActionType.ANGRY)
            return
        }

        // Обычное одиночное нажатие: быстрый невысокий прыжок на 3 пикселя (0.3-0.5 сек)
        if (config.angerEnabled) {
            consecutiveLowTapCount += 1
        } else {
            consecutiveLowTapCount = 0
        }
        isWalking = false
        isThrown = false
        pendingClimbPlatform = null
        pendingClimbTargetPosY = null
        clawdView.setFallingState(false)
        clawdView.setWalking(false, vx >= 0f)
        clawdView.startLowTapJump(movingRight = (vx >= 0f))
        triggerHaptic(config.vibTapMs)
        if (clawdView.isAngryState()) {
            sayActionPhrase(PhraseRepository.ActionType.ANGRY)
        } else {
            sayActionPhrase(PhraseRepository.ActionType.TAP)
        }
    }

    private fun nextAutoJumpDelay(): Float {
        val base = config.autoJumpIntervalSec
        return (base * (0.75f + Random.nextFloat() * 0.5f)).coerceAtLeast(1.2f)
    }

    private fun nextWalkSwitchDelay(): Float {
        val base = config.walkSwitchIntervalSec
        return (base * (0.75f + Random.nextFloat() * 0.5f)).coerceAtLeast(0.6f)
    }

    private fun nextIdlePhraseDelay(): Float {
        val base = config.idlePhraseIntervalSec
        return (base * (0.8f + Random.nextFloat() * 0.45f)).coerceAtLeast(2.5f)
    }

    private fun stepPhysics(dt: Float) {
        val platforms = PlatformRegistry.platforms
        val feetOffset = clawdView.feetOffsetFromTop()
        val bodyW = clawdView.bodyWidth()
        val bodyH = feetOffset
        val bodyCenterX = posX + clawdView.bodyLeftOffset() + bodyW / 2f

        val kbTopY = getKeyboardSafeCeilingY()
        val rawBottomFloorY = (screenH - feetOffset - config.bottomFloorMarginPx).coerceAtLeast(120f)
        val floorY = if (kbTopY != null) {
            minOf(rawBottomFloorY, (kbTopY - feetOffset - 4f).coerceAtLeast(120f))
        } else {
            rawBottomFloorY
        }

        val minX = 4f
        val maxX = (screenW - bodyW - 4f).coerceAtLeast(minX + 12f)
        val minY = 48f

        // Если клавиатура открылась, а Клодик оказался ниже безопасной границы — поднимаем его над клавиатурой
        if (kbTopY != null && posY > floorY) {
            posY = floorY
            currentPlatform = null
            pendingClimbPlatform = null
            pendingClimbTargetPosY = null
            if (vy > 0f) vy = 0f
            isGrounded = true
            isThrown = false
            clawdView.setFallingState(false)
        }

        if (isGrounded && !clawdView.isJumpBusy()) {
            clawdView.setFallingState(false)
            val plat = currentPlatform
            if (plat != null) {
                if (kbTopY != null && plat.top >= kbTopY - 4f) {
                    // Платформа ушла под клавиатуру — сбрасываем её
                    currentPlatform = null
                    posY = floorY
                } else if (climbGraceTimer <= 0f) {
                    val matchedPlat = platforms.firstOrNull {
                        abs(it.top - plat.top) <= 18 &&
                            abs(it.left - plat.left) <= 28 &&
                            abs(it.right - plat.right) <= 28
                    }
                    val stillOnX = bodyCenterX >= plat.left - 12f && bodyCenterX <= plat.right + 12f
                    if (matchedPlat == null || !stillOnX) {
                        isGrounded = false
                        currentPlatform = null
                        hasBounced = false
                    } else {
                        currentPlatform = matchedPlat
                        val targetY = matchedPlat.top.toFloat() - feetOffset
                        if (abs(posY - targetY) <= 16f) {
                            posY = targetY
                        }
                    }
                }
            } else if (posY + 6f < floorY) {
                isGrounded = false
                hasBounced = false
            } else if (abs(posY - floorY) <= 8f) {
                posY = floorY
            }
        }

        if (!isGrounded) {
            clawdView.setWalking(false, vx >= 0f)
            val prevX = posX
            val prevY = posY
            val prevFeetY = prevY + feetOffset

            vy = if (config.newPhysicsEnabled) {
                vy + gravityPx * dt
            } else {
                (vy + gravityPx * dt).coerceIn(-3600f, 3200f)
            }
            if (isThrown) {
                val drag = if (config.newPhysicsEnabled) 0.25f else 0.42f
                vx *= (1f - drag * dt).coerceIn(0.85f, 1f)
            }

            val currentSpeed = hypot(vx, vy)
            val isPhasingThroughObjects = config.newPhysicsEnabled &&
                isThrown &&
                currentSpeed >= config.noclipSpeedThreshold

            val showFallPose = !clawdView.isJumpBusy() && (vy > 210f || isThrown)
            clawdView.setFallingState(showFallPose, vx)

            var nextPosX = prevX + vx * dt
            var nextPosY = prevY + vy * dt

            val wallRestitution = when {
                config.newPhysicsEnabled && isThrown -> 0.84f
                isThrown -> 0.74f
                else -> 0.55f
            }
            if (nextPosX <= minX) {
                nextPosX = minX
                if (abs(vx) > 160f) {
                    triggerHaptic(config.vibBounceMs)
                }
                vx = abs(vx) * wallRestitution
            } else if (nextPosX >= maxX) {
                nextPosX = maxX
                if (abs(vx) > 160f) {
                    triggerHaptic(config.vibBounceMs)
                }
                vx = -abs(vx) * wallRestitution
            }

            if (nextPosY <= minY) {
                nextPosY = minY
                if (vy < 0f) {
                    if (abs(vy) > 180f) {
                        triggerHaptic(config.vibBounceMs)
                    }
                    vy = abs(vy) * (if (config.newPhysicsEnabled) 0.78f else 0.65f)
                    hasBounced = true
                }
            }

            if (!isPhasingThroughObjects && isThrown && hypot(vx, vy) > 220f) {
                val nextLeft = nextPosX
                val nextRight = nextPosX + bodyW
                val nextTop = nextPosY
                val nextBottom = nextPosY + bodyH

                for (rect in platforms) {
                    if (kbTopY != null && rect.top >= kbTopY - 4f) continue
                    if (rect.width() < 24 || rect.height() < 16) continue
                    val overlapsX = nextRight > rect.left && nextLeft < rect.right
                    val overlapsY = nextBottom > rect.top && nextTop < rect.bottom
                    if (!overlapsX || !overlapsY) continue

                    if (vy < 0f && prevY >= rect.bottom - 16f && nextTop < rect.bottom) {
                        nextPosY = rect.bottom.toFloat()
                        vy = abs(vy) * 0.62f
                        hasBounced = true
                        triggerHaptic(config.vibBounceMs)
                        break
                    }

                    if (vx > 0f && prevX + bodyW <= rect.left + 16f && nextRight > rect.left) {
                        nextPosX = (rect.left - bodyW).coerceAtLeast(minX)
                        vx = -abs(vx) * 0.68f
                        triggerHaptic(config.vibBounceMs)
                        break
                    } else if (vx < 0f && prevX >= rect.right - 16f && nextLeft < rect.right) {
                        nextPosX = rect.right.toFloat().coerceAtMost(maxX)
                        vx = abs(vx) * 0.68f
                        triggerHaptic(config.vibBounceMs)
                        break
                    }
                }
            }

            posX = nextPosX
            val nextCenterX = posX + clawdView.bodyLeftOffset() + bodyW / 2f
            val nextFeetY = nextPosY + feetOffset

            var landedPlat: Rect? = null
            var bestTop = Float.MAX_VALUE

            if (!isPhasingThroughObjects && vy >= 0f) {
                for (rect in platforms) {
                    if (kbTopY != null && rect.top >= kbTopY - 4f) continue
                    if (nextCenterX >= rect.left - 6f && nextCenterX <= rect.right + 6f) {
                        val topF = rect.top.toFloat()
                        if (prevFeetY <= topF + 16f && nextFeetY >= topF - 2f && topF < bestTop) {
                            bestTop = topF
                            landedPlat = rect
                        }
                    }
                }
            }

            if (landedPlat != null) {
                posY = bestTop - feetOffset
                handleSurfaceImpact(landedPlat)
            } else if (nextPosY >= floorY) {
                posY = floorY
                handleSurfaceImpact(null)
            } else {
                posY = nextPosY
            }
        } else {
            if (clawdView.isJumpBusy()) {
                return
            }

            // Пока Клодик злится, он стоит на месте и сердито смотрит
            if (clawdView.isAngryState()) {
                isWalking = false
                clawdView.setWalking(false, vx >= 0f)
                return
            }

            randomJumpTimer -= dt
            if (randomJumpTimer <= 0f) {
                randomJumpTimer = nextAutoJumpDelay()
                triggerAutoJump()
                return
            }

            actionTimer -= dt
            if (actionTimer <= 0f) {
                isWalking = !isWalking
                val speed = config.walkSpeedPx.coerceIn(60f, 450f)
                if (isWalking) {
                    vx = if (Random.nextBoolean()) speed else -speed
                }
                actionTimer = nextWalkSwitchDelay()
            }

            if (isWalking) {
                val speed = config.walkSpeedPx.coerceIn(60f, 450f)
                vx = if (vx >= 0f) speed else -speed
                clawdView.setWalking(true, vx >= 0f)
                val nextX = posX + vx * dt
                val plat = currentPlatform
                if (plat != null && plat.width() >= bodyW * 0.9f) {
                    val leftLimit = (plat.left + 8f - bodyW / 2f).coerceAtLeast(minX)
                    val rightLimit = (plat.right - 8f - bodyW / 2f).coerceAtMost(maxX)
                    if (leftLimit < rightLimit && (nextX <= leftLimit || nextX >= rightLimit)) {
                        if (Random.nextFloat() < 0.7f) {
                            vx = -vx
                            posX = nextX.coerceIn(leftLimit, rightLimit)
                        } else {
                            posX = nextX.coerceIn(minX, maxX)
                            isGrounded = false
                            currentPlatform = null
                            hasBounced = false
                        }
                    } else {
                        posX = nextX.coerceIn(minX, maxX)
                    }
                } else {
                    if (nextX <= minX) {
                        posX = minX
                        vx = abs(vx)
                    } else if (nextX >= maxX) {
                        posX = maxX
                        vx = -abs(vx)
                    } else {
                        posX = nextX
                    }
                }
            } else {
                clawdView.setWalking(false, vx >= 0f)
                idlePhraseTimer -= dt
                if (idlePhraseTimer <= 0f) {
                    idlePhraseTimer = nextIdlePhraseDelay()
                    sayActionPhrase(PhraseRepository.ActionType.IDLE)
                }
            }
        }
    }

    private fun handleSurfaceImpact(plat: Rect?) {
        val bounceThreshold = if (isThrown) 260f else 360f
        val restitution = when {
            config.newPhysicsEnabled && isThrown -> 0.68f
            isThrown -> 0.56f
            else -> 0.44f
        }

        clawdView.setFallingState(false)

        if (vy > bounceThreshold) {
            triggerHaptic(config.vibBounceMs)
            vy = -vy * restitution
            if (isThrown) {
                vx *= if (config.newPhysicsEnabled) 0.88f else 0.80f
            }
            hasBounced = true
            isGrounded = false
            currentPlatform = null
            clawdView.startLandingAfterBounce()
        } else {
            if (hasBounced || vy > 180f) {
                triggerHaptic(config.vibBounceMs)
            }
            vy = 0f
            isGrounded = true
            isThrown = false
            currentPlatform = plat
            if (hasBounced) {
                clawdView.startLandingAfterBounce()
            } else {
                clawdView.clearJumpState()
            }
            hasBounced = false
            if (abs(vx) > 40f) {
                isWalking = true
                actionTimer = nextWalkSwitchDelay()
            }
        }
    }

    private fun reloadFromPrefsAndExtras(intent: Intent?) {
        PhraseRepository.reload(this)
        var cfg = ClawdConfigStore.load(this)
        intent?.let {
            val resolvedHat = if (it.hasExtra("selectedHat")) {
                it.getStringExtra("selectedHat") ?: ""
            } else if (it.hasExtra("santaHat")) {
                if (it.getBooleanExtra("santaHat", false)) "newyearhat.png" else ""
            } else {
                cfg.selectedHat
            }
            cfg = cfg.copy(
                theme = it.getStringExtra("theme") ?: cfg.theme,
                customColorHex = it.getStringExtra("customColorHex") ?: cfg.customColorHex,
                pixelSize = it.getIntExtra("pixelSize", cfg.pixelSize),
                gravity = it.getFloatExtra("gravity", cfg.gravity),
                selectedHat = resolvedHat,
                hatOffsetX = it.getIntExtra("hatOffsetX", cfg.hatOffsetX).coerceIn(-16, 16),
                hatOffsetY = it.getIntExtra("hatOffsetY", cfg.hatOffsetY).coerceIn(-16, 16),
                landingDurationMs = it.getIntExtra("landingDurationMs", cfg.landingDurationMs),
                autoJumpIntervalSec = it.getFloatExtra("autoJumpIntervalSec", cfg.autoJumpIntervalSec),
                jumpHeightMinPx = it.getIntExtra("jumpHeightMinPx", cfg.jumpHeightMinPx),
                jumpHeightMaxPx = it.getIntExtra("jumpHeightMaxPx", cfg.jumpHeightMaxPx),
                lookDirectionIntervalSec = it.getFloatExtra("lookDirectionIntervalSec", cfg.lookDirectionIntervalSec),
                walkSwitchIntervalSec = it.getFloatExtra("walkSwitchIntervalSec", cfg.walkSwitchIntervalSec),
                walkSpeedPx = it.getFloatExtra("walkSpeedPx", cfg.walkSpeedPx),
                petDelayMs = it.getIntExtra("petDelayMs", cfg.petDelayMs).coerceIn(100, 1000),
                phrasesEnabled = it.getBooleanExtra("phrasesEnabled", cfg.phrasesEnabled),
                idlePhraseIntervalSec = it.getFloatExtra("idlePhraseIntervalSec", cfg.idlePhraseIntervalSec),
                phraseShowDurationSec = it.getFloatExtra("phraseShowDurationSec", cfg.phraseShowDurationSec),
                vibrationEnabled = it.getBooleanExtra("vibrationEnabled", cfg.vibrationEnabled),
                vibTapMs = it.getIntExtra("vibTapMs", cfg.vibTapMs),
                vibBounceMs = it.getIntExtra("vibBounceMs", cfg.vibBounceMs),
                vibPetMs = it.getIntExtra("vibPetMs", cfg.vibPetMs),
                newPhysicsEnabled = it.getBooleanExtra("newPhysicsEnabled", cfg.newPhysicsEnabled),
                noclipSpeedThreshold = it.getFloatExtra("noclipSpeedThreshold", cfg.noclipSpeedThreshold),
                angerEnabled = it.getBooleanExtra("angerEnabled", cfg.angerEnabled),
                avoidKeyboardEnabled = it.getBooleanExtra("avoidKeyboardEnabled", cfg.avoidKeyboardEnabled),
                bottomFloorMarginPx = it.getIntExtra("bottomFloorMarginPx", cfg.bottomFloorMarginPx)
            )
            ClawdConfigStore.save(this, cfg)
        }
        config = cfg
        if (!cfg.angerEnabled) {
            consecutiveLowTapCount = 0
            clawdView.setAngry(false)
        }
        gravityPx = cfg.gravity.coerceIn(600f, 3500f)
        clawdView.applyConfig(
            cfg.theme,
            cfg.pixelSize,
            cfg.selectedHat,
            cfg.landingDurationMs,
            cfg.jumpHeightMinPx,
            cfg.jumpHeightMaxPx,
            cfg.lookDirectionIntervalSec,
            cfg.customColorHex,
            cfg.hatOffsetX,
            cfg.hatOffsetY
        )
        if (!cfg.phrasesEnabled) {
            clawdView.showPhrase(null)
        }
        if (randomJumpTimer > cfg.autoJumpIntervalSec * 1.5f) {
            randomJumpTimer = nextAutoJumpDelay()
        }
        if (actionTimer > cfg.walkSwitchIntervalSec * 1.5f) {
            actionTimer = nextWalkSwitchDelay()
        }
        if (idlePhraseTimer > cfg.idlePhraseIntervalSec * 1.5f) {
            idlePhraseTimer = nextIdlePhraseDelay()
        }
        touchParams.width = clawdView.spriteWidth()
        touchParams.height = clawdView.spriteHeight()
        try {
            windowManager.updateViewLayout(touchView, touchParams)
        } catch (_: Throwable) {
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        accelerometer?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        updateScreenDimensions(clampPosition = false)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        clawdView = ClawdSpriteView(this)
        config = ClawdConfigStore.load(this)
        PhraseRepository.ensureLoaded(this)
        clawdView.applyConfig(
            config.theme,
            config.pixelSize,
            config.selectedHat,
            config.landingDurationMs,
            config.jumpHeightMinPx,
            config.jumpHeightMaxPx,
            config.lookDirectionIntervalSec,
            config.customColorHex,
            config.hatOffsetX,
            config.hatOffsetY
        )

        val canvasParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            alpha = 1.0f
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        touchView = View(this)
        touchParams = WindowManager.LayoutParams(
            clawdView.spriteWidth(),
            clawdView.spriteHeight(),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            alpha = 1.0f
            gravity = Gravity.TOP or Gravity.START
            x = posX.toInt()
            y = posY.toInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        touchView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isDragging = false
                    isPetting = false
                    touchDownWasJumpBusy = clawdView.isJumpBusy()
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    lastTouchRawX = event.rawX
                    lastTouchRawY = event.rawY
                    lastTouchMoveMs = SystemClock.uptimeMillis()
                    dragStartPosX = posX
                    dragStartPosY = posY
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain()?.apply {
                        addMovement(event)
                    }
                    handler.removeCallbacks(startPettingRunnable)
                    if (!touchDownWasJumpBusy) {
                        // Приплющиваем Клодика, пока палец на нём (если его ещё не гладят и не тащат)
                        clawdView.setTouchSquash(true)
                        val delayMs = config.petDelayMs.coerceIn(100, 1000).toLong()
                        handler.postDelayed(startPettingRunnable, delayMs)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val now = SystemClock.uptimeMillis()
                    val stepDist = hypot(event.rawX - lastTouchRawX, event.rawY - lastTouchRawY)
                    val dtMove = ((now - lastTouchMoveMs) / 1000f).coerceAtLeast(0.008f)
                    val rubSpeed = stepDist / dtMove
                    lastTouchRawX = event.rawX
                    lastTouchRawY = event.rawY
                    lastTouchMoveMs = now

                    if (isPetting) {
                        clawdView.setTouchSquash(false)
                        val speedNorm = (0.8f + rubSpeed / 450f).coerceIn(0.8f, 3.2f)
                        clawdView.setPetting(true, speedNorm)
                        petHeartAccum += stepDist / 42f
                        if (petHeartAccum >= 1.0f) {
                            val burst = petHeartAccum.toInt().coerceIn(1, 4)
                            petHeartAccum -= burst
                            clawdView.spawnHeartBurst(burst)
                        }
                        petVibAccum += stepDist / 36f
                        if (petVibAccum >= 1.0f) {
                            petVibAccum -= petVibAccum.toInt()
                            triggerHaptic(config.vibPetMs)
                        }
                        return@setOnTouchListener true
                    }

                    velocityTracker?.addMovement(event)
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (abs(dx) > 18 || abs(dy) > 18) {
                        handler.removeCallbacks(startPettingRunnable)
                        clawdView.setTouchSquash(false)
                        if (!isDragging) {
                            consecutiveLowTapCount = 0
                            sayActionPhrase(PhraseRepository.ActionType.GRAB)
                        }
                        isDragging = true
                        isThrown = false
                        isGrounded = false
                        currentPlatform = null
                        pendingClimbPlatform = null
                        pendingClimbTargetPosY = null
                        hasBounced = false
                        vy = 0f
                        isWalking = false
                        clawdView.setFallingState(false)
                        clawdView.setWalking(false, vx >= 0f)
                        clawdView.clearJumpState()
                        posX = dragStartPosX + dx
                        posY = dragStartPosY + dy
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(startPettingRunnable)
                    clawdView.setTouchSquash(false)
                    velocityTracker?.addMovement(event)
                    if (config.newPhysicsEnabled) {
                        velocityTracker?.computeCurrentVelocity(1000)
                    } else {
                        velocityTracker?.computeCurrentVelocity(1000, 3600f)
                    }
                    val throwVx = velocityTracker?.xVelocity ?: 0f
                    val throwVy = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    if (isPetting) {
                        isPetting = false
                        clawdView.setPetting(false)
                        sayActionPhrase(PhraseRepository.ActionType.PET)
                    } else if (isDragging) {
                        val throwSpeed = hypot(throwVx, throwVy)
                        if (throwSpeed > 260f) {
                            vx = if (config.newPhysicsEnabled) throwVx else throwVx.coerceIn(-3200f, 3200f)
                            vy = if (config.newPhysicsEnabled) throwVy else throwVy.coerceIn(-3200f, 3200f)
                            isThrown = true
                            hasBounced = true
                            isWalking = false
                            clawdView.setWalking(false, vx >= 0f)
                            clawdView.setFallingState(true, vx)
                        } else {
                            vx = if (vx >= 0f) config.walkSpeedPx else -config.walkSpeedPx
                            vy = 0f
                            isThrown = false
                            hasBounced = false
                            isWalking = true
                        }
                        isGrounded = false
                        currentPlatform = null
                        pendingClimbPlatform = null
                        pendingClimbTargetPosY = null
                        actionTimer = nextWalkSwitchDelay()
                    } else {
                        handleUserTap()
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }

        windowManager.addView(clawdView, canvasParams)
        windowManager.addView(touchView, touchParams)
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        reloadFromPrefsAndExtras(intent)
        return START_STICKY
    }

    override fun onDestroy() {
        sensorManager?.unregisterListener(this)
        velocityTracker?.recycle()
        velocityTracker = null
        handler.removeCallbacks(startPettingRunnable)
        handler.removeCallbacks(tick)
        if (::touchView.isInitialized) {
            try { windowManager.removeView(touchView) } catch (_: Throwable) {}
        }
        if (::clawdView.isInitialized) {
            try { windowManager.removeView(clawdView) } catch (_: Throwable) {}
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        val channelId = "clawd_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Пиксельный Клодик", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notif = builder
            .setContentTitle("Пиксельный Клодик активен")
            .setContentText("Ходит, прыгает, мурчит от глаженья и летает")
            .setSmallIcon(android.R.drawable.star_on)
            .build()
        startForeground(101, notif)
    }
}
