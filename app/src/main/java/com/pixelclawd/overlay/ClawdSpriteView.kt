package com.pixelclawd.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * [AI / DEV ARCHITECTURE NOTE — ClawdSpriteView.kt]
 * View-слой отрисовки персонажа (используется как в полноэкранном оверлее, так и в превью [MainActivity]).
 *
 * КЛЮЧЕВЫЕ СОСТОЯНИЯ И ПРИОРИТЕТ ОТРИСОВКИ В [onDraw]:
 * 1. [isPetting] или [petAfterglowTimer] > 0f -> кадры из anims/pet/ (после окончания поглаживания
 *    остаётся «личико приятности» на ~1.5 сек, пока таймер не истечёт или не начнётся другое действие).
 * 2. [isTouchSquashing] -> приплюснутый кадр прыжка (индекс 9, т.е. jump_front/9.png, jump_left/9.png,
 *    jump_right/9.png) пока палец зажат на персонаже, но его ещё не тащат и не гладят.
 * 3. [jumpState] == LANDING -> кадры приземления (9 -> 10).
 * 4. [jumpState] == JUMP_ANIM -> полная покадровая анимация прыжка (0..11).
 * 5. [isFallingPose] -> спрайт полёта/падения (fly_front / fly_left / fly_right).
 * 6. [isAngry] -> спрайт злости (angry_front / angry_left / angry_right).
 * 7. [isWalking] -> цикл ходьбы (walk_left / walk_right).
 * 8. Покой (idle / blink) с периодической сменой направления взгляда.
 *
 * ВАЖНО:
 * - При перекраске спрайтов в [recolorBitmap] тёмные пиксели (глаза/контуры, V <= 0.28) не перекрашиваются,
 *   а на очень тёмных темах (V < 0.36) глаза автоматически инвертируются в светлые (#F8FAFC).
 * - Шапочка ([hatBitmap]) имеет пружинную физику инерции ([hatLagOffsetScreenPx]) при вертикальном движении.
 */
class ClawdSpriteView(context: Context) : View(context) {

    private enum class JumpVisualState {
        NONE, JUMP_ANIM, LANDING
    }

    private data class HeartParticle(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var age: Float,
        val maxAge: Float,
        val scale: Float,
        val phase: Float
    )

    private var p = 12f
    private var currentTheme = "periwinkle"
    private var customColorHex = "#7C89D6"
    private var bodyColor = Color.parseColor("#7C89D6")
    private var eyeColor = Color.parseColor("#141519")
    private var selectedHatFile = ""
    private var hatOffsetXPx = 0
    private var hatOffsetYPx = 0

    private var animTime = 0f
    private var blinkTimer = 2.2f
    private var isBlinking = false
    private var isWalking = false
    private var facingRight = true
    private var isPreviewMode = false

    // Состояние глажения (petting) и остаточное «личико приятности» после поглаживания (1.5 сек)
    private var isPetting = false
    private var petAfterglowTimer = 0f
    private var petAnimTime = 0f
    private var petSpeedMultiplier = 1.0f

    // Состояние приплющивания при удержании пальца (до начала перетаскивания или поглаживания)
    private var isTouchSquashing = false

    // Состояние падения / полёта (задирает ручки)
    private var isFallingPose = false
    private var fallDirection = "front" // "front", "left", "right"

    // Состояние злости (после частых кликов без высокого прыжка)
    private var isAngry = false
    private var angryTimer = 0f

    private var jumpState = JumpVisualState.NONE
    private var jumpAnimTime = 0f
    private var landingTimer = 0f
    private var landingDurationSec = 0.075f

    // Параметры текущего прыжка (поддержка короткого тап-прыжка 3px и двойного высокого прыжка 20-30px)
    private var jumpHeightMinPx = 7
    private var jumpHeightMaxPx = 15
    private var currentJumpApexScreenPx = 140f
    private var currentClimbDeltaScreenPx = 0f
    private var jumpVerticalOffsetScreenPx = 0f

    private var isLowTapJump = false
    private var isHighBoostedJump = false
    private var jumpStartOffsetScreenPx = 0f
    private var jumpTakeoffEndSec = 0.14f
    private var jumpApexSec = 0.43f
    private var jumpTouchDownSec = 0.67f

    private var lookDirectionIntervalSec = 3.0f

    private var hatBitmap: Bitmap? = null
    private var loadedHatName: String = ""
    private var heartBitmap: Bitmap? = null
    private val heartParticles = ArrayList<HeartParticle>(32)

    private var hatLagOffsetScreenPx = 0f
    private var hatLagVelocity = 0f
    private var prevScreenY = Float.NaN

    private var currentPhrase: String? = null
    private var phraseTimer = 0f
    private var phraseTotalDuration = 2.6f

    var drawX = 300f
    var drawY = 400f

    private val rawIdleSprites = LinkedHashMap<String, Bitmap>()
    private val rawBlinkSprites = LinkedHashMap<String, Bitmap>()
    private var rawWalkLeftFrames: List<Bitmap> = emptyList()
    private var rawWalkRightFrames: List<Bitmap> = emptyList()

    private var rawJumpFrontFrames: List<Bitmap> = emptyList()
    private var rawJumpLeftFrames: List<Bitmap> = emptyList()
    private var rawJumpRightFrames: List<Bitmap> = emptyList()
    private var rawJumpFrames: List<Bitmap> = emptyList()

    private var rawPetFrames: List<Bitmap> = emptyList()
    private var rawFlyFront: Bitmap? = null
    private var rawFlyLeft: Bitmap? = null
    private var rawFlyRight: Bitmap? = null

    private var rawAngryFront: Bitmap? = null
    private var rawAngryLeft: Bitmap? = null
    private var rawAngryRight: Bitmap? = null

    private var jumpFrontFrames: List<Bitmap> = emptyList()
    private var jumpLeftFrames: List<Bitmap> = emptyList()
    private var jumpRightFrames: List<Bitmap> = emptyList()
    private var jumpFrames: List<Bitmap> = emptyList()

    private var petFrames: List<Bitmap> = emptyList()
    private var flyFront: Bitmap? = null
    private var flyLeft: Bitmap? = null
    private var flyRight: Bitmap? = null

    private var angryFront: Bitmap? = null
    private var angryLeft: Bitmap? = null
    private var angryRight: Bitmap? = null

    private val idleSprites = LinkedHashMap<String, Bitmap>()
    private val blinkSprites = LinkedHashMap<String, Bitmap>()
    private var walkLeftFrames: List<Bitmap> = emptyList()
    private var walkRightFrames: List<Bitmap> = emptyList()

    private var availableDirections: List<String> = emptyList()
    private var currentDirection: String = "front"
    private var directionTimer = 3.0f
    private var baseGridW = 16f
    private var baseGridH = 9f

    private val fallbackPaint = Paint().apply {
        isAntiAlias = false
        alpha = 255
    }
    private val bitmapPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
        isDither = false
        alpha = 255
    }
    private val heartPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
        isDither = false
        alpha = 255
    }
    private val spriteDstRect = Rect()
    private val hatDstRect = Rect()
    private val heartSrcRect = Rect()
    private val heartDstRect = Rect()

    private val bubbleBgPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = Color.parseColor("#FFFFFF")
    }
    private val bubbleBorderPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.parseColor("#CBD5E1")
    }
    private val bubbleTextPaint = Paint().apply {
        isAntiAlias = true
        color = Color.parseColor("#181A20")
        textSize = 34f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val bubbleRect = RectF()

    init {
        alpha = 1.0f
        loadSpritesFromAssets(context)
        rebuildColoredSprites()
    }

    fun setPreviewMode(enabled: Boolean) {
        isPreviewMode = enabled
    }

    fun showPhrase(text: String?, durationSec: Float = 2.6f) {
        if (text.isNullOrBlank()) {
            currentPhrase = null
            phraseTimer = 0f
            return
        }
        currentPhrase = text
        phraseTotalDuration = durationSec.coerceAtLeast(0.8f)
        phraseTimer = phraseTotalDuration
        if (isPreviewMode) invalidate()
    }

    fun getCurrentPhrase(): String? = currentPhrase

    /**
     * Включает или выключает приплющивание при нажатии (использует 10-й кадр jump_front/left/right -> index 9).
     */
    fun setTouchSquash(squashing: Boolean) {
        if (isTouchSquashing != squashing) {
            isTouchSquashing = squashing
            if (squashing) {
                petAfterglowTimer = 0f
            }
            if (isPreviewMode) invalidate()
        }
    }

    fun setPetting(active: Boolean, speedNorm: Float = 1.0f) {
        if (active && !isPetting) {
            petAnimTime = 0f
        }
        if (!active && isPetting) {
            // После прекращения поглаживания оставляем довольное личико на 1.5 секунды
            petAfterglowTimer = 1.5f
        }
        isPetting = active
        petSpeedMultiplier = speedNorm.coerceIn(0.6f, 3.2f)
        if (active) {
            petAfterglowTimer = 0f
            isTouchSquashing = false
            isWalking = false
            isFallingPose = false
            isAngry = false
            angryTimer = 0f
        }
    }

    fun clearPetAfterglow() {
        petAfterglowTimer = 0f
    }

    fun setAngry(angry: Boolean, durationSec: Float = 3.2f) {
        isAngry = angry
        if (angry) {
            angryTimer = durationSec.coerceAtLeast(1.5f)
            isWalking = false
            isPetting = false
            petAfterglowTimer = 0f
            isTouchSquashing = false
            isFallingPose = false
            if (currentDirection !in listOf("front", "left", "right")) {
                currentDirection = "front"
            }
        } else {
            angryTimer = 0f
        }
        if (isPreviewMode) invalidate()
    }

    fun isAngryState(): Boolean = isAngry

    fun spawnHeartBurst(count: Int = 1) {
        val baseW = baseSpriteWidth()
        val baseH = baseSpriteHeight()
        val baseLeft = if (isPreviewMode && width > 0) (width - baseW) / 2f else drawX
        val baseTop = if (isPreviewMode && height > 0) height * 0.84f - baseH else drawY - jumpVerticalOffsetScreenPx

        repeat(count.coerceIn(1, 5)) {
            val startX = baseLeft + baseW * (0.2f + Random.nextFloat() * 0.6f)
            val startY = baseTop + baseH * (0.05f + Random.nextFloat() * 0.25f)
            val vx = (Random.nextFloat() - 0.5f) * 70f
            val vy = -(95f + Random.nextFloat() * 85f)
            val maxAge = 0.85f + Random.nextFloat() * 0.45f
            val scale = 0.75f + Random.nextFloat() * 0.45f
            heartParticles.add(
                HeartParticle(
                    x = startX,
                    y = startY,
                    vx = vx,
                    vy = vy,
                    age = 0f,
                    maxAge = maxAge,
                    scale = scale,
                    phase = Random.nextFloat() * 6.28f
                )
            )
        }
        if (heartParticles.size > 48) {
            heartParticles.subList(0, heartParticles.size - 48).clear()
        }
    }

    fun setFallingState(falling: Boolean, vx: Float = 0f) {
        isFallingPose = falling
        if (falling) {
            isWalking = false
            petAfterglowTimer = 0f
            isTouchSquashing = false
            fallDirection = when {
                vx > 140f -> "right"
                vx < -140f -> "left"
                else -> "front"
            }
            facingRight = vx >= 0f
        }
    }

    private fun loadSpritesFromAssets(ctx: Context) {
        loadFolderIntoMap(ctx, "idle", "idle_", rawIdleSprites)
        if (rawIdleSprites.isEmpty()) loadFolderIntoMap(ctx, "sprites/idle", "idle_", rawIdleSprites)

        loadFolderIntoMap(ctx, "blink", "blink_", rawBlinkSprites)
        if (rawBlinkSprites.isEmpty()) loadFolderIntoMap(ctx, "sprites/blink", "blink_", rawBlinkSprites)

        rawWalkLeftFrames = loadAnimationFrames(ctx, "walk/walk_left")
        if (rawWalkLeftFrames.isEmpty()) rawWalkLeftFrames = loadAnimationFrames(ctx, "anims/walk/walk_left")
        if (rawWalkLeftFrames.isEmpty()) rawWalkLeftFrames = loadAnimationFrames(ctx, "sprites/walk/walk_left")

        rawWalkRightFrames = loadAnimationFrames(ctx, "walk/walk_right")
        if (rawWalkRightFrames.isEmpty()) rawWalkRightFrames = loadAnimationFrames(ctx, "anims/walk/walk_right")
        if (rawWalkRightFrames.isEmpty()) rawWalkRightFrames = loadAnimationFrames(ctx, "sprites/walk/walk_right")

        rawJumpFrontFrames = loadAnimationFrames(ctx, "jump/jump_front")
        if (rawJumpFrontFrames.isEmpty()) rawJumpFrontFrames = loadAnimationFrames(ctx, "anims/jump/jump_front")
        if (rawJumpFrontFrames.isEmpty()) rawJumpFrontFrames = loadAnimationFrames(ctx, "sprites/jump/jump_front")
        if (rawJumpFrontFrames.isEmpty()) rawJumpFrontFrames = loadAnimationFrames(ctx, "jump/front")

        rawJumpLeftFrames = loadAnimationFrames(ctx, "jump/jump_left")
        if (rawJumpLeftFrames.isEmpty()) rawJumpLeftFrames = loadAnimationFrames(ctx, "anims/jump/jump_left")
        if (rawJumpLeftFrames.isEmpty()) rawJumpLeftFrames = loadAnimationFrames(ctx, "sprites/jump/jump_left")
        if (rawJumpLeftFrames.isEmpty()) rawJumpLeftFrames = loadAnimationFrames(ctx, "jump/left")

        rawJumpRightFrames = loadAnimationFrames(ctx, "jump/jump_right")
        if (rawJumpRightFrames.isEmpty()) rawJumpRightFrames = loadAnimationFrames(ctx, "anims/jump/jump_right")
        if (rawJumpRightFrames.isEmpty()) rawJumpRightFrames = loadAnimationFrames(ctx, "sprites/jump/jump_right")
        if (rawJumpRightFrames.isEmpty()) rawJumpRightFrames = loadAnimationFrames(ctx, "jump/right")

        rawJumpFrames = loadAnimationFrames(ctx, "jumpv2")
        if (rawJumpFrames.isEmpty()) rawJumpFrames = loadAnimationFrames(ctx, "anims/jumpv2")
        if (rawJumpFrames.isEmpty()) rawJumpFrames = loadAnimationFrames(ctx, "jump")
        if (rawJumpFrames.isEmpty()) rawJumpFrames = loadAnimationFrames(ctx, "anims/jump")

        // Анимация глажения: anims/pet/0-2.png
        rawPetFrames = loadAnimationFrames(ctx, "pet")
        if (rawPetFrames.isEmpty()) rawPetFrames = loadAnimationFrames(ctx, "anims/pet")
        if (rawPetFrames.isEmpty()) rawPetFrames = loadAnimationFrames(ctx, "sprites/pet")

        // Спрайты полёта/падения
        rawFlyFront = loadSingleBitmap(
            ctx,
            listOf(
                "fly/fly_front/fly_front.png",
                "sprites/fly/fly_front/fly_front.png",
                "fly/fly_front.png",
                "sprites/fly/fly_front.png",
                "fly/front.png"
            )
        )
        rawFlyLeft = loadSingleBitmap(
            ctx,
            listOf(
                "fly/fly_left/fly_left.png",
                "sprites/fly/fly_left/fly_left.png",
                "fly/fly_left.png",
                "sprites/fly/fly_left.png",
                "fly/left.png"
            )
        )
        rawFlyRight = loadSingleBitmap(
            ctx,
            listOf(
                "fly/fly_right/fly_right.png",
                "sprites/fly/fly_right/fly_right.png",
                "fly/fly_right.png",
                "sprites/fly/fly_right.png",
                "fly/right.png"
            )
        )

        // Спрайты злости: sprites/angry_front/angry_front.png (и left/right)
        rawAngryFront = loadSingleBitmap(
            ctx,
            listOf(
                "angry_front/angry_front.png",
                "sprites/angry_front/angry_front.png",
                "angry/angry_front/angry_front.png",
                "sprites/angry/angry_front/angry_front.png",
                "angry_front.png",
                "sprites/angry_front.png",
                "angry/front.png"
            )
        )
        rawAngryLeft = loadSingleBitmap(
            ctx,
            listOf(
                "angry_left/angry_left.png",
                "sprites/angry_left/angry_left.png",
                "angry/angry_left/angry_left.png",
                "sprites/angry/angry_left/angry_left.png",
                "angry_left.png",
                "sprites/angry_left.png",
                "angry/left.png"
            )
        )
        rawAngryRight = loadSingleBitmap(
            ctx,
            listOf(
                "angry_right/angry_right.png",
                "sprites/angry_right/angry_right.png",
                "angry/angry_right/angry_right.png",
                "sprites/angry/angry_right/angry_right.png",
                "angry_right.png",
                "sprites/angry_right.png",
                "angry/right.png"
            )
        )

        reloadSelectedHatBitmap(ctx)
        heartBitmap = loadSingleBitmap(
            ctx,
            listOf(
                "items/love.png",
                "sprites/items/love.png",
                "love.png",
                "items/heart.png",
                "sprites/items/heart.png",
                "heart.png"
            )
        )

        if (rawIdleSprites.isNotEmpty()) {
            availableDirections = rawIdleSprites.keys.toList()
            currentDirection = if (rawIdleSprites.containsKey("front")) "front" else availableDirections[Random.nextInt(availableDirections.size)]
            val firstBmp = rawIdleSprites[currentDirection]
            if (firstBmp != null && firstBmp.width > 0 && firstBmp.height > 0) {
                baseGridW = firstBmp.width.toFloat()
                baseGridH = firstBmp.height.toFloat()
            }
        } else if (rawWalkRightFrames.isNotEmpty()) {
            val firstBmp = rawWalkRightFrames[0]
            if (firstBmp.width > 0 && firstBmp.height > 0) {
                baseGridW = firstBmp.width.toFloat()
                baseGridH = firstBmp.height.toFloat()
            }
        }
    }

    private fun reloadSelectedHatBitmap(ctx: Context) {
        if (selectedHatFile.isBlank()) {
            hatBitmap = null
            loadedHatName = ""
            return
        }
        if (selectedHatFile == "__live_preview__") {
            return
        }
        if (loadedHatName == selectedHatFile && hatBitmap != null) return
        hatBitmap = HatRepository.loadHatBitmap(ctx, selectedHatFile)
        val (ox, oy) = HatRepository.getHatOffset(ctx, selectedHatFile)
        hatOffsetXPx = ox
        hatOffsetYPx = oy
        loadedHatName = selectedHatFile
    }

    fun setPreviewHatBitmap(bmp: Bitmap?, offsetX: Int = 0, offsetY: Int = 0) {
        hatOffsetXPx = offsetX.coerceIn(-16, 16)
        hatOffsetYPx = offsetY.coerceIn(-16, 16)
        if (bmp == null) {
            selectedHatFile = ""
            loadedHatName = ""
            hatBitmap = null
        } else {
            selectedHatFile = "__live_preview__"
            loadedHatName = "__live_preview__"
            hatBitmap = ensureArgb8888(bmp)
        }
        if (isPreviewMode) {
            invalidate()
        }
    }

    fun getGuideFrontBitmap(): Bitmap? {
        return idleSprites["front"] ?: rawIdleSprites["front"]
    }

    private fun loadSingleBitmap(ctx: Context, candidatePaths: List<String>): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        for (path in candidatePaths) {
            try {
                ctx.assets.open(path).use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream, null, opts)
                    if (decoded != null && decoded.width > 0 && decoded.height > 0) {
                        return ensureArgb8888(decoded)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun ensureArgb8888(bmp: Bitmap): Bitmap {
        if (bmp.config == Bitmap.Config.ARGB_8888 && !bmp.isRecycled) {
            return bmp
        }
        return try {
            bmp.copy(Bitmap.Config.ARGB_8888, false) ?: bmp
        } catch (_: Throwable) {
            bmp
        }
    }

    private fun loadFolderIntoMap(ctx: Context, folder: String, prefixToStrip: String, out: MutableMap<String, Bitmap>) {
        val files = try {
            ctx.assets.list(folder)
        } catch (_: Throwable) {
            null
        } ?: return

        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        for (file in files) {
            val lower = file.lowercase()
            if (!lower.endsWith(".png") && !lower.endsWith(".webp")) continue
            val baseName = lower.substringBeforeLast('.')
            val dirKey = baseName.removePrefix(prefixToStrip)
            try {
                ctx.assets.open("$folder/$file").use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream, null, opts)
                    if (bmp != null) out[dirKey] = ensureArgb8888(bmp)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun loadAnimationFrames(ctx: Context, folder: String): List<Bitmap> {
        val files = try {
            ctx.assets.list(folder)
        } catch (_: Throwable) {
            null
        } ?: return emptyList()

        val imageFiles = files
            .filter {
                val lower = it.lowercase()
                lower.endsWith(".png") || lower.endsWith(".webp")
            }
            .sortedWith(compareBy({ it.substringBeforeLast('.').toIntOrNull() ?: Int.MAX_VALUE }, { it }))

        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val result = ArrayList<Bitmap>(imageFiles.size)
        for (file in imageFiles) {
            try {
                ctx.assets.open("$folder/$file").use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream, null, opts)
                    if (bmp != null) result.add(ensureArgb8888(bmp))
                }
            } catch (_: Throwable) {
            }
        }
        return result
    }

    private fun rebuildColoredSprites() {
        if (currentTheme == "liquid_glass") {
            for ((k, bmp) in rawIdleSprites) {
                idleSprites[k] = recolorLiquidGlassBitmap(bmp)
            }
            for ((k, bmp) in rawBlinkSprites) {
                blinkSprites[k] = recolorLiquidGlassBitmap(bmp)
            }
            walkLeftFrames = rawWalkLeftFrames.map { recolorLiquidGlassBitmap(it) }
            walkRightFrames = rawWalkRightFrames.map { recolorLiquidGlassBitmap(it) }

            jumpFrontFrames = rawJumpFrontFrames.map { recolorLiquidGlassBitmap(it) }
            jumpLeftFrames = rawJumpLeftFrames.map { recolorLiquidGlassBitmap(it) }
            jumpRightFrames = rawJumpRightFrames.map { recolorLiquidGlassBitmap(it) }
            jumpFrames = rawJumpFrames.map { recolorLiquidGlassBitmap(it) }

            petFrames = rawPetFrames.map { recolorLiquidGlassBitmap(it) }
            flyFront = rawFlyFront?.let { recolorLiquidGlassBitmap(it) }
            flyLeft = rawFlyLeft?.let { recolorLiquidGlassBitmap(it) }
            flyRight = rawFlyRight?.let { recolorLiquidGlassBitmap(it) }

            angryFront = rawAngryFront?.let { recolorLiquidGlassBitmap(it) }
            angryLeft = rawAngryLeft?.let { recolorLiquidGlassBitmap(it) }
            angryRight = rawAngryRight?.let { recolorLiquidGlassBitmap(it) }
            return
        }

        val isDarkBody = isColorVeryDark(bodyColor)
        idleSprites.clear()
        for ((k, bmp) in rawIdleSprites) {
            idleSprites[k] = recolorBitmap(bmp, bodyColor, isDarkBody)
        }
        blinkSprites.clear()
        for ((k, bmp) in rawBlinkSprites) {
            blinkSprites[k] = recolorBitmap(bmp, bodyColor, isDarkBody)
        }
        walkLeftFrames = rawWalkLeftFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }
        walkRightFrames = rawWalkRightFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }

        jumpFrontFrames = rawJumpFrontFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }
        jumpLeftFrames = rawJumpLeftFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }
        jumpRightFrames = rawJumpRightFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }
        jumpFrames = rawJumpFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }

        petFrames = rawPetFrames.map { recolorBitmap(it, bodyColor, isDarkBody) }
        flyFront = rawFlyFront?.let { recolorBitmap(it, bodyColor, isDarkBody) }
        flyLeft = rawFlyLeft?.let { recolorBitmap(it, bodyColor, isDarkBody) }
        flyRight = rawFlyRight?.let { recolorBitmap(it, bodyColor, isDarkBody) }

        angryFront = rawAngryFront?.let { recolorBitmap(it, bodyColor, isDarkBody) }
        angryLeft = rawAngryLeft?.let { recolorBitmap(it, bodyColor, isDarkBody) }
        angryRight = rawAngryRight?.let { recolorBitmap(it, bodyColor, isDarkBody) }
    }

    private fun isColorVeryDark(color: Int): Boolean {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        return hsv[2] < 0.36f
    }

    private fun recolorBitmap(src: Bitmap, targetColor: Int, lightEyes: Boolean): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val targetHsv = FloatArray(3)
        Color.colorToHSV(targetColor, targetHsv)
        val pxHsv = FloatArray(3)

        var maxBodyV = 0.01f
        for (c in pixels) {
            if (Color.alpha(c) < 20) continue
            Color.colorToHSV(c, pxHsv)
            if (pxHsv[2] > 0.28f && pxHsv[2] > maxBodyV) {
                maxBodyV = pxHsv[2]
            }
        }

        for (i in pixels.indices) {
            val c = pixels[i]
            val a = Color.alpha(c)
            if (a < 20) {
                pixels[i] = c
                continue
            }
            Color.colorToHSV(c, pxHsv)
            if (pxHsv[2] <= 0.28f) {
                pixels[i] = if (lightEyes) Color.argb(a, 248, 250, 252) else c
            } else {
                val relV = (pxHsv[2] / maxBodyV).coerceIn(0.35f, 1.0f)
                pxHsv[0] = targetHsv[0]
                pxHsv[1] = targetHsv[1]
                pxHsv[2] = (targetHsv[2] * relV).coerceIn(0f, 1f)
                pixels[i] = Color.HSVToColor(a, pxHsv)
            }
        }
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Эффект «Liquid Glass»: полупрозрачное переливающееся стекло с яркими пиксельными бликами
     * по верхнему/левому краю силуэта и мягким холодным оттенком в глубине.
     */
    private fun recolorLiquidGlassBitmap(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val result = IntArray(w * h)

        val pxHsv = FloatArray(3)
        val wf = (w - 1).coerceAtLeast(1).toFloat()
        val hf = (h - 1).coerceAtLeast(1).toFloat()

        fun isOpaqueAt(x: Int, y: Int): Boolean {
            if (x < 0 || x >= w || y < 0 || y >= h) return false
            return Color.alpha(pixels[y * w + x]) >= 20
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                val idx = y * w + x
                val c = pixels[idx]
                val a = Color.alpha(c)
                if (a < 20) {
                    result[idx] = c
                    continue
                }
                Color.colorToHSV(c, pxHsv)
                if (pxHsv[2] <= 0.28f) {
                    // Глаза и тёмные акценты остаются чёткими и контрастными
                    result[idx] = Color.argb(a, 15, 23, 42)
                    continue
                }

                val topEdge = !isOpaqueAt(x, y - 1)
                val leftEdge = !isOpaqueAt(x - 1, y)
                val bottomEdge = !isOpaqueAt(x, y + 1)
                val rightEdge = !isOpaqueAt(x + 1, y)

                val t = ((x / wf) * 0.45f + (y / hf) * 0.55f).coerceIn(0f, 1f)
                // Градиент жидкого стекла: от льдисто-голубого к мягкому лавандово-аквамариновому
                var r = (195 + (142 - 195) * t).toInt()
                var g = (245 + (212 - 245) * t).toInt()
                var b = (255 + (252 - 255) * t).toInt()
                var outAlpha = (145 + (175 - 145) * (1f - t * 0.4f)).toInt()

                // Диагональный внутренний блик стекла
                val diag = (x / wf) - (y / hf)
                if (diag in -0.14f..0.08f) {
                    r = (r + 45).coerceAtMost(255)
                    g = (g + 15).coerceAtMost(255)
                    b = 255
                    outAlpha = (outAlpha + 40).coerceAtMost(220)
                }

                // Яркая стеклянная кромка сверху и слева
                if (topEdge || leftEdge) {
                    r = 240
                    g = 252
                    b = 255
                    outAlpha = 232
                } else if (bottomEdge || rightEdge) {
                    // Холодная преломляющая кромка снизу/справа
                    r = 125
                    g = 205
                    b = 255
                    outAlpha = 205
                }

                val finalAlpha = ((outAlpha * (a / 255f)).toInt()).coerceIn(0, 255)
                result[idx] = Color.argb(finalAlpha, r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
            }
        }
        out.setPixels(result, 0, w, 0, 0, w, h)
        return out
    }

    private fun nextDirectionDelay(): Float {
        return (lookDirectionIntervalSec * (0.75f + Random.nextFloat() * 0.5f)).coerceAtLeast(0.5f)
    }

    private fun pickRandomDirection() {
        if (availableDirections.isEmpty()) return
        if (availableDirections.size == 1) {
            currentDirection = availableDirections[0]
            return
        }
        var next = availableDirections[Random.nextInt(availableDirections.size)]
        if (next == currentDirection && Random.nextFloat() < 0.7f) {
            next = availableDirections[Random.nextInt(availableDirections.size)]
        }
        currentDirection = next
    }

    fun applyConfig(
        theme: String,
        pixelSize: Int,
        selectedHat: String,
        landingMs: Int = 75,
        jumpMinPx: Int = 7,
        jumpMaxPx: Int = 15,
        lookDirSec: Float = 3.0f,
        customHex: String = "#7C89D6",
        hatOffsetX: Int = 0,
        hatOffsetY: Int = 0
    ) {
        p = pixelSize.toFloat()
        if (selectedHat != "__live_preview__" &&
            (selectedHatFile != selectedHat || (selectedHat.isNotEmpty() && hatBitmap == null))
        ) {
            selectedHatFile = selectedHat
            reloadSelectedHatBitmap(context)
        }
        if (selectedHat != "__live_preview__") {
            val (ox, oy) = HatRepository.getHatOffset(context, selectedHat)
            hatOffsetXPx = if (selectedHat.startsWith(HatRepository.CUSTOM_PREFIX)) ox else hatOffsetX.coerceIn(-16, 16)
            hatOffsetYPx = if (selectedHat.startsWith(HatRepository.CUSTOM_PREFIX)) oy else hatOffsetY.coerceIn(-16, 16)
        }
        landingDurationSec = (landingMs.coerceIn(25, 400) / 1000f)
        jumpHeightMinPx = jumpMinPx.coerceIn(3, 30)
        jumpHeightMaxPx = jumpMaxPx.coerceIn(jumpHeightMinPx, 35)
        lookDirectionIntervalSec = lookDirSec.coerceIn(0.8f, 15.0f)
        if (directionTimer > lookDirectionIntervalSec * 1.5f) {
            directionTimer = nextDirectionDelay()
        }
        currentTheme = theme
        customColorHex = customHex
        bodyColor = ClawdBehaviorConfig(theme = theme, customColorHex = customHex).resolveBodyColor()
        eyeColor = if (isColorVeryDark(bodyColor)) Color.parseColor("#F8FAFC") else Color.parseColor("#141519")
        rebuildColoredSprites()
        if (isPreviewMode) {
            invalidate()
        }
    }

    fun setWalking(walking: Boolean, movingRight: Boolean) {
        val wasWalking = isWalking
        isWalking = walking
        facingRight = movingRight
        if (walking) {
            petAfterglowTimer = 0f
        }
        if (wasWalking && !walking) {
            val dirKey = if (movingRight) "right" else "left"
            if (idleSprites.containsKey(dirKey)) {
                currentDirection = dirKey
            } else {
                pickRandomDirection()
            }
            directionTimer = nextDirectionDelay()
        }
    }

    fun isJumpBusy(): Boolean = jumpState != JumpVisualState.NONE

    fun isHighJumpActive(): Boolean = jumpState != JumpVisualState.NONE && isHighBoostedJump

    fun isLowTapJumpActive(): Boolean = jumpState != JumpVisualState.NONE && isLowTapJump

    /**
     * Быстрый невысокий прыжок по одиночному нажатию (на 3 пикселя, за ~0.38 сек).
     */
    fun startLowTapJump(movingRight: Boolean = facingRight) {
        jumpState = JumpVisualState.JUMP_ANIM
        jumpAnimTime = 0f
        jumpVerticalOffsetScreenPx = 0f
        jumpStartOffsetScreenPx = 0f
        isLowTapJump = true
        isHighBoostedJump = false
        isWalking = false
        isFallingPose = false
        isTouchSquashing = false
        petAfterglowTimer = 0f
        facingRight = movingRight

        currentClimbDeltaScreenPx = 0f
        currentJumpApexScreenPx = 3f * p

        // Быстрый цикл: ~0.38 сек всего (взлёт к 0.16с, приземление к 0.28с, финиш к 0.38с)
        jumpTakeoffEndSec = 0.04f
        jumpApexSec = 0.16f
        jumpTouchDownSec = 0.28f

        val dirKey = if (movingRight) "right" else "left"
        if (idleSprites.containsKey(dirKey)) {
            currentDirection = dirKey
        }
    }

    /**
     * Повторное нажатие в процессе прыжка: подпрыгивает на 20-30 пикселей относительно высоты начала прыжка.
     */
    fun boostToHighJump() {
        val highPx = 20 + Random.nextInt(11) // 20..30 пикселей
        val targetApexScreenPx = highPx * p

        jumpState = JumpVisualState.JUMP_ANIM
        isLowTapJump = false
        isHighBoostedJump = true
        isWalking = false
        isFallingPose = false
        isTouchSquashing = false
        petAfterglowTimer = 0f

        // Продолжаем плавно с текущей высоты прыжка до новой вершины (20-30 px относительно высоты старта)
        jumpStartOffsetScreenPx = jumpVerticalOffsetScreenPx
        currentClimbDeltaScreenPx = 0f
        currentJumpApexScreenPx = max(targetApexScreenPx, jumpVerticalOffsetScreenPx + 12f * p)

        jumpTakeoffEndSec = 0.02f
        jumpApexSec = 0.27f
        jumpTouchDownSec = 0.56f
        jumpAnimTime = jumpTakeoffEndSec
    }

    fun startJumpAnimation(climbDeltaScreenPx: Float = 0f, movingRight: Boolean = true) {
        jumpState = JumpVisualState.JUMP_ANIM
        jumpAnimTime = 0f
        jumpVerticalOffsetScreenPx = 0f
        jumpStartOffsetScreenPx = 0f
        isLowTapJump = false
        isHighBoostedJump = false
        isWalking = false
        isFallingPose = false
        isTouchSquashing = false
        petAfterglowTimer = 0f
        facingRight = movingRight

        jumpTakeoffEndSec = 0.14f
        jumpApexSec = 0.43f
        jumpTouchDownSec = 0.67f

        val minH = jumpHeightMinPx
        val maxH = jumpHeightMaxPx.coerceAtLeast(minH)
        val randomJumpPx = if (minH == maxH) {
            minH.toFloat()
        } else {
            minH + Random.nextFloat() * (maxH - minH)
        }
        val baseApexScreenPx = randomJumpPx * p

        if (climbDeltaScreenPx > 4f) {
            currentClimbDeltaScreenPx = climbDeltaScreenPx
            currentJumpApexScreenPx = climbDeltaScreenPx + max(4f * p, baseApexScreenPx * 0.45f)
        } else {
            currentClimbDeltaScreenPx = 0f
            currentJumpApexScreenPx = baseApexScreenPx
        }

        val dirKey = if (movingRight) "right" else "left"
        if (idleSprites.containsKey(dirKey)) {
            currentDirection = dirKey
        }
    }

    fun startLandingAfterBounce() {
        isFallingPose = false
        isLowTapJump = false
        isHighBoostedJump = false
        isTouchSquashing = false
        val activeJumpSet = activeJumpFrames()
        if (activeJumpSet.isNotEmpty()) {
            jumpState = JumpVisualState.LANDING
            landingTimer = landingDurationSec
            jumpVerticalOffsetScreenPx = 0f
            jumpStartOffsetScreenPx = 0f
            currentClimbDeltaScreenPx = 0f
            val dirKey = if (facingRight) "right" else "left"
            if (idleSprites.containsKey(dirKey)) {
                currentDirection = dirKey
            }
        } else {
            jumpState = JumpVisualState.NONE
            jumpVerticalOffsetScreenPx = 0f
            jumpStartOffsetScreenPx = 0f
            currentClimbDeltaScreenPx = 0f
        }
    }

    fun clearJumpState() {
        jumpState = JumpVisualState.NONE
        jumpVerticalOffsetScreenPx = 0f
        jumpStartOffsetScreenPx = 0f
        currentClimbDeltaScreenPx = 0f
        isLowTapJump = false
        isHighBoostedJump = false
    }

    private fun baseSpriteWidth(): Float = baseGridW * p
    private fun baseSpriteHeight(): Float = baseGridH * p

    fun spriteWidth(): Int = baseSpriteWidth().toInt().coerceAtLeast(64)
    fun spriteHeight(): Int = baseSpriteHeight().toInt().coerceAtLeast(64)

    fun feetOffsetFromTop(): Float = baseSpriteHeight()
    fun bodyLeftOffset(): Float = 0f
    fun bodyWidth(): Float = baseSpriteWidth()

    fun stepAnimation(dt: Float): Boolean {
        animTime += dt
        var climbCompletedNow = false

        if (isPetting) {
            petAnimTime += dt * petSpeedMultiplier
        } else if (petAfterglowTimer > 0f) {
            petAfterglowTimer = (petAfterglowTimer - dt).coerceAtLeast(0f)
        }

        if (isAngry) {
            angryTimer -= dt
            if (angryTimer <= 0f) {
                isAngry = false
                angryTimer = 0f
            }
        }

        // Обновление частиц сердечек
        if (heartParticles.isNotEmpty()) {
            val it = heartParticles.iterator()
            while (it.hasNext()) {
                val h = it.next()
                h.age += dt
                if (h.age >= h.maxAge) {
                    it.remove()
                } else {
                    h.x += (h.vx + sin(h.age * 7f + h.phase) * 28f) * dt
                    h.y += h.vy * dt
                }
            }
        }

        if (phraseTimer > 0f) {
            phraseTimer -= dt
            if (phraseTimer <= 0f) {
                currentPhrase = null
            }
        }

        val landStep1 = if (isLowTapJump) 0.025f else 0.05f
        val landStep2 = if (isLowTapJump) 0.035f else landingDurationSec
        val landStep3 = if (isLowTapJump) 0.025f else 0.06f
        val landStep4 = if (isLowTapJump) 0.015f else 0.05f

        val t8End = jumpTouchDownSec + landStep1
        val t9End = t8End + landStep2
        val t10End = t9End + landStep3
        val t11End = t10End + landStep4

        if (jumpState == JumpVisualState.JUMP_ANIM) {
            jumpAnimTime += dt
            if (jumpAnimTime >= t11End) {
                jumpState = JumpVisualState.NONE
                if (currentClimbDeltaScreenPx > 0f) {
                    climbCompletedNow = true
                }
                jumpVerticalOffsetScreenPx = 0f
                jumpStartOffsetScreenPx = 0f
                currentClimbDeltaScreenPx = 0f
                isLowTapJump = false
                isHighBoostedJump = false
            } else if (jumpAnimTime <= jumpTakeoffEndSec) {
                jumpVerticalOffsetScreenPx = jumpStartOffsetScreenPx
            } else if (jumpAnimTime < jumpApexSec) {
                val u = ((jumpAnimTime - jumpTakeoffEndSec) / (jumpApexSec - jumpTakeoffEndSec)).coerceIn(0f, 1f)
                val easeOut = 1f - (1f - u).pow(2f)
                jumpVerticalOffsetScreenPx = jumpStartOffsetScreenPx + easeOut * (currentJumpApexScreenPx - jumpStartOffsetScreenPx)
            } else if (jumpAnimTime < jumpTouchDownSec) {
                val u = ((jumpAnimTime - jumpApexSec) / (jumpTouchDownSec - jumpApexSec)).coerceIn(0f, 1f)
                val easeIn = u.pow(2f)
                jumpVerticalOffsetScreenPx = currentJumpApexScreenPx - easeIn * (currentJumpApexScreenPx - currentClimbDeltaScreenPx)
            } else {
                jumpVerticalOffsetScreenPx = currentClimbDeltaScreenPx
            }
        } else if (jumpState == JumpVisualState.LANDING) {
            jumpVerticalOffsetScreenPx = 0f
            landingTimer -= dt
            if (landingTimer <= 0f) {
                jumpState = JumpVisualState.NONE
            }
        } else {
            jumpVerticalOffsetScreenPx = 0f
        }

        val currentHeadScreenY = (if (isPreviewMode) 0f else drawY) - jumpVerticalOffsetScreenPx
        if (!prevScreenY.isNaN() && dt > 0f) {
            val dy = currentHeadScreenY - prevScreenY
            if (!climbCompletedNow) {
                if (dy > 0.5f) {
                    hatLagOffsetScreenPx -= dy * 0.44f
                } else if (dy < -0.5f) {
                    hatLagOffsetScreenPx -= dy * 0.28f
                }
            }
        }
        prevScreenY = currentHeadScreenY

        val springK = 55f
        val damping = 9.5f
        val force = -springK * hatLagOffsetScreenPx - damping * hatLagVelocity
        hatLagVelocity += force * dt
        hatLagOffsetScreenPx += hatLagVelocity * dt
        hatLagOffsetScreenPx = hatLagOffsetScreenPx.coerceIn(-3.5f * p, 0.45f * p)

        blinkTimer -= dt
        if (blinkTimer <= 0f) {
            isBlinking = true
            if (blinkTimer <= -0.16f) {
                isBlinking = false
                blinkTimer = 1.8f + Random.nextFloat() * 2.6f
            }
        }

        if (!isWalking && !isPetting && petAfterglowTimer <= 0f && !isFallingPose && !isTouchSquashing && jumpState == JumpVisualState.NONE && availableDirections.size > 1) {
            directionTimer -= dt
            if (directionTimer <= 0f) {
                pickRandomDirection()
                directionTimer = nextDirectionDelay()
            }
        }

        return climbCompletedNow
    }

    private fun activeJumpFrames(): List<Bitmap> {
        return if (facingRight && jumpRightFrames.isNotEmpty()) {
            jumpRightFrames
        } else if (!facingRight && jumpLeftFrames.isNotEmpty()) {
            jumpLeftFrames
        } else if (jumpFrontFrames.isNotEmpty()) {
            jumpFrontFrames
        } else {
            jumpFrames
        }
    }

    /**
     * Подбирает набор кадров прыжка для приплющивания при удержании пальца (с учётом текущего направления).
     */
    private fun squashJumpFrames(): List<Bitmap> {
        return when {
            currentDirection == "right" && jumpRightFrames.isNotEmpty() -> jumpRightFrames
            currentDirection == "left" && jumpLeftFrames.isNotEmpty() -> jumpLeftFrames
            currentDirection == "front" && jumpFrontFrames.isNotEmpty() -> jumpFrontFrames
            facingRight && jumpRightFrames.isNotEmpty() -> jumpRightFrames
            !facingRight && jumpLeftFrames.isNotEmpty() -> jumpLeftFrames
            jumpFrontFrames.isNotEmpty() -> jumpFrontFrames
            else -> jumpFrames
        }
    }

    private fun frameByIndex(set: List<Bitmap>, idx: Int): Bitmap? {
        if (set.isEmpty()) return null
        return set[idx.coerceIn(0, set.size - 1)]
    }

    private fun pickPetFramePingPong(): Bitmap? {
        if (petFrames.isEmpty()) return null
        if (petFrames.size == 1) return petFrames[0]
        val period = (petFrames.size - 1) * 2
        val step = ((petAnimTime * 7.5f).toInt() % period + period) % period
        val idx = if (step < petFrames.size) step else period - step
        return petFrames[idx.coerceIn(0, petFrames.size - 1)]
    }

    private fun pickFlySprite(): Bitmap? {
        return when (fallDirection) {
            "left" -> flyLeft ?: flyFront ?: flyRight
            "right" -> flyRight ?: flyFront ?: flyLeft
            else -> flyFront ?: flyLeft ?: flyRight
        }
    }

    private fun pickAngrySprite(): Bitmap? {
        return when (currentDirection) {
            "left" -> angryLeft ?: angryFront ?: angryRight
            "right" -> angryRight ?: angryFront ?: angryLeft
            else -> angryFront ?: angryLeft ?: angryRight
        }
    }

    private fun pickJumpFrameByTimeline(): Bitmap? {
        val set = activeJumpFrames()
        if (set.isEmpty()) return null
        val t = jumpAnimTime
        val f0 = jumpTakeoffEndSec * 0.35f
        val f2 = jumpTakeoffEndSec + (jumpApexSec - jumpTakeoffEndSec) * 0.18f
        val landStep1 = if (isLowTapJump) 0.025f else 0.05f
        val landStep2 = if (isLowTapJump) 0.035f else landingDurationSec
        val landStep3 = if (isLowTapJump) 0.025f else 0.06f
        val t8End = jumpTouchDownSec + landStep1
        val t9End = t8End + landStep2
        val t10End = t9End + landStep3

        return when {
            t < f0 -> frameByIndex(set, 0)
            t < jumpTakeoffEndSec -> frameByIndex(set, 1)
            t < f2 -> frameByIndex(set, 2)
            t < jumpApexSec -> {
                val u = ((t - f2) / (jumpApexSec - f2)).coerceIn(0f, 0.999f)
                if (u < 0.5f) frameByIndex(set, 3) else frameByIndex(set, 4)
            }
            t < jumpTouchDownSec -> {
                val u = ((t - jumpApexSec) / (jumpTouchDownSec - jumpApexSec)).coerceIn(0f, 0.999f)
                when {
                    u < 0.34f -> frameByIndex(set, 5)
                    u < 0.68f -> frameByIndex(set, 6)
                    else -> frameByIndex(set, 7)
                }
            }
            t < t8End -> frameByIndex(set, 8)
            t < t9End -> frameByIndex(set, 9)
            t < t10End -> frameByIndex(set, 10)
            else -> frameByIndex(set, 11)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val activeSet = activeJumpFrames()
        val squashSet = squashJumpFrames()
        val bmp: Bitmap? = when {
            isPetting && petFrames.isNotEmpty() -> {
                pickPetFramePingPong()
            }
            petAfterglowTimer > 0f && petFrames.isNotEmpty() -> {
                // После поглаживания оставляем довольное «личико приятности» (последний кадр pet-анимации)
                petFrames.last()
            }
            isTouchSquashing && squashSet.isNotEmpty() -> {
                // Кадр 9.png (индекс 9 в 0..11) — приплюснутый Клодик при удержании пальца
                frameByIndex(squashSet, 9)
            }
            jumpState == JumpVisualState.LANDING && activeSet.isNotEmpty() -> {
                if (landingTimer > landingDurationSec * 0.4f) frameByIndex(activeSet, 9) else frameByIndex(activeSet, 10)
            }
            jumpState == JumpVisualState.JUMP_ANIM && activeSet.isNotEmpty() -> {
                pickJumpFrameByTimeline()
            }
            isFallingPose && pickFlySprite() != null -> {
                pickFlySprite()
            }
            isAngry && pickAngrySprite() != null -> {
                pickAngrySprite()
            }
            isWalking -> {
                val frames = if (facingRight) walkRightFrames else walkLeftFrames
                if (frames.isNotEmpty()) {
                    val idx = ((animTime * 6.5f).toInt() % frames.size).coerceIn(0, frames.size - 1)
                    frames[idx]
                } else {
                    val dirKey = if (facingRight) "right" else "left"
                    idleSprites[dirKey] ?: idleSprites[currentDirection]
                }
            }
            idleSprites.isNotEmpty() -> {
                if (isBlinking) {
                    blinkSprites[currentDirection] ?: idleSprites[currentDirection]
                } else {
                    idleSprites[currentDirection]
                }
            }
            else -> null
        }

        val baseW = baseSpriteWidth()
        val baseH = baseSpriteHeight()

        val baseLeft: Float
        val groundBottom: Float
        if (isPreviewMode && width > 0 && height > 0) {
            baseLeft = (width - baseW) / 2f
            groundBottom = height * 0.84f
        } else {
            baseLeft = drawX
            groundBottom = drawY + baseH
        }

        val currentBottom = groundBottom - jumpVerticalOffsetScreenPx
        var visualTop = currentBottom - baseH
        val centerX = baseLeft + baseW / 2f

        if (bmp != null) {
            val actualW = bmp.width * p
            val actualH = bmp.height * p
            val left = (centerX - actualW / 2f).toInt()
            val bottom = currentBottom.toInt()
            val top = (bottom - actualH).toInt()
            visualTop = top.toFloat()
            spriteDstRect.set(left, top, (left + actualW).toInt(), bottom)
            canvas.drawBitmap(bmp, null, spriteDstRect, bitmapPaint)
        } else {
            val topY = currentBottom - baseH
            visualTop = topY
            fallbackPaint.color = bodyColor
            canvas.drawRect(baseLeft, topY, baseLeft + baseW, topY + baseH * 0.72f, fallbackPaint)
            fallbackPaint.color = eyeColor
            if (isBlinking) {
                canvas.drawRect(baseLeft + baseW * 0.25f, topY + baseH * 0.30f, baseLeft + baseW * 0.37f, topY + baseH * 0.36f, fallbackPaint)
                canvas.drawRect(baseLeft + baseW * 0.63f, topY + baseH * 0.30f, baseLeft + baseW * 0.75f, topY + baseH * 0.36f, fallbackPaint)
            } else {
                canvas.drawRect(baseLeft + baseW * 0.27f, topY + baseH * 0.22f, baseLeft + baseW * 0.36f, topY + baseH * 0.42f, fallbackPaint)
                canvas.drawRect(baseLeft + baseW * 0.64f, topY + baseH * 0.22f, baseLeft + baseW * 0.73f, topY + baseH * 0.42f, fallbackPaint)
            }
        }

        val hat = hatBitmap
        if (selectedHatFile.isNotEmpty() && hat != null && hat.width > 0 && hat.height > 0) {
            val hatW = hat.width * p
            val hatH = hat.height * p
            val hatLeft = (centerX - hatW / 2f + hatOffsetXPx * p).toInt()
            val overlapPx = if (selectedHatFile.equals("hatears.png", ignoreCase = true)) 3f else 1f
            val hatBottom = (visualTop + overlapPx * p + hatLagOffsetScreenPx + hatOffsetYPx * p).toInt()
            val hatTop = (hatBottom - hatH).toInt()
            hatDstRect.set(hatLeft, hatTop, (hatLeft + hatW).toInt(), hatBottom)
            canvas.drawBitmap(hat, null, hatDstRect, bitmapPaint)
            visualTop = minOf(visualTop, hatTop.toFloat())
        }

        if (heartParticles.isNotEmpty()) {
            drawHearts(canvas)
        }

        val phrase = currentPhrase
        if (!phrase.isNullOrBlank()) {
            drawSpeechBubble(canvas, phrase, centerX, visualTop)
        }
    }

    private fun drawHearts(canvas: Canvas) {
        val hBmp = heartBitmap
        for (h in heartParticles) {
            val alphaRatio = (1f - (h.age / h.maxAge)).coerceIn(0f, 1f)
            val alphaInt = (alphaRatio * 255f).roundToInt().coerceIn(0, 255)
            heartPaint.alpha = alphaInt
            heartPaint.colorFilter = null
            heartPaint.shader = null
            heartPaint.isFilterBitmap = false
            heartPaint.isAntiAlias = false

            if (hBmp != null && !hBmp.isRecycled && hBmp.width > 0 && hBmp.height > 0) {
                val hw = (hBmp.width * p * 0.65f * h.scale).roundToInt().coerceAtLeast(hBmp.width)
                val hh = (hBmp.height * p * 0.65f * h.scale).roundToInt().coerceAtLeast(hBmp.height)
                val l = (h.x - hw / 2f).roundToInt()
                val t = (h.y - hh / 2f).roundToInt()
                heartSrcRect.set(0, 0, hBmp.width, hBmp.height)
                heartDstRect.set(l, t, l + hw, t + hh)
                canvas.drawBitmap(hBmp, heartSrcRect, heartDstRect, heartPaint)
            } else {
                // Пиксельное сердечко 7x6, если текстура не найдена в assets
                fallbackPaint.color = Color.argb(alphaInt, 244, 63, 94)
                val px = (p * 0.55f * h.scale).coerceAtLeast(2f)
                val rows = arrayOf(
                    intArrayOf(0, 1, 1, 0, 1, 1, 0),
                    intArrayOf(1, 1, 1, 1, 1, 1, 1),
                    intArrayOf(1, 1, 1, 1, 1, 1, 1),
                    intArrayOf(0, 1, 1, 1, 1, 1, 0),
                    intArrayOf(0, 0, 1, 1, 1, 0, 0),
                    intArrayOf(0, 0, 0, 1, 0, 0, 0)
                )
                val startX = h.x - (7 * px) / 2f
                val startY = h.y - (6 * px) / 2f
                for (r in rows.indices) {
                    for (c in rows[r].indices) {
                        if (rows[r][c] == 1) {
                            canvas.drawRect(
                                startX + c * px,
                                startY + r * px,
                                startX + (c + 1) * px,
                                startY + (r + 1) * px,
                                fallbackPaint
                            )
                        }
                    }
                }
            }
        }
    }

    private fun drawSpeechBubble(canvas: Canvas, text: String, anchorCenterX: Float, anchorTopY: Float) {
        val density = resources.displayMetrics.density
        bubbleTextPaint.textSize = (12.5f * density).coerceIn(26f, 44f)

        val alphaRatio = when {
            phraseTimer < 0.35f -> (phraseTimer / 0.35f).coerceIn(0f, 1f)
            phraseTotalDuration - phraseTimer < 0.18f -> ((phraseTotalDuration - phraseTimer) / 0.18f).coerceIn(0f, 1f)
            else -> 1f
        }
        val alphaInt = (alphaRatio * 255).toInt().coerceIn(0, 255)
        bubbleBgPaint.alpha = (alphaRatio * 250).toInt().coerceIn(0, 255)
        bubbleBorderPaint.alpha = alphaInt
        bubbleTextPaint.alpha = alphaInt

        val padH = 12f * density
        val padV = 6.5f * density
        val textW = bubbleTextPaint.measureText(text)
        val fm = bubbleTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent

        val boxW = textW + padH * 2f
        val boxH = textH + padV * 2f

        val maxCanvasW = max(width.toFloat(), boxW + 16f)
        val margin = 8f * density
        val left = (anchorCenterX - boxW / 2f).coerceIn(margin, (maxCanvasW - boxW - margin).coerceAtLeast(margin))
        val bottom = (anchorTopY - 11f * density).coerceAtLeast(boxH + margin)
        val top = bottom - boxH

        bubbleRect.set(left, top, left + boxW, bottom)
        val radius = 14f * density
        canvas.drawRoundRect(bubbleRect, radius, radius, bubbleBgPaint)
        canvas.drawRoundRect(bubbleRect, radius, radius, bubbleBorderPaint)

        val dotX = anchorCenterX.coerceIn(left + radius, left + boxW - radius)
        val dot1Y = bottom + 3.5f * density
        val dot2Y = bottom + 8.0f * density
        canvas.drawCircle(dotX, dot1Y, 3.0f * density, bubbleBgPaint)
        canvas.drawCircle(dotX, dot1Y, 3.0f * density, bubbleBorderPaint)
        canvas.drawCircle(dotX - 1.5f * density, dot2Y, 1.9f * density, bubbleBgPaint)
        canvas.drawCircle(dotX - 1.5f * density, dot2Y, 1.9f * density, bubbleBorderPaint)

        val textX = left + padH
        val textY = top + padV - fm.ascent
        canvas.drawText(text, textX, textY, bubbleTextPaint)
    }
}


