package com.pixelclawd.overlay

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import java.util.ArrayDeque

class HatEditorActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CREATED_HAT_KEY = "created_hat_key"
    }

    private enum class ToolMode {
        BRUSH, ERASER, FILL, EYEDROPPER
    }

    private lateinit var previewView: ClawdSpriteView
    private lateinit var pixelCanvas: PixelHatCanvasView
    private lateinit var toolButtons: Map<ToolMode, MaterialButton>
    private lateinit var activeColorSwatch: View
    private lateinit var undoButton: MaterialButton

    private val paletteHex = listOf(
        "#1E293B", "#FFFFFF", "#EF4444", "#F97316",
        "#FACC15", "#22C55E", "#14B8A6", "#38BDF8",
        "#6366F1", "#A855F7", "#EC4899", "#8B5E3C"
    )
    private var selectedColor: Int = Color.parseColor("#EF4444")
    private var currentTool: ToolMode = ToolMode.BRUSH
    private var hatOffsetX: Int = 0
    private var hatOffsetY: Int = 0

    private val previewHandler = Handler(Looper.getMainLooper())
    private var lastPreviewMs = 0L
    private val previewTick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = if (lastPreviewMs == 0L) 0.016f else ((now - lastPreviewMs) / 1000f).coerceIn(0.004f, 0.05f)
            lastPreviewMs = now
            if (::previewView.isInitialized) {
                previewView.stepAnimation(dt)
                previewView.invalidate()
            }
            previewHandler.postDelayed(this, 16L)
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)

        val config = ClawdConfigStore.load(this)
        val isLg = config.appUiTheme == "liquid_glass"
        val palette = if (isLg) {
            AppThemeHelper.Palette(
                isLiquidGlass = true,
                isNight = true,
                onSurface = Color.parseColor("#F8FAFC"),
                onSurfaceVariant = Color.parseColor("#CBD5E1"),
                primary = Color.parseColor("#38BDF8"),
                secondaryContainer = Color.argb(115, 56, 189, 248),
                surfaceContainerLow = Color.argb(100, 22, 36, 64),
                surfaceContainerHigh = Color.argb(130, 34, 54, 92),
                outlineVariant = Color.argb(105, 224, 242, 254)
            )
        } else {
            AppThemeHelper.Palette(
                isLiquidGlass = false,
                isNight = true,
                onSurface = Color.parseColor("#F1F5F9"),
                onSurfaceVariant = Color.parseColor("#94A3B8"),
                primary = Color.parseColor("#60A5FA"),
                secondaryContainer = Color.parseColor("#1E3A5F"),
                surfaceContainerLow = Color.parseColor("#151E32"),
                surfaceContainerHigh = Color.parseColor("#1D2942"),
                outlineVariant = Color.parseColor("#334155")
            )
        }

        val bgColor = Color.parseColor("#0B1120")
        val surfaceColor = palette.surfaceContainerLow
        val surfaceHigh = palette.surfaceContainerHigh
        val onSurface = palette.onSurface
        val onSurfaceVariant = palette.onSurfaceVariant
        val primaryColor = palette.primary
        val outlineVariant = palette.outlineVariant

        window.statusBarColor = bgColor
        window.navigationBarColor = bgColor

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (!isLg) setBackgroundColor(bgColor)
            setPadding(dp(16), dp(14), dp(16), dp(18))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val titleTv = TextView(this).apply {
            text = "Редактор шапочки 16×16"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }
        val backBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Назад"
            textSize = 12f
            cornerRadius = dp(14)
            setOnClickListener { finish() }
        }
        topBar.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        topBar.addView(backBtn)
        root.addView(topBar)

        // Живой предпросмотр на Клодике
        val previewCard = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceHigh)
        }
        val previewBox = FrameLayout(this).apply {
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        previewView = ClawdSpriteView(this).apply {
            setPreviewMode(true)
            applyConfig(
                config.theme,
                config.pixelSize.coerceIn(8, 14),
                "__live_preview__",
                config.landingDurationMs,
                config.jumpHeightMinPx,
                config.jumpHeightMaxPx,
                config.lookDirectionIntervalSec,
                config.customColorHex,
                config.hatOffsetX,
                config.hatOffsetY
            )
            setOnClickListener {
                startJumpAnimation()
            }
        }
        val previewHint = TextView(this).apply {
            text = "Примерка на Клодике (нажми на него, чтобы подпрыгнул)"
            textSize = 11f
            setTextColor(onSurfaceVariant)
            gravity = Gravity.CENTER
        }
        previewBox.addView(previewView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(156)))
        previewBox.addView(
            previewHint,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )
        previewCard.addView(previewBox)
        root.addView(previewCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        // Холст 16x16
        val canvasCard = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceColor)
        }
        val canvasWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        pixelCanvas = PixelHatCanvasView(this).apply {
            brushColor = selectedColor
            guideBitmap = previewView.getGuideFrontBitmap()
            onPixelsChanged = { bmp ->
                previewView.setPreviewHatBitmap(bmp, hatOffsetX, hatOffsetY)
                undoButton.isEnabled = canUndo()
            }
            onColorPicked = { picked ->
                selectedColor = picked
                brushColor = picked
                updateActiveColorSwatch()
                setTool(ToolMode.BRUSH)
            }
        }
        val canvasSize = (resources.displayMetrics.widthPixels - dp(64)).coerceIn(dp(220), dp(320))
        canvasWrap.addView(pixelCanvas, LinearLayout.LayoutParams(canvasSize, canvasSize))

        // Палитра цветов
        val paletteRowHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(6))
        }
        activeColorSwatch = View(this)
        updateActiveColorSwatch()
        val paletteLabel = TextView(this).apply {
            text = "Цвет кисти"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }
        val customColorBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "HEX"
            textSize = 11f
            cornerRadius = dp(12)
            setOnClickListener { showHexColorDialog() }
        }
        paletteRowHeader.addView(activeColorSwatch, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(8) })
        paletteRowHeader.addView(paletteLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        paletteRowHeader.addView(customColorBtn)
        canvasWrap.addView(paletteRowHeader, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val paletteScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val paletteRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(4))
        }
        paletteHex.forEachIndexed { idx, hex ->
            val c = Color.parseColor(hex)
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(1), outlineVariant)
                }
                setOnClickListener {
                    selectedColor = c
                    pixelCanvas.brushColor = c
                    updateActiveColorSwatch()
                    if (currentTool == ToolMode.ERASER || currentTool == ToolMode.EYEDROPPER) {
                        setTool(ToolMode.BRUSH)
                    }
                }
            }
            paletteRow.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply {
                if (idx < paletteHex.size - 1) marginEnd = dp(8)
            })
        }
        paletteScroll.addView(paletteRow)
        canvasWrap.addView(paletteScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Инструменты
        val toolsRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(4))
        }
        val brushBtn = makeToolButton("Кисть") { setTool(ToolMode.BRUSH) }
        val eraserBtn = makeToolButton("Ластик") { setTool(ToolMode.ERASER) }
        val fillBtn = makeToolButton("Заливка") { setTool(ToolMode.FILL) }
        val pickerBtn = makeToolButton("Пипетка") { setTool(ToolMode.EYEDROPPER) }
        toolButtons = mapOf(
            ToolMode.BRUSH to brushBtn,
            ToolMode.ERASER to eraserBtn,
            ToolMode.FILL to fillBtn,
            ToolMode.EYEDROPPER to pickerBtn
        )
        listOf(brushBtn, eraserBtn, fillBtn, pickerBtn).forEachIndexed { idx, btn ->
            toolsRow1.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx < 3) marginEnd = dp(6)
            })
        }
        canvasWrap.addView(toolsRow1, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val toolsRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        undoButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Отменить"
            textSize = 12f
            cornerRadius = dp(12)
            isEnabled = false
            setOnClickListener { pixelCanvas.undo() }
        }
        val clearBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Очистить"
            textSize = 12f
            cornerRadius = dp(12)
            setOnClickListener { pixelCanvas.clear() }
        }
        toolsRow2.addView(undoButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        toolsRow2.addView(clearBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        canvasWrap.addView(toolsRow2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        canvasCard.addView(canvasWrap)
        root.addView(canvasCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        // Пультик настройки позиции новой шапочки относительно Клодика
        val hatDpadCard = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceColor)
        }
        val hatDpadContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val hatDpadInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val hatDpadTitle = TextView(this).apply {
            text = "Позиция на Клодике"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }
        val hatDpadCoords = TextView(this).apply {
            text = "Смещение: X 0  Y 0"
            textSize = 12f
            setTextColor(onSurfaceVariant)
        }
        hatDpadInfo.addView(hatDpadTitle)
        hatDpadInfo.addView(hatDpadCoords)

        fun updateHatOffset(dx: Int, dy: Int, reset: Boolean = false) {
            hatOffsetX = if (reset) 0 else (hatOffsetX + dx).coerceIn(-16, 16)
            hatOffsetY = if (reset) 0 else (hatOffsetY + dy).coerceIn(-16, 16)
            hatDpadCoords.text = "Смещение: X $hatOffsetX  Y $hatOffsetY"
            pixelCanvas.setGuideOffset(hatOffsetX, hatOffsetY)
            previewView.setPreviewHatBitmap(pixelCanvas.exportBitmap(), hatOffsetX, hatOffsetY)
        }

        fun makeDpadBtn(symbol: String, onClick: () -> Unit): MaterialButton {
            return MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = symbol
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                cornerRadius = dp(10)
                setPadding(0, 0, 0, 0)
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = dp(34)
                minHeight = 0
                minimumHeight = dp(32)
                setTextColor(onSurface)
                setOnClickListener { onClick() }
            }
        }

        val dpadGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val dpadRowTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val dpadRowMid = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(3))
        }
        val dpadRowBot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        dpadRowTop.addView(makeDpadBtn("↑") { updateHatOffset(0, -1) }, LinearLayout.LayoutParams(dp(36), dp(32)))
        dpadRowMid.addView(makeDpadBtn("←") { updateHatOffset(-1, 0) }, LinearLayout.LayoutParams(dp(36), dp(32)).apply { marginEnd = dp(3) })
        dpadRowMid.addView(makeDpadBtn("•") { updateHatOffset(0, 0, reset = true) }, LinearLayout.LayoutParams(dp(36), dp(32)).apply { marginEnd = dp(3) })
        dpadRowMid.addView(makeDpadBtn("→") { updateHatOffset(1, 0) }, LinearLayout.LayoutParams(dp(36), dp(32)))
        dpadRowBot.addView(makeDpadBtn("↓") { updateHatOffset(0, 1) }, LinearLayout.LayoutParams(dp(36), dp(32)))
        dpadGrid.addView(dpadRowTop)
        dpadGrid.addView(dpadRowMid)
        dpadGrid.addView(dpadRowBot)

        hatDpadContainer.addView(hatDpadInfo, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        hatDpadContainer.addView(dpadGrid)
        hatDpadCard.addView(hatDpadContainer)
        root.addView(hatDpadCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        // Название и сохранение в коллекцию
        val saveCard = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceColor)
        }
        val saveBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
        }
        val nameInput = EditText(this).apply {
            hint = "Название шапочки (например: Корона)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextColor(onSurface)
            setHintTextColor(onSurfaceVariant)
            maxLines = 1
        }
        val saveBtn = MaterialButton(this).apply {
            text = "Добавить в коллекцию и надеть"
            cornerRadius = dp(16)
            setBackgroundColor(primaryColor)
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (pixelCanvas.isEmpty()) {
                    Toast.makeText(this@HatEditorActivity, "Нарисуйте хотя бы пару пикселей", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val bmp = pixelCanvas.exportBitmap()
                val hatKey = HatRepository.saveCustomHat(
                    this@HatEditorActivity,
                    nameInput.text.toString(),
                    bmp,
                    hatOffsetX,
                    hatOffsetY
                )
                val res = Intent().putExtra(EXTRA_CREATED_HAT_KEY, hatKey)
                setResult(RESULT_OK, res)
                finish()
            }
        }
        saveBox.addView(nameInput, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })
        saveBox.addView(saveBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        saveCard.addView(saveBox)
        root.addView(saveCard)

        setTool(ToolMode.BRUSH)
        previewView.setPreviewHatBitmap(pixelCanvas.exportBitmap(), hatOffsetX, hatOffsetY)
        AppThemeHelper.styleLiquidGlassSubViews(this, root, palette)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            if (!isLg) setBackgroundColor(bgColor)
            addView(root)
        }
        if (isLg) {
            setContentView(AppThemeHelper.wrapContentWithBackdrop(this, scroll, palette))
        } else {
            setContentView(scroll)
        }
        AppThemeHelper.enableEdgeToEdge(this, root, palette)
    }

    override fun onResume() {
        super.onResume()
        lastPreviewMs = 0L
        previewHandler.post(previewTick)
    }

    override fun onPause() {
        super.onPause()
        previewHandler.removeCallbacks(previewTick)
    }

    private fun makeToolButton(label: String, onClick: () -> Unit): MaterialButton {
        return MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            textSize = 11f
            cornerRadius = dp(12)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { onClick() }
        }
    }

    private fun setTool(mode: ToolMode) {
        currentTool = mode
        pixelCanvas.toolMode = when (mode) {
            ToolMode.BRUSH -> PixelHatCanvasView.Mode.BRUSH
            ToolMode.ERASER -> PixelHatCanvasView.Mode.ERASER
            ToolMode.FILL -> PixelHatCanvasView.Mode.FILL
            ToolMode.EYEDROPPER -> PixelHatCanvasView.Mode.EYEDROPPER
        }
        val primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, Color.parseColor("#4F46E5"))
        val secondaryContainer = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSecondaryContainer, Color.parseColor("#E0E7FF"))
        val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.parseColor("#0F172A"))
        for ((m, btn) in toolButtons) {
            val active = (m == mode)
            btn.setBackgroundColor(if (active) secondaryContainer else Color.TRANSPARENT)
            btn.setTextColor(if (active) primary else onSurface)
        }
    }

    private fun updateActiveColorSwatch() {
        val outline = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant, Color.parseColor("#CBD5E1"))
        activeColorSwatch.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(selectedColor)
            setStroke(dp(1), outline)
        }
    }

    private fun showHexColorDialog() {
        val input = EditText(this).apply {
            hint = "#FF55AA"
            setText(String.format("#%06X", 0xFFFFFF and selectedColor))
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle("Свой цвет (HEX)")
            .setView(input)
            .setPositiveButton("Применить") { _, _ ->
                val raw = input.text.toString().trim()
                val normalized = if (raw.startsWith("#")) raw else "#$raw"
                try {
                    val parsed = Color.parseColor(normalized)
                    selectedColor = parsed
                    pixelCanvas.brushColor = parsed
                    updateActiveColorSwatch()
                    setTool(ToolMode.BRUSH)
                } catch (_: Throwable) {
                    Toast.makeText(this, "Некорректный HEX-код", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}

class PixelHatCanvasView(context: Context) : View(context) {

    enum class Mode {
        BRUSH, ERASER, FILL, EYEDROPPER
    }

    private val gridSize = 16
    private val pixels = IntArray(gridSize * gridSize) { Color.TRANSPARENT }
    private val undoStack = ArrayDeque<IntArray>()

    var toolMode: Mode = Mode.BRUSH
    var brushColor: Int = Color.parseColor("#EF4444")
    var guideBitmap: Bitmap? = null
    private var guideOffsetX: Int = 0
    private var guideOffsetY: Int = 0
    var onPixelsChanged: ((Bitmap) -> Unit)? = null
    var onColorPicked: ((Int) -> Unit)? = null

    private val checkerLight = Paint().apply { color = Color.parseColor("#182235") }
    private val checkerDark = Paint().apply { color = Color.parseColor("#212D44") }
    private val guidePaint = Paint().apply {
        alpha = 95
        isFilterBitmap = false
        isAntiAlias = false
    }
    private val guideDstRect = RectF()
    private val pixelPaint = Paint().apply { isAntiAlias = false }
    private val gridPaint = Paint().apply {
        color = Color.argb(60, 148, 163, 184)
        strokeWidth = 1.5f
    }
    private val borderPaint = Paint().apply {
        color = Color.parseColor("#475569")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    fun setGuideOffset(ox: Int, oy: Int) {
        guideOffsetX = ox
        guideOffsetY = oy
        invalidate()
    }
    private val cellRect = RectF()
    private var strokeSnapshotTaken = false

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun isEmpty(): Boolean = pixels.all { Color.alpha(it) == 0 }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        System.arraycopy(prev, 0, pixels, 0, pixels.size)
        invalidate()
        onPixelsChanged?.invoke(exportBitmap())
    }

    fun clear() {
        if (isEmpty()) return
        pushUndo()
        pixels.fill(Color.TRANSPARENT)
        invalidate()
        onPixelsChanged?.invoke(exportBitmap())
    }

    fun exportBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(gridSize, gridSize, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, gridSize, 0, 0, gridSize, gridSize)
        return bmp
    }

    private fun pushUndo() {
        if (undoStack.size >= 30) {
            undoStack.removeFirst()
        }
        undoStack.addLast(pixels.copyOf())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val cell = size / gridSize

        for (y in 0 until gridSize) {
            for (x in 0 until gridSize) {
                val left = x * cell
                val top = y * cell
                cellRect.set(left, top, left + cell, top + cell)
                val bg = if ((x + y) % 2 == 0) checkerLight else checkerDark
                canvas.drawRect(cellRect, bg)
            }
        }

        // Полупрозрачный Клодик под сеткой, чтобы понимать, где его голова и глаза
        val gBmp = guideBitmap
        if (gBmp != null && !gBmp.isRecycled && gBmp.width > 0 && gBmp.height > 0) {
            val gw = gBmp.width * cell
            val gh = gBmp.height * cell
            val gLeft = (gridSize / 2f - gBmp.width / 2f - guideOffsetX) * cell
            val gTop = (gridSize - 1f - guideOffsetY) * cell
            guideDstRect.set(gLeft, gTop, gLeft + gw, gTop + gh)
            canvas.save()
            canvas.clipRect(0f, 0f, size, size)
            canvas.drawBitmap(gBmp, null, guideDstRect, guidePaint)
            canvas.restore()
        }

        for (y in 0 until gridSize) {
            for (x in 0 until gridSize) {
                val c = pixels[y * gridSize + x]
                if (Color.alpha(c) > 0) {
                    val left = x * cell
                    val top = y * cell
                    cellRect.set(left, top, left + cell, top + cell)
                    pixelPaint.color = c
                    canvas.drawRect(cellRect, pixelPaint)
                }
            }
        }

        for (i in 1 until gridSize) {
            val pos = i * cell
            canvas.drawLine(pos, 0f, pos, size, gridPaint)
            canvas.drawLine(0f, pos, size, pos, gridPaint)
        }
        canvas.drawRect(0f, 0f, size, size, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return false
        val gx = ((event.x / size) * gridSize).toInt().coerceIn(0, gridSize - 1)
        val gy = ((event.y / size) * gridSize).toInt().coerceIn(0, gridSize - 1)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                strokeSnapshotTaken = false
                handleCellInteraction(gx, gy, isDown = true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (toolMode == Mode.BRUSH || toolMode == Mode.ERASER) {
                    handleCellInteraction(gx, gy, isDown = false)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                strokeSnapshotTaken = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleCellInteraction(x: Int, y: Int, isDown: Boolean) {
        val idx = y * gridSize + x
        when (toolMode) {
            Mode.BRUSH -> {
                if (pixels[idx] == brushColor) return
                if (!strokeSnapshotTaken) {
                    pushUndo()
                    strokeSnapshotTaken = true
                }
                pixels[idx] = brushColor
                invalidate()
                onPixelsChanged?.invoke(exportBitmap())
            }
            Mode.ERASER -> {
                if (pixels[idx] == Color.TRANSPARENT) return
                if (!strokeSnapshotTaken) {
                    pushUndo()
                    strokeSnapshotTaken = true
                }
                pixels[idx] = Color.TRANSPARENT
                invalidate()
                onPixelsChanged?.invoke(exportBitmap())
            }
            Mode.EYEDROPPER -> {
                if (isDown) {
                    val c = pixels[idx]
                    if (Color.alpha(c) > 0) {
                        onColorPicked?.invoke(c)
                    }
                }
            }
            Mode.FILL -> {
                if (!isDown) return
                val target = pixels[idx]
                if (target == brushColor) return
                pushUndo()
                floodFill(x, y, target, brushColor)
                invalidate()
                onPixelsChanged?.invoke(exportBitmap())
            }
        }
    }

    private fun floodFill(startX: Int, startY: Int, targetColor: Int, replacement: Int) {
        val queue = ArrayDeque<Int>()
        queue.add(startY * gridSize + startX)
        while (queue.isNotEmpty()) {
            val pos = queue.removeFirst()
            if (pixels[pos] != targetColor) continue
            pixels[pos] = replacement
            val px = pos % gridSize
            val py = pos / gridSize
            if (px > 0) queue.add(py * gridSize + (px - 1))
            if (px < gridSize - 1) queue.add(py * gridSize + (px + 1))
            if (py > 0) queue.add((py - 1) * gridSize + px)
            if (py < gridSize - 1) queue.add((py + 1) * gridSize + px)
        }
    }
}
