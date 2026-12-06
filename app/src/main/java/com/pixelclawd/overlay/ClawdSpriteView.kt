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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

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

    private var animTime = 0f
    private var blinkTimer = 2.2f
    private var isBlinking = false
    private var isWalking = false
    private var facingRight = true
    private var isPreviewMode = false

    // Состояние глажения (petting)
    private var isPetting = false
    private var petAnimTime = 0f
    private var petSpeedMultiplier = 1.0f

    // Состояние падения / полёта (задирает ручки)
    private var isFallingPose = false
    private var fallDirection = "front" // "front", "left", "right"

    private var jumpState = JumpVisualState.NONE
    private var jumpAnimTime = 0f
    private var landingTimer = 0f
    private var landingDurationSec = 0.075f

    private var jumpHeightMinPx = 7
    private var jumpHeightMaxPx = 15
    private var currentJumpApexScreenPx = 140f
    private var currentClimbDeltaScreenPx = 0f
    private var jumpVerticalOffsetScreenPx = 0f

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

    private var jumpFrontFrames: List<Bitmap> = emptyList()
    private var jumpLeftFrames: List<Bitmap> = emptyList()
    private var jumpRightFrames: List<Bitmap> = emptyList()
    private var jumpFrames: List<Bitmap> = emptyList()

    private var petFrames: List<Bitmap> = emptyList()
    private var flyFront: Bitmap? = null
    private var flyLeft: Bitmap? = null
    private var flyRight: Bitmap? = null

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
        alpha = 255
    }
    private val heartPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
        alpha = 255
    }
    private val spriteDstRect = Rect()
    private val hatDstRect = Rect()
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

    fun setPetting(active: Boolean, speedNorm: Float = 1.0f) {
        if (active && !isPetting) {
            petAnimTime = 0f
        }
        isPetting = active
        petSpeedMultiplier = speedNorm.coerceIn(0.6f, 3.2f)
        if (active) {
            isWalking = false
            isFallingPose = false
        }
    }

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

        // Анимация глажения: anims/pet/0-2.png (в assets корень anims/ попадает как "pet")
        rawPetFrames = loadAnimationFrames(ctx, "pet")
        if (rawPetFrames.isEmpty()) rawPetFrames = loadAnimationFrames(ctx, "anims/pet")
        if (rawPetFrames.isEmpty()) rawPetFrames = loadAnimationFrames(ctx, "sprites/pet")

        // Спрайты полёта/падения: sprites/fly/fly_front/fly_front.png (в assets корень sprites/ попадает как "fly/...")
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

        reloadSelectedHatBitmap(ctx)
        heartBitmap = loadSingleBitmap(
            ctx,
            listOf("items/love.png", "sprites/items/love.png", "love.png")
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
        if (loadedHatName == selectedHatFile && hatBitmap != null) return
        hatBitmap = loadSingleBitmap(
            ctx,
            listOf(
                "items/$selectedHatFile",
                "sprites/items/$selectedHatFile",
                selectedHatFile
            )
        )
        loadedHatName = selectedHatFile
    }

    private fun loadSingleBitmap(ctx: Context, candidatePaths: List<String>): Bitmap? {
        val opts = BitmapFactory.Options().apply { inScaled = false }
        for (path in candidatePaths) {
            try {
                ctx.assets.open(path).use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream, null, opts)
                    if (bmp != null) return bmp
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun loadFolderIntoMap(ctx: Context, folder: String, prefixToStrip: String, out: MutableMap<String, Bitmap>) {
        val files = try {
            ctx.assets.list(folder)
        } catch (_: Throwable) {
            null
        } ?: return

        val opts = BitmapFactory.Options().apply { inScaled = false }
        for (file in files) {
            val lower = file.lowercase()
            if (!lower.endsWith(".png") && !lower.endsWith(".webp")) continue
            val baseName = lower.substringBeforeLast('.')
            val dirKey = baseName.removePrefix(prefixToStrip)
            try {
                ctx.assets.open("$folder/$file").use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream, null, opts)
                    if (bmp != null) out[dirKey] = bmp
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

        val opts = BitmapFactory.Options().apply { inScaled = false }
        val result = ArrayList<Bitmap>(imageFiles.size)
        for (file in imageFiles) {
            try {
                ctx.assets.open("$folder/$file").use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream, null, opts)
                    if (bmp != null) result.add(bmp)
                }
            } catch (_: Throwable) {
            }
        }
        return result
    }

    private fun rebuildColoredSprites() {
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
        customHex: String = "#7C89D6"
    ) {
        p = pixelSize.toFloat()
        if (selectedHatFile != selectedHat || (selectedHat.isNotEmpty() && hatBitmap == null)) {
            selectedHatFile = selectedHat
            reloadSelectedHatBitmap(context)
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

    fun startJumpAnimation(climbDeltaScreenPx: Float = 0f, movingRight: Boolean = true) {
        jumpState = JumpVisualState.JUMP_ANIM
        jumpAnimTime = 0f
        jumpVerticalOffsetScreenPx = 0f
        isWalking = false
        isFallingPose = false
        facingRight = movingRight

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
        val activeJumpSet = activeJumpFrames()
        if (activeJumpSet.isNotEmpty()) {
            jumpState = JumpVisualState.LANDING
            landingTimer = landingDurationSec
            jumpVerticalOffsetScreenPx = 0f
            currentClimbDeltaScreenPx = 0f
            val dirKey = if (facingRight) "right" else "left"
            if (idleSprites.containsKey(dirKey)) {
                currentDirection = dirKey
            }
        } else {
            jumpState = JumpVisualState.NONE
            jumpVerticalOffsetScreenPx = 0f
            currentClimbDeltaScreenPx = 0f
        }
    }

    fun clearJumpState() {
        jumpState = JumpVisualState.NONE
        jumpVerticalOffsetScreenPx = 0f
        currentClimbDeltaScreenPx = 0f
    }

    private fun baseSpriteWidth(): Float = baseGridW * p
    private fun baseSpriteHeight(): Float = baseGridH * p

    fun spriteWidth(): Int = baseSpriteWidth().toInt().coerceAtLeast(64)
    fun spriteHeight(): Int = baseSpriteHeight().toInt().coerceAtLeast(64)

    fun feetOffsetFromTop(): Float = baseSpriteHeight()
    fun bodyLeftOffset(): Float = 0f
    fun bodyWidth(): Float = baseSpriteWidth()

    private val tFrame0End = 0.05f
    private val tFrame1End = 0.14f
    private val tFrame2End = 0.19f
    private val tApex = 0.43f
    private val tTouchDown = 0.67f

    fun stepAnimation(dt: Float): Boolean {
        animTime += dt
        var climbCompletedNow = false

        if (isPetting) {
            petAnimTime += dt * petSpeedMultiplier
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

        val t8End = tTouchDown + 0.05f
        val t9End = t8End + landingDurationSec
        val t10End = t9End + 0.06f
        val t11End = t10End + 0.05f

        if (jumpState == JumpVisualState.JUMP_ANIM) {
            jumpAnimTime += dt
            if (jumpAnimTime >= t11End) {
                jumpState = JumpVisualState.NONE
                if (currentClimbDeltaScreenPx > 0f) {
                    climbCompletedNow = true
                }
                jumpVerticalOffsetScreenPx = 0f
                currentClimbDeltaScreenPx = 0f
            } else if (jumpAnimTime <= tFrame1End) {
                jumpVerticalOffsetScreenPx = 0f
            } else if (jumpAnimTime < tApex) {
                val u = ((jumpAnimTime - tFrame1End) / (tApex - tFrame1End)).coerceIn(0f, 1f)
                val easeOut = 1f - (1f - u).pow(2f)
                jumpVerticalOffsetScreenPx = easeOut * currentJumpApexScreenPx
            } else if (jumpAnimTime < tTouchDown) {
                val u = ((jumpAnimTime - tApex) / (tTouchDown - tApex)).coerceIn(0f, 1f)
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

        if (!isWalking && !isPetting && !isFallingPose && jumpState == JumpVisualState.NONE && availableDirections.size > 1) {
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

    private fun frameByIndex(set: List<Bitmap>, idx: Int): Bitmap? {
        if (set.isEmpty()) return null
        return set[idx.coerceIn(0, set.size - 1)]
    }

    private fun pickPetFramePingPong(): Bitmap? {
        if (petFrames.isEmpty()) return null
        if (petFrames.size == 1) return petFrames[0]
        // Пинг-понг цикл: 0, 1, 2, 1, 0, 1, 2, 1... (период = 2 * (size - 1))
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

    private fun pickJumpFrameByTimeline(): Bitmap? {
        val set = activeJumpFrames()
        if (set.isEmpty()) return null
        val t = jumpAnimTime
        val t8End = tTouchDown + 0.05f
        val t9End = t8End + landingDurationSec
        val t10End = t9End + 0.06f

        return when {
            t < tFrame0End -> frameByIndex(set, 0)
            t < tFrame1End -> frameByIndex(set, 1)
            t < tFrame2End -> frameByIndex(set, 2)
            t < tApex -> {
                val u = ((t - tFrame2End) / (tApex - tFrame2End)).coerceIn(0f, 0.999f)
                if (u < 0.5f) frameByIndex(set, 3) else frameByIndex(set, 4)
            }
            t < tTouchDown -> {
                val u = ((t - tApex) / (tTouchDown - tApex)).coerceIn(0f, 0.999f)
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
        val bmp: Bitmap? = when {
            isPetting && petFrames.isNotEmpty() -> {
                pickPetFramePingPong()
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
            val hatLeft = (centerX - hatW / 2f).toInt()
            // Базово шапки налезают на 1 пикс. на голову, а hatears.png — на 3 пикс. (на 2 пикс. ниже)
            val overlapPx = if (selectedHatFile.equals("hatears.png", ignoreCase = true)) 3f else 1f
            val hatBottom = (visualTop + overlapPx * p + hatLagOffsetScreenPx).toInt()
            val hatTop = (hatBottom - hatH).toInt()
            hatDstRect.set(hatLeft, hatTop, (hatLeft + hatW).toInt(), hatBottom)
            canvas.drawBitmap(hat, null, hatDstRect, bitmapPaint)
            visualTop = minOf(visualTop, hatTop.toFloat())
        }

        // Отрисовка частиц сердечек (sprites/items/love.png)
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
            heartPaint.alpha = (alphaRatio * 255).toInt()
            if (hBmp != null && hBmp.width > 0 && hBmp.height > 0) {
                val hw = hBmp.width * p * 0.55f * h.scale
                val hh = hBmp.height * p * 0.55f * h.scale
                val l = (h.x - hw / 2f).toInt()
                val t = (h.y - hh / 2f).toInt()
                heartDstRect.set(l, t, (l + hw).toInt(), (t + hh).toInt())
                canvas.drawBitmap(hBmp, null, heartDstRect, heartPaint)
            } else {
                fallbackPaint.color = Color.argb((alphaRatio * 255).toInt(), 244, 63, 94)
                val sz = p * 1.4f * h.scale
                canvas.drawRect(h.x - sz, h.y - sz, h.x + sz, h.y + sz, fallbackPaint)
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
    private val IGNORED_FILES = setOf("heart.png", "love.png")

    data class HatItem(
        val fileName: String,
        val displayName: String,
        val previewBitmap: Bitmap?
    )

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
        return foundNames.sorted().map { fileName ->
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
                previewBitmap = bmp
            )
        }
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