object HatRepository {
    const val CUSTOM_PREFIX = "custom:"
    private const val CUSTOM_DIR = "custom_hats"
    private const val CUSTOM_PREFS = "pixel_clawd_custom_hats"
    private val IGNORED_FILES = setOf("heart.png", "love.png")

    data class HatItem(
        val fileName: String,
        val displayName: String,
        val previewBitmap: Bitmap?,
        val isCustom: Boolean = false
    )

    fun loadHatBitmap(ctx: Context, hatKey: String): Bitmap? {
        if (hatKey.isBlank()) return null
        val opts = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        if (hatKey.startsWith(CUSTOM_PREFIX)) {
            val rawName = hatKey.removePrefix(CUSTOM_PREFIX)
            val file = java.io.File(java.io.File(ctx.filesDir, CUSTOM_DIR), rawName)
            if (!file.exists()) return null
            return try {
                java.io.FileInputStream(file).use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)?.let {
                        if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false)
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }
        val candidates = listOf("items/$hatKey", "sprites/items/$hatKey", hatKey)
        for (path in candidates) {
            try {
                ctx.assets.open(path).use { stream ->
                    val decoded = BitmapFactory.decodeStream(stream, null, opts)
                    if (decoded != null && decoded.width > 0 && decoded.height > 0) {
                        return if (decoded.config == Bitmap.Config.ARGB_8888) decoded else decoded.copy(Bitmap.Config.ARGB_8888, false)
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun saveCustomHat(
        ctx: Context,
        displayName: String,
        bitmap16x16: Bitmap,
        offsetX: Int = 0,
        offsetY: Int = 0
    ): String {
        val dir = java.io.File(ctx.filesDir, CUSTOM_DIR)
        if (!dir.exists()) dir.mkdirs()
        val rawFileName = "hat_${System.currentTimeMillis()}.png"
        val outFile = java.io.File(dir, rawFileName)
        java.io.FileOutputStream(outFile).use { fos ->
            bitmap16x16.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        val cleanName = displayName.trim().ifEmpty { "Моя шапка" }
        ctx.getSharedPreferences(CUSTOM_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("name_$rawFileName", cleanName)
            .putInt("offx_$rawFileName", offsetX.coerceIn(-16, 16))
            .putInt("offy_$rawFileName", offsetY.coerceIn(-16, 16))
            .apply()
        return "$CUSTOM_PREFIX$rawFileName"
    }

    fun getHatOffset(ctx: Context, hatKey: String): Pair<Int, Int> {
        if (!hatKey.startsWith(CUSTOM_PREFIX)) return 0 to 0
        val rawFileName = hatKey.removePrefix(CUSTOM_PREFIX)
        val sp = ctx.getSharedPreferences(CUSTOM_PREFS, Context.MODE_PRIVATE)
        val ox = sp.getInt("offx_$rawFileName", 0).coerceIn(-16, 16)
        val oy = sp.getInt("offy_$rawFileName", 0).coerceIn(-16, 16)
        return ox to oy
    }

    fun deleteCustomHat(ctx: Context, hatKey: String): Boolean {
        if (!hatKey.startsWith(CUSTOM_PREFIX)) return false
        val rawFileName = hatKey.removePrefix(CUSTOM_PREFIX)
        val file = java.io.File(java.io.File(ctx.filesDir, CUSTOM_DIR), rawFileName)
        val deleted = if (file.exists()) file.delete() else true
        ctx.getSharedPreferences(CUSTOM_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove("name_$rawFileName")
            .remove("offx_$rawFileName")
            .remove("offy_$rawFileName")
            .apply()
        return deleted
    }

    fun listAvailableHats(ctx: Context): List<HatItem> {
        val candidateFolders = listOf("items", "sprites/items")
        val foundNames = LinkedHashSet<String>()
        var activeFolder = "items"

        for (folder in candidateFolders) {
            val files = try {
                ctx.assets.list(folder)
            } catch (_: Throwable) {
                null
            }
            if (!files.isNullOrEmpty()) {
                activeFolder = folder
                for (f in files) {
                    val lower = f.lowercase()
                    if (!lower.endsWith(".png") && !lower.endsWith(".webp")) continue
                    if (lower in IGNORED_FILES) continue
                    foundNames.add(f)
                }
                if (foundNames.isNotEmpty()) break
            }
        }

        val opts = BitmapFactory.Options().apply { inScaled = false }
        val builtIn = foundNames.sorted().map { fileName ->
            val bmp = try {
                ctx.assets.open("$activeFolder/$fileName").use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } catch (_: Throwable) {
                null
            }
            HatItem(
                fileName = fileName,
                displayName = formatHatName(fileName),
                previewBitmap = bmp,
                isCustom = false
            )
        }

        val customDir = java.io.File(ctx.filesDir, CUSTOM_DIR)
        val customPrefs = ctx.getSharedPreferences(CUSTOM_PREFS, Context.MODE_PRIVATE)
        val customFiles = customDir.listFiles { f ->
            f.isFile && f.name.lowercase().endsWith(".png")
        }?.sortedByDescending { it.lastModified() }.orEmpty()

        val customHats = customFiles.map { file ->
            val bmp = try {
                java.io.FileInputStream(file).use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } catch (_: Throwable) {
                null
            }
            val label = customPrefs.getString("name_${file.name}", null)
                ?.takeIf { it.isNotBlank() }
                ?: "Моя шапка"
            HatItem(
                fileName = "$CUSTOM_PREFIX${file.name}",
                displayName = label,
                previewBitmap = bmp,
                isCustom = true
            )
        }

        return builtIn + customHats
    }

    private fun formatHatName(fileName: String): String {
        val base = fileName.substringBeforeLast('.')
        return when (base.lowercase()) {
            "newyearhat" -> "Новогодняя"
            "hatears" -> "Ушки"
            else -> base
        }
    }
}
