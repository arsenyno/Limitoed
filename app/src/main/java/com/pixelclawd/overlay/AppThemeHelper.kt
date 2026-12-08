package com.pixelclawd.overlay

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors

/**
 * Помощник тем оформления приложения:
 * - "monet" — стандартный Material You (Dynamic Colors)
 * - "liquid_glass" — Liquid Glass в стиле HyperOS 4 (дымчатое стекло с мягким размытым фоном,
 *   тонкими бликующими гранями и контрастными матово-белыми активными кнопками).
 */
object AppThemeHelper {

    data class Palette(
        val isLiquidGlass: Boolean,
        val isNight: Boolean,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val primary: Int,
        val secondaryContainer: Int,
        val surfaceContainerLow: Int,
        val surfaceContainerHigh: Int,
        val outlineVariant: Int
    )

    private fun dp(ctx: Context, v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        ctx.resources.displayMetrics
    ).toInt()

    private fun dpF(ctx: Context, v: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v,
        ctx.resources.displayMetrics
    )

    fun isNightMode(ctx: Context): Boolean {
        val uiMode = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    fun resolvePalette(ctx: Context, config: ClawdBehaviorConfig): Palette {
        val lg = config.appUiTheme == "liquid_glass"
        val night = isNightMode(ctx)
        if (!lg) {
            return Palette(
                isLiquidGlass = false,
                isNight = night,
                onSurface = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurface, Color.parseColor("#0F172A")),
                onSurfaceVariant = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.parseColor("#475569")),
                primary = MaterialColors.getColor(ctx, androidx.appcompat.R.attr.colorPrimary, Color.parseColor("#4F46E5")),
                secondaryContainer = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSecondaryContainer, Color.parseColor("#E0E7FF")),
                surfaceContainerLow = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceContainerLow, Color.WHITE),
                surfaceContainerHigh = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.parseColor("#EEF2FF")),
                outlineVariant = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOutlineVariant, Color.parseColor("#CBD5E1"))
            )
        }

        return if (night) {
            Palette(
                isLiquidGlass = true,
                isNight = true,
                onSurface = Color.parseColor("#F8FAFC"),
                onSurfaceVariant = Color.parseColor("#B8C0CC"),
                primary = Color.parseColor("#3B82F6"),
                secondaryContainer = Color.argb(46, 255, 255, 255),
                surfaceContainerLow = Color.argb(140, 36, 40, 48),
                surfaceContainerHigh = Color.argb(175, 48, 52, 62),
                outlineVariant = Color.argb(45, 255, 255, 255)
            )
        } else {
            Palette(
                isLiquidGlass = true,
                isNight = false,
                onSurface = Color.parseColor("#111827"),
                onSurfaceVariant = Color.parseColor("#4B5563"),
                primary = Color.parseColor("#2563EB"),
                secondaryContainer = Color.argb(180, 255, 255, 255),
                surfaceContainerLow = Color.argb(175, 255, 255, 255),
                surfaceContainerHigh = Color.argb(215, 255, 255, 255),
                outlineVariant = Color.argb(180, 255, 255, 255)
            )
        }
    }

    fun wrapContentWithBackdrop(activity: Activity, scrollView: ScrollView, palette: Palette): View {
        if (!palette.isLiquidGlass) {
            val bgColor = MaterialColors.getColor(activity, android.R.attr.colorBackground, Color.parseColor("#F8FAFC"))
            scrollView.setBackgroundColor(bgColor)
            return scrollView
        }

        scrollView.setBackgroundColor(Color.TRANSPARENT)
        val container = FrameLayout(activity)
        val backdrop = LiquidBackdropView(activity, palette.isNight)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            backdrop.setRenderEffect(
                RenderEffect.createBlurEffect(110f, 110f, Shader.TileMode.CLAMP)
            )
        }
        container.addView(
            backdrop,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        container.addView(
            scrollView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.window.statusBarColor = Color.TRANSPARENT
            activity.window.navigationBarColor = Color.TRANSPARENT
        }
        return container
    }

    /**
     * Включает прозрачную строку состояния и панель навигации (edge-to-edge),
     * добавляя системные отступы (insets) к контенту и плавающему меню.
     */
    fun enableEdgeToEdge(
        activity: Activity,
        rootContent: View,
        palette: Palette,
        floatingNavView: View? = null,
        baseFloatingMarginDp: Int = 18
    ) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.window.statusBarColor = Color.TRANSPARENT
            activity.window.navigationBarColor = Color.TRANSPARENT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activity.window.isStatusBarContrastEnforced = false
            activity.window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = !palette.isNight
        controller.isAppearanceLightNavigationBars = !palette.isNight

        val baseLeft = rootContent.paddingLeft
        val baseTop = rootContent.paddingTop
        val baseRight = rootContent.paddingRight
        val baseBottom = rootContent.paddingBottom
        val baseNavMargin = dp(activity, baseFloatingMarginDp)

        ViewCompat.setOnApplyWindowInsetsListener(activity.window.decorView) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            rootContent.setPadding(
                baseLeft + sysBars.left,
                baseTop + sysBars.top,
                baseRight + sysBars.right,
                baseBottom + sysBars.bottom
            )
            if (floatingNavView != null) {
                val lp = floatingNavView.layoutParams as? ViewGroup.MarginLayoutParams
                if (lp != null) {
                    lp.bottomMargin = baseNavMargin + sysBars.bottom
                    floatingNavView.layoutParams = lp
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(activity.window.decorView)
    }

    fun applyRootBackdrop(activity: Activity, rootView: View, palette: Palette) {
        if (!palette.isLiquidGlass) {
            val bgColor = MaterialColors.getColor(activity, android.R.attr.colorBackground, Color.parseColor("#F8FAFC"))
            rootView.setBackgroundColor(bgColor)
        } else {
            rootView.setBackgroundColor(Color.TRANSPARENT)
        }
    }

    fun styleCard(
        ctx: Context,
        card: MaterialCardView,
        palette: Palette,
        elevated: Boolean = false,
        radiusDp: Int = 24
    ) {
        card.radius = dp(ctx, radiusDp).toFloat()
        card.cardElevation = 0f
        if (palette.isLiquidGlass) {
            card.setCardBackgroundColor(Color.TRANSPARENT)
            card.strokeWidth = 0
            card.background = LiquidGlassPanelDrawable(
                ctx = ctx,
                cornerRadiusDp = radiusDp.toFloat(),
                isNight = palette.isNight,
                isPrimaryPill = false,
                isFloatingNav = elevated && radiusDp >= 28
            )
        } else {
            card.setCardBackgroundColor(if (elevated) palette.surfaceContainerHigh else palette.surfaceContainerLow)
            card.strokeWidth = dp(ctx, 1)
            card.strokeColor = palette.outlineVariant
        }
    }

    fun styleLiquidGlassSubViews(ctx: Context, root: View, palette: Palette) {
        if (!palette.isLiquidGlass) return
        when (root) {
            is MaterialCardView -> {
                val isSelected = root.strokeWidth >= dp(ctx, 2)
                val radDp = (root.radius / ctx.resources.displayMetrics.density).coerceIn(14f, 28f)
                root.setCardBackgroundColor(Color.TRANSPARENT)
                root.strokeWidth = 0
                root.cardElevation = 0f
                root.background = LiquidGlassPanelDrawable(
                    ctx = ctx,
                    cornerRadiusDp = radDp,
                    isNight = palette.isNight,
                    isPrimaryPill = false,
                    isAccentCard = isSelected,
                    isFloatingNav = false
                )
            }
            is MaterialButton -> {
                root.cornerRadius = dp(ctx, 22)
                val isPrimaryLike = root.strokeWidth == 0
                root.strokeWidth = 0
                root.backgroundTintList = null
                root.elevation = 0f
                root.stateListAnimator = null
                root.background = LiquidGlassPanelDrawable(
                    ctx = ctx,
                    cornerRadiusDp = 22f,
                    isNight = palette.isNight,
                    isPrimaryPill = isPrimaryLike,
                    isFloatingNav = false
                )
                if (isPrimaryLike) {
                    root.setTextColor(Color.parseColor("#0F172A"))
                } else {
                    root.setTextColor(palette.onSurface)
                }
            }
            is EditText -> {
                root.background = GradientDrawable().apply {
                    cornerRadius = dpF(ctx, 16f)
                    setColor(if (palette.isNight) Color.argb(145, 22, 26, 34) else Color.argb(175, 255, 255, 255))
                    setStroke(dp(ctx, 1), if (palette.isNight) Color.argb(45, 255, 255, 255) else Color.argb(210, 255, 255, 255))
                }
                root.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            }
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                styleLiquidGlassSubViews(ctx, root.getChildAt(i), palette)
            }
        }
    }

    /**
     * Спокойный, глубокий размытый фон с мягкими цветными пятнами в стиле HyperOS Control Center.
     */
    private class LiquidBackdropView(context: Context, private val isNight: Boolean) : View(context) {
        private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bgPaint = Paint()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)

            bgPaint.color = if (isNight) Color.parseColor("#13161E") else Color.parseColor("#DCE4F0")
            canvas.drawRect(0f, 0f, w, h, bgPaint)

            fun drawOrb(cx: Float, cy: Float, r: Float, centerColor: Int) {
                orbPaint.shader = RadialGradient(cx, cy, r, centerColor, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                canvas.drawCircle(cx, cy, r, orbPaint)
            }

            if (isNight) {
                drawOrb(w * 0.25f, h * 0.16f, w * 0.55f, Color.argb(115, 37, 99, 235))
                drawOrb(w * 0.80f, h * 0.30f, w * 0.50f, Color.argb(95, 180, 83, 9))
                drawOrb(w * 0.20f, h * 0.65f, w * 0.52f, Color.argb(90, 15, 118, 110))
                drawOrb(w * 0.82f, h * 0.84f, w * 0.55f, Color.argb(105, 59, 130, 246))
            } else {
                drawOrb(w * 0.22f, h * 0.15f, w * 0.56f, Color.argb(145, 96, 165, 250))
                drawOrb(w * 0.84f, h * 0.32f, w * 0.55f, Color.argb(130, 196, 181, 253))
                drawOrb(w * 0.20f, h * 0.68f, w * 0.52f, Color.argb(125, 110, 231, 183))
                drawOrb(w * 0.82f, h * 0.86f, w * 0.52f, Color.argb(135, 147, 197, 253))
            }
        }
    }

    /**
     * Drawable дымчатого стекла HyperOS:
     * - обычные карточки/кнопки: полупрозрачный графит с тонким верхним бликом на грани;
     * - активные/главные кнопки: матово-белая капсула;
     * - плавающее нижнее меню: плотное матовое стекло, чтобы текст под ним не мешал иконкам.
     */
    private class LiquidGlassPanelDrawable(
        ctx: Context,
        cornerRadiusDp: Float,
        private val isNight: Boolean,
        private val isPrimaryPill: Boolean,
        private val isFloatingNav: Boolean,
        private val isAccentCard: Boolean = false
    ) : Drawable() {

        private val radiusPx = dpF(ctx, cornerRadiusDp)
        private val strokePx = dpF(ctx, 1.0f)
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
        }
        private val rect = RectF()

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return
            val inset = strokePx / 2f
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)

            fillPaint.shader = when {
                isFloatingNav -> LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    if (isNight) intArrayOf(Color.argb(232, 34, 40, 52), Color.argb(226, 24, 29, 38))
                    else intArrayOf(Color.argb(238, 250, 252, 255), Color.argb(228, 238, 244, 252)),
                    null,
                    Shader.TileMode.CLAMP
                )
                isPrimaryPill -> LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    if (isNight) intArrayOf(Color.argb(242, 244, 247, 252), Color.argb(225, 226, 234, 246))
                    else intArrayOf(Color.argb(248, 255, 255, 255), Color.argb(230, 232, 242, 255)),
                    null,
                    Shader.TileMode.CLAMP
                )
                isAccentCard -> LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    if (isNight) intArrayOf(Color.argb(140, 59, 130, 246), Color.argb(95, 37, 99, 235))
                    else intArrayOf(Color.argb(215, 219, 234, 254), Color.argb(185, 191, 219, 254)),
                    null,
                    Shader.TileMode.CLAMP
                )
                else -> LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    if (isNight) intArrayOf(Color.argb(145, 48, 52, 62), Color.argb(115, 32, 35, 42))
                    else intArrayOf(Color.argb(185, 255, 255, 255), Color.argb(135, 244, 248, 255)),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)

            rimPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                if (isPrimaryPill) {
                    intArrayOf(Color.argb(255, 255, 255, 255), Color.argb(140, 255, 255, 255))
                } else if (isAccentCard) {
                    intArrayOf(Color.argb(235, 96, 165, 250), Color.argb(170, 59, 130, 246))
                } else if (isNight) {
                    intArrayOf(Color.argb(72, 255, 255, 255), Color.argb(22, 255, 255, 255), Color.argb(48, 255, 255, 255))
                } else {
                    intArrayOf(Color.argb(235, 255, 255, 255), Color.argb(115, 255, 255, 255), Color.argb(190, 255, 255, 255))
                },
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, radiusPx, radiusPx, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            rimPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            rimPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /**
     * Чёткие векторные иконки для плавающей нижней менюшки в стиле Telegram (Главная / Клодик / Настройки).
     */
    class NavIconView(context: Context, private val kind: Int) : View(context) {
        var iconColor: Int = Color.WHITE
            set(value) {
                field = value
                invalidate()
            }

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val s = minOf(w, h)
            if (s <= 0f) return

            strokePaint.color = iconColor
            strokePaint.strokeWidth = s * 0.09f
            fillPaint.color = iconColor

            val cx = w / 2f
            val cy = h / 2f
            val r = s * 0.36f

            when (kind) {
                0 -> {
                    // Домик (Главная)
                    val path = android.graphics.Path().apply {
                        moveTo(cx - r, cy - r * 0.1f)
                        lineTo(cx, cy - r)
                        lineTo(cx + r, cy - r * 0.1f)
                        moveTo(cx - r * 0.72f, cy + r * 0.05f)
                        lineTo(cx - r * 0.72f, cy + r * 0.9f)
                        lineTo(cx + r * 0.72f, cy + r * 0.9f)
                        lineTo(cx + r * 0.72f, cy + r * 0.05f)
                    }
                    canvas.drawPath(path, strokePaint)
                }
                1 -> {
                    // Пиксельный Клодик (Настройки Клодика)
                    val bw = r * 1.6f
                    val bh = r * 1.1f
                    val rect = RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
                    canvas.drawRoundRect(rect, r * 0.28f, r * 0.28f, strokePaint)
                    // Глазки
                    canvas.drawCircle(cx - bw * 0.2f, cy - bh * 0.05f, s * 0.055f, fillPaint)
                    canvas.drawCircle(cx + bw * 0.2f, cy - bh * 0.05f, s * 0.055f, fillPaint)
                    // Ножки
                    canvas.drawLine(cx - bw * 0.28f, cy + bh * 0.5f, cx - bw * 0.28f, cy + bh * 0.85f, strokePaint)
                    canvas.drawLine(cx + bw * 0.28f, cy + bh * 0.5f, cx + bw * 0.28f, cy + bh * 0.85f, strokePaint)
                }
                else -> {
                    // Шестерёнка (Настройки приложения)
                    canvas.drawCircle(cx, cy, r * 0.38f, strokePaint)
                    canvas.drawCircle(cx, cy, r * 0.72f, strokePaint)
                    for (i in 0 until 6) {
                        val angle = Math.toRadians((i * 60).toDouble())
                        val x1 = cx + (Math.cos(angle) * r * 0.72f).toFloat()
                        val y1 = cy + (Math.sin(angle) * r * 0.72f).toFloat()
                        val x2 = cx + (Math.cos(angle) * r * 1.02f).toFloat()
                        val y2 = cy + (Math.sin(angle) * r * 1.02f).toFloat()
                        canvas.drawLine(x1, y1, x2, y2, strokePaint)
                    }
                }
            }
        }
    }
}
