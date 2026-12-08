package com.pixelclawd.overlay

import android.app.ActivityManager
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.slider.Slider
import java.util.Locale

/**
 * [AI / DEV ARCHITECTURE NOTE — MainActivity.kt]
 * Главный экран приложения «Пиксельный Клодик».
 *
 * ОСНОВНЫЕ БЛОКИ ИНТЕРФЕЙСА:
 * 1. Интерактивное окно предпросмотра ([previewView]):
 *    - Поддерживает нажатие (приплющивание на `ACTION_DOWN`, короткий прыжок 3px, двойной высокий прыжок 20-30px,
 *      и переход в злость после 5 частых нажатий, если включён `config.angerEnabled`).
 *    - Кнопка «Погладить ♥» запускает анимацию глажения, после чего Клодик ещё 1.5 сек сохраняет довольное личико.
 * 2. Навигация в [BehaviorConfigActivity] и диалог прямого редактирования фраз ([showPhraseEditorDialog]).
 * 3. Палитра раскрасок + кастомный RGB-конструктор.
 * 4. Слайдеры размера пикселя, гравитации, задержки поглаживания (`petDelayMs`) и выбор шапочки ([HatRepository]).
 * 5. Кнопки запуска/остановки оверлея и кнопка полного сброса настроек к значениям по умолчанию ([showResetAllDialog]).
 */
class MainActivity : AppCompatActivity() {

    private var config = ClawdBehaviorConfig()

    private lateinit var previewView: ClawdSpriteView
    private lateinit var accessibilityStatus: TextView
    private lateinit var overlayStatusBadge: TextView
    private val themeCards = LinkedHashMap<String, MaterialCardView>()

    private val previewHandler = Handler(Looper.getMainLooper())
    private var lastPreviewMs = 0L
    private var previewWalkMode = false
    private var previewLowTapCount = 0
    private var previewLastTapMs = 0L
    private var activeTabIndex = 0
    private var onHatCollectionUpdated: ((String?) -> Unit)? = null

    private val hatEditorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val createdKey = result.data?.getStringExtra(HatEditorActivity.EXTRA_CREATED_HAT_KEY)
            onHatCollectionUpdated?.invoke(createdKey)
        }
    }

    private val phraseEditorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            syncToRunningServiceIfActive()
        }
    }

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

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun monetColor(attr: Int, fallbackHex: String): Int {
        return MaterialColors.getColor(this, attr, Color.parseColor(fallbackHex))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        activeTabIndex = savedInstanceState?.getInt("active_tab", 0) ?: 0

        config = ClawdConfigStore.load(this)
        PhraseRepository.ensureLoaded(this)

        val surfaceBg = monetColor(com.google.android.material.R.attr.colorSurface, "#121318")
        val surfaceContainer = monetColor(com.google.android.material.R.attr.colorSurfaceContainer, "#1E2028")
        val surfaceContainerHigh = monetColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, "#282A34")
        val onSurface = monetColor(com.google.android.material.R.attr.colorOnSurface, "#E3E2E9")
        val onSurfaceVariant = monetColor(com.google.android.material.R.attr.colorOnSurfaceVariant, "#C4C6D0")
        val primaryColor = monetColor(androidx.appcompat.R.attr.colorPrimary, "#ADC6FF")
        val onPrimaryColor = monetColor(com.google.android.material.R.attr.colorOnPrimary, "#102F60")
        val secondaryContainer = monetColor(com.google.android.material.R.attr.colorSecondaryContainer, "#3E4759")
        val onSecondaryContainer = monetColor(com.google.android.material.R.attr.colorOnSecondaryContainer, "#DAE2F9")
        val outlineVariant = monetColor(com.google.android.material.R.attr.colorOutlineVariant, "#44474F")
        val errorColor = monetColor(com.google.android.material.R.attr.colorError, "#FFB4AB")

        window.statusBarColor = surfaceBg
        window.navigationBarColor = surfaceBg

        val scroll = ScrollView(this).apply {
            setBackgroundColor(surfaceBg)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(104))
        }

        // Заголовок + бейдж статуса оверлея
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }

        val title = TextView(this).apply {
            text = "Пиксельный Клодик"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        overlayStatusBadge = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }

        headerRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(overlayStatusBadge)

        val subtitle = TextView(this).apply {
            text = "Настрой внешний вид, RGB-цвет и проверь анимации прямо в предпросмотре."
            textSize = 14f
            setTextColor(onSurfaceVariant)
            setPadding(0, 0, 0, dp(16))
        }

        // Карточка живого предпросмотра
        val previewCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val previewInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val previewTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val previewTitle = TextView(this).apply {
            text = "Предпросмотр (нажми на Клодика)"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurfaceVariant)
        }

        previewTopRow.addView(previewTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val previewCanvasFrame = FrameLayout(this).apply {
            val bg = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(surfaceContainerHigh)
            }
            background = bg
        }

        previewView = ClawdSpriteView(this).apply {
            setPreviewMode(true)
            applyConfig(
                config.theme,
                config.pixelSize,
                config.selectedHat,
                config.landingDurationMs,
                config.jumpHeightMinPx,
                config.jumpHeightMaxPx,
                config.lookDirectionIntervalSec,
                config.customColorHex
            )
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (!isJumpBusy()) {
                            setTouchSquash(true)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        setTouchSquash(false)
                        v.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        setTouchSquash(false)
                        true
                    }
                    else -> false
                }
            }
            setOnClickListener {
                val now = SystemClock.uptimeMillis()
                previewWalkMode = false
                setPetting(false)
                setFallingState(false)
                setWalking(false, true)

                if (isJumpBusy()) {
                    if (!isHighJumpActive()) {
                        previewLowTapCount = 0
                        boostToHighJump()
                        if (config.vibrationEnabled && config.vibTapMs > 0) {
                            ClawdVibrator.vibrate(this@MainActivity, config.vibTapMs)
                        }
                        if (config.phrasesEnabled) {
                            val type = if (isAngryState()) PhraseRepository.ActionType.ANGRY else PhraseRepository.ActionType.TAP
                            val phrase = PhraseRepository.pickRandom(this@MainActivity, type, getCurrentPhrase())
                            showPhrase(phrase, config.phraseShowDurationSec)
                        }
                    }
                    return@setOnClickListener
                }

                if (now - previewLastTapMs > 2500L) {
                    previewLowTapCount = 0
                }
                previewLastTapMs = now

                if (config.angerEnabled && previewLowTapCount >= 5) {
                    previewLowTapCount = 0
                    setAngry(true, config.phraseShowDurationSec.coerceAtLeast(3.2f))
                    if (config.vibrationEnabled && config.vibBounceMs > 0) {
                        ClawdVibrator.vibrate(this@MainActivity, config.vibBounceMs)
                    }
                    if (config.phrasesEnabled) {
                        val phrase = PhraseRepository.pickRandom(this@MainActivity, PhraseRepository.ActionType.ANGRY, getCurrentPhrase())
                        showPhrase(phrase, config.phraseShowDurationSec)
                    }
                } else {
                    if (config.angerEnabled) {
                        previewLowTapCount += 1
                    } else {
                        previewLowTapCount = 0
                    }
                    startLowTapJump(true)
                    if (config.vibrationEnabled && config.vibTapMs > 0) {
                        ClawdVibrator.vibrate(this@MainActivity, config.vibTapMs)
                    }
                    if (config.phrasesEnabled) {
                        val type = if (isAngryState()) PhraseRepository.ActionType.ANGRY else PhraseRepository.ActionType.TAP
                        val phrase = PhraseRepository.pickRandom(this@MainActivity, type, getCurrentPhrase())
                        showPhrase(phrase, config.phraseShowDurationSec)
                    }
                }
            }
        }

        previewCanvasFrame.addView(
            previewView,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(196))
        )

        val previewActionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }

        fun createMiniChipButton(label: String, onClick: () -> Unit): MaterialButton {
            return MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                textSize = 12f
                cornerRadius = dp(14)
                insetTop = 0
                insetBottom = 0
                minimumHeight = dp(36)
                setTextColor(onSecondaryContainer)
                backgroundTintList = ColorStateList.valueOf(secondaryContainer)
                strokeWidth = 0
                setOnClickListener { onClick() }
            }
        }

        val testJumpBtn = createMiniChipButton("Прыжок") {
            previewWalkMode = false
            previewView.setPetting(false)
            previewView.setFallingState(false)
            previewView.setWalking(false, true)
            previewView.startJumpAnimation()
            if (config.phrasesEnabled) {
                val phrase = PhraseRepository.pickRandom(this, PhraseRepository.ActionType.TAP, previewView.getCurrentPhrase())
                previewView.showPhrase(phrase, config.phraseShowDurationSec)
            }
        }

        val testPetBtn = createMiniChipButton("Погладить ♥") {
            previewWalkMode = false
            previewLowTapCount = 0
            previewView.clearJumpState()
            previewView.setFallingState(false)
            previewView.setWalking(false, true)
            previewView.setPetting(true, 1.3f)
            previewView.spawnHeartBurst(3)
            if (config.vibrationEnabled && config.vibPetMs > 0) {
                ClawdVibrator.vibrate(this, config.vibPetMs)
            }
            if (config.phrasesEnabled) {
                val phrase = PhraseRepository.pickRandom(this, PhraseRepository.ActionType.PET, previewView.getCurrentPhrase())
                previewView.showPhrase(phrase, config.phraseShowDurationSec)
            }
            previewView.postDelayed({ previewView.setPetting(false) }, 1200L)
        }

        val testWalkBtn = createMiniChipButton("Ходьба") {
            previewWalkMode = !previewWalkMode
            previewView.setPetting(false)
            previewView.setFallingState(false)
            previewView.clearJumpState()
            previewView.setWalking(previewWalkMode, true)
        }

        previewActionsRow.addView(testJumpBtn, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(6) })
        previewActionsRow.addView(testPetBtn, LinearLayout.LayoutParams(0, dp(36), 1.25f).apply { marginEnd = dp(6) })
        previewActionsRow.addView(testWalkBtn, LinearLayout.LayoutParams(0, dp(36), 1f))

        previewInner.addView(previewTopRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })
        previewInner.addView(previewCanvasFrame)
        previewInner.addView(previewActionsRow)
        previewCard.addView(previewInner)

        // Отдельная менюшка поведения, вибрации и фраз
        val behaviorMenuBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Поведение и вибрация ⚙"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            cornerRadius = dp(20)
            setTextColor(onSecondaryContainer)
            backgroundTintList = ColorStateList.valueOf(secondaryContainer)
            strokeWidth = 0
            setOnClickListener {
                startActivity(Intent(this@MainActivity, BehaviorConfigActivity::class.java))
            }
        }

        // Кнопка прямого редактирования фраз Клодика прямо в приложении
        val editPhrasesBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Редактировать фразы Клодика 💬"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            cornerRadius = dp(20)
            setTextColor(onSecondaryContainer)
            backgroundTintList = ColorStateList.valueOf(secondaryContainer)
            strokeWidth = 0
            setOnClickListener {
                phraseEditorLauncher.launch(Intent(this@MainActivity, PhraseEditorActivity::class.java))
            }
        }

        // Карточка выбора раскраски + кастомный RGB-конструктор
        val themeCardContainer = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val themeSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
        }

        val themeHeader = TextView(this).apply {
            text = "Раскраска Клодика"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, 0, 0, dp(12))
        }
        themeSection.addView(themeHeader)

        data class ThemeOption(val key: String, val label: String, val swatchHex: String)
        val themes = listOf(
            ThemeOption("terracotta", "Терракота", "#D97757"),
            ThemeOption("periwinkle", "Лаванда", "#7C89D6"),
            ThemeOption("mint", "Неон", "#34D399"),
            ThemeOption("gold", "Монета", "#F59E0B"),
            ThemeOption("sakura", "Сакура", "#F472B6"),
            ThemeOption("ice", "Лёд", "#38BDF8"),
            ThemeOption("grape", "Виноград", "#A78BFA"),
            ThemeOption("crimson", "Рубин", "#EF4444"),
            ThemeOption("onyx", "Уголь", "#475569")
        )

        val rgbPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(surfaceContainerHigh)
            }
            setPadding(dp(12), dp(12), dp(12), dp(10))
        }

        val initialCustomColor = ClawdBehaviorConfig(theme = "custom", customColorHex = config.customColorHex).resolveBodyColor()
        var customR = Color.red(initialCustomColor)
        var customG = Color.green(initialCustomColor)
        var customB = Color.blue(initialCustomColor)

        val rgbHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(6))
        }

        val customSwatch = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(customR, customG, customB))
                setStroke(dp(1), outlineVariant)
            }
        }

        val customTitle = TextView(this).apply {
            text = String.format(Locale.US, "Свой RGB-цвет (%s)", config.customColorHex.uppercase(Locale.US))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        rgbHeaderRow.addView(customSwatch, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
        rgbHeaderRow.addView(customTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        fun refreshThemeSelectionUI() {
            val palette = AppThemeHelper.resolvePalette(this, config)
            for ((key, card) in themeCards) {
                val isSelected = (key == config.theme)
                card.strokeWidth = if (isSelected) dp(2) else dp(1)
                card.strokeColor = if (isSelected) primaryColor else outlineVariant
                card.setCardBackgroundColor(if (isSelected) secondaryContainer else surfaceContainerHigh)
                if (palette.isLiquidGlass) {
                    AppThemeHelper.styleLiquidGlassSubViews(this, card, palette)
                }
            }
        }

        themes.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(8))
            }
            rowItems.forEachIndexed { idx, item ->
                val chipCard = MaterialCardView(this).apply {
                    radius = dp(14).toFloat()
                    cardElevation = 0f
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        config = config.copy(theme = item.key)
                        ClawdConfigStore.save(this@MainActivity, config)
                        refreshThemeSelectionUI()
                        previewView.applyConfig(
                            config.theme,
                            config.pixelSize,
                            config.selectedHat,
                            config.landingDurationMs,
                            config.jumpHeightMinPx,
                            config.jumpHeightMaxPx,
                            config.lookDirectionIntervalSec,
                            config.customColorHex
                        )
                        syncToRunningServiceIfActive()
                    }
                }

                val chipInner = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(10), dp(8), dp(10))
                }

                val dot = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor(item.swatchHex))
                    }
                }

                val labelView = TextView(this).apply {
                    text = item.label
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onSurface)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }

                chipInner.addView(dot, LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(7) })
                chipInner.addView(labelView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                chipCard.addView(chipInner)

                themeCards[item.key] = chipCard
                row.addView(chipCard, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < rowItems.size - 1) marginEnd = dp(8)
                })
            }
            themeSection.addView(row)
        }

        val customThemeCard = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val hex = String.format(Locale.US, "#%02X%02X%02X", customR, customG, customB)
                config = config.copy(theme = "custom", customColorHex = hex)
                ClawdConfigStore.save(this@MainActivity, config)
                refreshThemeSelectionUI()
                previewView.applyConfig(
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
                syncToRunningServiceIfActive()
            }
        }
        themeCards["custom"] = customThemeCard

        fun applyCustomRgbChange() {
            val hex = String.format(Locale.US, "#%02X%02X%02X", customR, customG, customB)
            customTitle.text = String.format(Locale.US, "Свой RGB-цвет (%s)", hex)
            customSwatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(customR, customG, customB))
                setStroke(dp(1), outlineVariant)
            }
            config = config.copy(theme = "custom", customColorHex = hex)
            ClawdConfigStore.save(this@MainActivity, config)
            refreshThemeSelectionUI()
            previewView.applyConfig(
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
            syncToRunningServiceIfActive()
        }

        fun createChannelRow(channelLabel: String, channelColor: Int, initialVal: Int, onChanged: (Int) -> Unit): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val lbl = TextView(this).apply {
                text = "$channelLabel: $initialVal"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(onSurface)
                minWidth = dp(58)
            }
            val slider = Slider(this).apply {
                valueFrom = 0f
                valueTo = 255f
                stepSize = 1f
                value = initialVal.toFloat().coerceIn(0f, 255f)
                thumbTintList = ColorStateList.valueOf(channelColor)
                trackActiveTintList = ColorStateList.valueOf(channelColor)
                trackInactiveTintList = ColorStateList.valueOf(surfaceContainer)
                addOnChangeListener { _, v, _ ->
                    val iv = v.toInt()
                    lbl.text = "$channelLabel: $iv"
                    onChanged(iv)
                }
            }
            row.addView(lbl)
            row.addView(slider, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            return row
        }

        rgbPanel.addView(rgbHeaderRow)
        rgbPanel.addView(createChannelRow("R", Color.parseColor("#EF4444"), customR) { r ->
            customR = r
            applyCustomRgbChange()
        })
        rgbPanel.addView(createChannelRow("G", Color.parseColor("#10B981"), customG) { g ->
            customG = g
            applyCustomRgbChange()
        })
        rgbPanel.addView(createChannelRow("B", Color.parseColor("#3B82F6"), customB) { b ->
            customB = b
            applyCustomRgbChange()
        })

        customThemeCard.addView(rgbPanel)
        themeSection.addView(customThemeCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })

        refreshThemeSelectionUI()
        themeCardContainer.addView(themeSection)

        // Карточка параметров (Размер, Гравитация, Время до поглаживания, Шапочка)
        val paramsCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val paramsSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val sizeLabel = TextView(this).apply {
            text = "Размер пикселя: ${config.pixelSize}px"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val sizeSlider = Slider(this).apply {
            valueFrom = 6f
            valueTo = 22f
            stepSize = 1f
            value = config.pixelSize.toFloat().coerceIn(6f, 22f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(pixelSize = v.toInt())
                ClawdConfigStore.save(this@MainActivity, config)
                sizeLabel.text = "Размер пикселя: ${config.pixelSize}px"
                previewView.applyConfig(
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
                syncToRunningServiceIfActive()
            }
        }

        val gravityLabel = TextView(this).apply {
            text = "Гравитация: ${config.gravity.toInt()}"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val gravitySlider = Slider(this).apply {
            valueFrom = 800f
            valueTo = 3000f
            stepSize = 100f
            value = config.gravity.coerceIn(800f, 3000f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(gravity = v)
                ClawdConfigStore.save(this@MainActivity, config)
                gravityLabel.text = "Гравитация: ${config.gravity.toInt()}"
                syncToRunningServiceIfActive()
            }
        }

        // Настройка времени удержания для начала поглаживания (0.1 - 1.0 сек, по умолчанию 0.5 сек)
        val petDelayLabel = TextView(this).apply {
            text = String.format(Locale.US, "Время до поглаживания: %.2f с", config.petDelayMs / 1000f)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val petDelaySlider = Slider(this).apply {
            valueFrom = 100f
            valueTo = 1000f
            stepSize = 50f
            value = config.petDelayMs.toFloat().coerceIn(100f, 1000f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                val ms = v.toInt().coerceIn(100, 1000)
                config = config.copy(petDelayMs = ms)
                ClawdConfigStore.save(this@MainActivity, config)
                petDelayLabel.text = String.format(Locale.US, "Время до поглаживания: %.2f с", ms / 1000f)
                syncToRunningServiceIfActive()
            }
        }

        val hatHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(8))
        }

        val hatText = TextView(this).apply {
            text = "Шапочка Клодика"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val hatHint = TextView(this).apply {
            textSize = 12f
            setTextColor(onSurfaceVariant)
            setPadding(0, 0, dp(8), 0)
        }

        val drawHatBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "＋ Нарисовать"
            textSize = 11f
            cornerRadius = dp(12)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            minHeight = 0
            minimumHeight = dp(32)
            setOnClickListener {
                hatEditorLauncher.launch(Intent(this@MainActivity, HatEditorActivity::class.java))
            }
        }

        hatHeaderRow.addView(hatText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        hatHeaderRow.addView(hatHint)
        hatHeaderRow.addView(drawHatBtn)

        val hatScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }

        val hatListRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hatCards = LinkedHashMap<String, MaterialCardView>()

        fun refreshHatSelectionUI() {
            val palette = AppThemeHelper.resolvePalette(this, config)
            for ((fileKey, card) in hatCards) {
                val isSelected = fileKey.equals(config.selectedHat, ignoreCase = true)
                card.strokeWidth = if (isSelected) dp(2) else dp(1)
                card.strokeColor = if (isSelected) primaryColor else outlineVariant
                card.setCardBackgroundColor(if (isSelected) secondaryContainer else surfaceContainerHigh)
                if (palette.isLiquidGlass) {
                    AppThemeHelper.styleLiquidGlassSubViews(this, card, palette)
                }
            }
        }

        fun selectHat(fileName: String) {
            config = config.copy(selectedHat = fileName)
            ClawdConfigStore.save(this@MainActivity, config)
            refreshHatSelectionUI()
            previewView.applyConfig(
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
            syncToRunningServiceIfActive()
        }

        lateinit var rebuildHatList: () -> Unit

        fun createHatChip(
            fileKey: String,
            label: String,
            iconBmp: android.graphics.Bitmap?,
            isCustom: Boolean = false
        ): MaterialCardView {
            val card = MaterialCardView(this).apply {
                radius = dp(14).toFloat()
                cardElevation = 0f
                isClickable = true
                isFocusable = true
                setOnClickListener { selectHat(fileKey) }
                if (isCustom) {
                    setOnLongClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Удалить шапочку?")
                            .setMessage("Убрать «$label» из коллекции?")
                            .setPositiveButton("Удалить") { _, _ ->
                                HatRepository.deleteCustomHat(this@MainActivity, fileKey)
                                if (config.selectedHat.equals(fileKey, ignoreCase = true)) {
                                    selectHat("")
                                }
                                rebuildHatList()
                                Toast.makeText(this@MainActivity, "Шапочка удалена", Toast.LENGTH_SHORT).show()
                            }
                            .setNegativeButton("Отмена", null)
                            .show()
                        true
                    }
                }
            }
            val inner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(8), dp(12), dp(8))
                minimumWidth = dp(76)
            }
            val iconBox = FrameLayout(this)
            if (iconBmp != null) {
                val iv = ImageView(this).apply {
                    setImageBitmap(iconBmp)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                iconBox.addView(iv, FrameLayout.LayoutParams(dp(34), dp(24), Gravity.CENTER))
            } else {
                val noneTv = TextView(this).apply {
                    text = "✕"
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(onSurfaceVariant)
                }
                iconBox.addView(noneTv, FrameLayout.LayoutParams(dp(34), dp(24), Gravity.CENTER))
            }
            val lbl = TextView(this).apply {
                text = label
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(onSurface)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            }
            inner.addView(iconBox)
            inner.addView(lbl)
            card.addView(inner)
            hatCards[fileKey] = card
            return card
        }

        rebuildHatList = {
            hatCards.clear()
            hatListRow.removeAllViews()
            val availableHats = HatRepository.listAvailableHats(this)
            hatHint.text = if (availableHats.isEmpty()) "нет файлов" else "${availableHats.size} шт."

            hatListRow.addView(
                createHatChip("", "Без шапки", null),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (availableHats.isNotEmpty()) marginEnd = dp(8)
                }
            )

            availableHats.forEachIndexed { index, item ->
                hatListRow.addView(
                    createHatChip(item.fileName, item.displayName, item.previewBitmap, item.isCustom),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        if (index < availableHats.size - 1) marginEnd = dp(8)
                    }
                )
            }
            refreshHatSelectionUI()
        }

        onHatCollectionUpdated = { createdKey ->
            rebuildHatList()
            if (!createdKey.isNullOrBlank()) {
                selectHat(createdKey)
            }
        }

        rebuildHatList()
        hatScroll.addView(hatListRow)

        paramsSection.addView(sizeLabel)
        paramsSection.addView(sizeSlider)
        paramsSection.addView(gravityLabel)
        paramsSection.addView(gravitySlider)
        paramsSection.addView(petDelayLabel)
        paramsSection.addView(petDelaySlider)
        paramsSection.addView(hatHeaderRow)
        paramsSection.addView(hatScroll)
        paramsCard.addView(paramsSection)

        // Карточка Спецвозможностей (зрение для меню)
        val accCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val accSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        accessibilityStatus = TextView(this).apply {
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(10))
        }

        val accBtn = MaterialButton(this).apply {
            text = "Настроить зрение для меню"
            textSize = 14f
            cornerRadius = dp(16)
            setTextColor(onSecondaryContainer)
            backgroundTintList = ColorStateList.valueOf(secondaryContainer)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                Toast.makeText(
                    this@MainActivity,
                    "Включи «Пиксельный Клодик» в списке сервисов",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        accSection.addView(accessibilityStatus)
        accSection.addView(accBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        accCard.addView(accSection)

        val startBtn = MaterialButton(this).apply {
            text = "Применить и запустить поверх окон"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            cornerRadius = dp(20)
            setTextColor(onPrimaryColor)
            backgroundTintList = ColorStateList.valueOf(primaryColor)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                    Toast.makeText(
                        this@MainActivity,
                        "Разреши показ поверх других окон и нажми снова",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    startOrUpdateOverlayService()
                    ClawdTileService.requestTileRefresh(this@MainActivity)
                    refreshOverlayStatus()
                    Toast.makeText(
                        this@MainActivity,
                        "Клодик запущен и обновлён!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        val stopBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Убрать Клодика с экрана"
            textSize = 14f
            cornerRadius = dp(20)
            setTextColor(onSurfaceVariant)
            strokeColor = ColorStateList.valueOf(outlineVariant)
            strokeWidth = dp(1)
            setOnClickListener {
                stopService(Intent(this@MainActivity, ClawdOverlayService::class.java))
                ClawdTileService.requestTileRefresh(this@MainActivity)
                overlayStatusBadge.postDelayed({ refreshOverlayStatus() }, 150L)
                Toast.makeText(this@MainActivity, "Оверлей остановлен", Toast.LENGTH_SHORT).show()
            }
        }

        // Кнопка полного сброса настроек внутри приложения
        val resetAllBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Сбросить все настройки по умолчанию ↺"
            textSize = 14f
            cornerRadius = dp(20)
            setTextColor(errorColor)
            strokeColor = ColorStateList.valueOf(outlineVariant)
            strokeWidth = dp(1)
            setOnClickListener {
                showResetAllDialog()
            }
        }

        // Карточка выбора темы интерфейса приложения (Monet / HyperOS 4 Liquid Glass)
        val appThemeCard = MaterialCardView(this).apply {
            radius = dp(22).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }
        val appThemeBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }
        val appThemeTitle = TextView(this).apply {
            text = "Тема приложения"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, 0, 0, dp(8))
        }
        val appThemeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        fun makeAppThemeBtn(key: String, title: String, subtitleTxt: String): MaterialCardView {
            val active = (config.appUiTheme == key)
            return MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = if (active) dp(2) else dp(1)
                strokeColor = if (active) primaryColor else outlineVariant
                setCardBackgroundColor(if (active) secondaryContainer else surfaceContainerHigh)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (config.appUiTheme != key) {
                        config = config.copy(appUiTheme = key)
                        ClawdConfigStore.save(this@MainActivity, config)
                        recreate()
                    }
                }
                val box = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                val t1 = TextView(this@MainActivity).apply {
                    text = title
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onSurface)
                }
                val t2 = TextView(this@MainActivity).apply {
                    text = subtitleTxt
                    textSize = 11f
                    setTextColor(onSurfaceVariant)
                }
                box.addView(t1)
                box.addView(t2)
                addView(box)
            }
        }
        appThemeRow.addView(
            makeAppThemeBtn("monet", "Monet", "Material You"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        appThemeRow.addView(
            makeAppThemeBtn("liquid_glass", "Liquid Glass", "Стиль HyperOS 4"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        appThemeBox.addView(appThemeTitle)
        appThemeBox.addView(appThemeRow)
        appThemeCard.addView(appThemeBox)

        val cardSpacing = dp(14)

        // Отдельная кнопка рисовалки шапочек на Главной
        val drawHatMainBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Рисовалка шапочек 16×16 🎨"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            cornerRadius = dp(20)
            setTextColor(onSecondaryContainer)
            backgroundTintList = ColorStateList.valueOf(secondaryContainer)
            strokeWidth = 0
            setOnClickListener {
                hatEditorLauncher.launch(Intent(this@MainActivity, HatEditorActivity::class.java))
            }
        }

        // Инфо-карточка для будущих настроек приложения
        val futureAppCard = MaterialCardView(this).apply {
            radius = dp(22).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }
        val futureAppBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val futureAppTitle = TextView(this).apply {
            text = "О приложении"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }
        val futureAppDesc = TextView(this).apply {
            text = "Пиксельный Клодик • версия 0.6\nЗдесь будут появляться дополнительные настройки интерфейса, эффектов и поведения приложения."
            textSize = 12.5f
            setTextColor(onSurfaceVariant)
            setPadding(0, dp(6), 0, 0)
        }
        futureAppBox.addView(futureAppTitle)
        futureAppBox.addView(futureAppDesc)
        futureAppCard.addView(futureAppBox)

        // 3 вкладки для плавающего нижнего меню
        val homeTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        homeTab.addView(previewCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })
        homeTab.addView(startBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            bottomMargin = dp(8)
        })
        homeTab.addView(stopBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)).apply {
            bottomMargin = dp(10)
        })
        homeTab.addView(drawHatMainBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply {
            bottomMargin = cardSpacing
        })
        homeTab.addView(themeCardContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        homeTab.addView(paramsCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val clawdSettingsTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clawdSettingsTab.addView(behaviorMenuBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            bottomMargin = dp(10)
        })
        clawdSettingsTab.addView(editPhrasesBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)).apply {
            bottomMargin = cardSpacing
        })
        clawdSettingsTab.addView(accCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val appSettingsTab = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appSettingsTab.addView(appThemeCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        appSettingsTab.addView(futureAppCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        appSettingsTab.addView(resetAllBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))

        root.addView(headerRow)
        root.addView(subtitle)
        root.addView(homeTab, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(clawdSettingsTab, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(appSettingsTab, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val palette = AppThemeHelper.resolvePalette(this, config)
        scroll.addView(root)
        if (palette.isLiquidGlass) {
            AppThemeHelper.styleLiquidGlassSubViews(this, root, palette)
        }
        val mainContainer = FrameLayout(this)
        val backdropRoot = AppThemeHelper.wrapContentWithBackdrop(this, scroll, palette)
        mainContainer.addView(
            backdropRoot,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        // Плавающая нижняя менюшка-капсула (как в Telegram)
        val floatingNavCard = MaterialCardView(this)
        AppThemeHelper.styleCard(this, floatingNavCard, palette, elevated = true, radiusDp = 28)
        if (!palette.isLiquidGlass) {
            floatingNavCard.cardElevation = dp(8).toFloat()
        }

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val tabContainers = listOf(homeTab, clawdSettingsTab, appSettingsTab)
        val navTitles = listOf("Главная", "Клодик", "Приложение")
        val navCards = ArrayList<MaterialCardView>(3)
        val navIcons = ArrayList<AppThemeHelper.NavIconView>(3)

        fun selectTab(index: Int) {
            activeTabIndex = index.coerceIn(0, 2)
            tabContainers.forEachIndexed { idx, container ->
                container.visibility = if (idx == activeTabIndex) View.VISIBLE else View.GONE
            }
            navCards.forEachIndexed { idx, card ->
                val active = (idx == activeTabIndex)
                if (palette.isLiquidGlass) {
                    card.setCardBackgroundColor(
                        if (active) Color.argb(46, 59, 130, 246) else Color.TRANSPARENT
                    )
                    card.strokeWidth = 0
                } else {
                    card.setCardBackgroundColor(if (active) secondaryContainer else Color.TRANSPARENT)
                    card.strokeWidth = 0
                }
                navIcons[idx].iconColor = if (active) palette.primary else palette.onSurfaceVariant
            }
            scroll.scrollTo(0, 0)
        }

        navTitles.forEachIndexed { idx, titleText ->
            val tabPill = MaterialCardView(this).apply {
                radius = dp(22).toFloat()
                cardElevation = 0f
                isClickable = true
                isFocusable = true
                contentDescription = titleText
                setOnClickListener { selectTab(idx) }
            }
            val iconView = AppThemeHelper.NavIconView(this, idx)
            val iconHolder = FrameLayout(this).apply {
                addView(iconView, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            }
            tabPill.addView(iconHolder, FrameLayout.LayoutParams(dp(72), dp(44)))
            navCards.add(tabPill)
            navIcons.add(iconView)
            navRow.addView(tabPill, LinearLayout.LayoutParams(dp(72), dp(44)).apply {
                if (idx < 2) marginEnd = dp(4)
            })
        }
        floatingNavCard.addView(navRow)

        mainContainer.addView(
            floatingNavCard,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(18)
            }
        )

        selectTab(activeTabIndex)
        setContentView(mainContainer)
        AppThemeHelper.enableEdgeToEdge(this, root, palette, floatingNavCard, baseFloatingMarginDp = 16)
        refreshAccessibilityStatus()
        refreshOverlayStatus()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("active_tab", activeTabIndex)
    }

    private fun showResetAllDialog() {
        AlertDialog.Builder(this)
            .setTitle("Сброс настроек")
            .setMessage("Вернуть цвет, размер, физику, тайминги, вибрацию и все пользовательские фразы к значениям по умолчанию?")
            .setPositiveButton("Сбросить") { _, _ ->
                config = ClawdConfigStore.resetToDefaults(this)
                for (type in PhraseRepository.ActionType.values()) {
                    PhraseRepository.resetToDefault(this, type)
                }
                syncToRunningServiceIfActive()
                Toast.makeText(this, "Все настройки сброшены!", Toast.LENGTH_SHORT).show()
                recreate()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showPhraseEditorDialog() {
        val types = PhraseRepository.ActionType.values()
        var selectedType = types[0]

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }

        val hintTv = TextView(this).apply {
            text = "Каждая фраза с новой строки:"
            textSize = 13f
            setPadding(0, dp(10), 0, dp(6))
        }

        val editText = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 6
            maxLines = 12
            gravity = Gravity.TOP or Gravity.START
            setText(PhraseRepository.getEditableText(this@MainActivity, selectedType))
        }

        val spinnerItems = types.map { "${it.title} (${it.fileName})" }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, spinnerItems)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectedType = types[position]
                    editText.setText(PhraseRepository.getEditableText(this@MainActivity, selectedType))
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }

        container.addView(spinner)
        container.addView(hintTv)
        container.addView(editText)

        AlertDialog.Builder(this)
            .setTitle("Фразы Клодика")
            .setView(container)
            .setPositiveButton("Сохранить") { _, _ ->
                PhraseRepository.saveCustomPhrases(this, selectedType, editText.text.toString())
                syncToRunningServiceIfActive()
                Toast.makeText(this, "Фразы для «${selectedType.title}» сохранены!", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Сбросить по умолч.") { _, _ ->
                PhraseRepository.resetToDefault(this, selectedType)
                syncToRunningServiceIfActive()
                Toast.makeText(this, "Фразы «${selectedType.title}» сброшены", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun startOrUpdateOverlayService() {
        ClawdConfigStore.save(this, config)
        val svc = Intent(this, ClawdOverlayService::class.java).apply {
            putExtra("theme", config.theme)
            putExtra("customColorHex", config.customColorHex)
            putExtra("pixelSize", config.pixelSize)
            putExtra("gravity", config.gravity)
            putExtra("selectedHat", config.selectedHat)
            putExtra("hatOffsetX", config.hatOffsetX)
            putExtra("hatOffsetY", config.hatOffsetY)
            putExtra("landingDurationMs", config.landingDurationMs)
            putExtra("jumpHeightMinPx", config.jumpHeightMinPx)
            putExtra("jumpHeightMaxPx", config.jumpHeightMaxPx)
            putExtra("lookDirectionIntervalSec", config.lookDirectionIntervalSec)
            putExtra("walkSwitchIntervalSec", config.walkSwitchIntervalSec)
            putExtra("walkSpeedPx", config.walkSpeedPx)
            putExtra("autoJumpIntervalSec", config.autoJumpIntervalSec)
            putExtra("petDelayMs", config.petDelayMs)
            putExtra("phrasesEnabled", config.phrasesEnabled)
            putExtra("idlePhraseIntervalSec", config.idlePhraseIntervalSec)
            putExtra("phraseShowDurationSec", config.phraseShowDurationSec)
            putExtra("vibrationEnabled", config.vibrationEnabled)
            putExtra("vibTapMs", config.vibTapMs)
            putExtra("vibBounceMs", config.vibBounceMs)
            putExtra("vibPetMs", config.vibPetMs)
            putExtra("newPhysicsEnabled", config.newPhysicsEnabled)
            putExtra("noclipSpeedThreshold", config.noclipSpeedThreshold)
            putExtra("angerEnabled", config.angerEnabled)
            putExtra("avoidKeyboardEnabled", config.avoidKeyboardEnabled)
            putExtra("bottomFloorMarginPx", config.bottomFloorMarginPx)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svc)
        } else {
            startService(svc)
        }
    }

    private fun syncToRunningServiceIfActive() {
        if (isOverlayServiceRunning()) {
            startOrUpdateOverlayService()
        }
    }

    @Suppress("DEPRECATION")
    private fun isOverlayServiceRunning(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return am.getRunningServices(Int.MAX_VALUE).any {
            it.service.className == ClawdOverlayService::class.java.name
        }
    }

    override fun onResume() {
        super.onResume()
        config = ClawdConfigStore.load(this)
        if (::previewView.isInitialized) {
            previewView.applyConfig(
                config.theme,
                config.pixelSize,
                config.selectedHat,
                config.landingDurationMs,
                config.jumpHeightMinPx,
                config.jumpHeightMaxPx,
                config.lookDirectionIntervalSec,
                config.customColorHex
            )
        }
        refreshAccessibilityStatus()
        refreshOverlayStatus()
        lastPreviewMs = 0L
        previewHandler.post(previewTick)
    }

    override fun onPause() {
        previewHandler.removeCallbacks(previewTick)
        super.onPause()
    }

    private fun refreshOverlayStatus() {
        val active = isOverlayServiceRunning()
        val bg = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(
                if (active) monetColor(com.google.android.material.R.attr.colorTertiaryContainer, "#1E3A2F")
                else monetColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, "#282A34")
            )
        }
        overlayStatusBadge.background = bg
        if (active) {
            overlayStatusBadge.text = "● Активен"
            overlayStatusBadge.setTextColor(monetColor(com.google.android.material.R.attr.colorOnTertiaryContainer, "#6EE7B7"))
        } else {
            overlayStatusBadge.text = "○ Выключен"
            overlayStatusBadge.setTextColor(monetColor(com.google.android.material.R.attr.colorOnSurfaceVariant, "#94A3B8"))
        }
    }

    private fun refreshAccessibilityStatus() {
        val enabled = isAccessibilityServiceEnabled()
        if (enabled) {
            accessibilityStatus.text = "Зрение для меню и сообщений: ВКЛЮЧЕНО"
            accessibilityStatus.setTextColor(monetColor(com.google.android.material.R.attr.colorTertiary, "#6EE7B7"))
        } else {
            accessibilityStatus.text = "Зрение для меню и сообщений: ВЫКЛЮЧЕНО"
            accessibilityStatus.setTextColor(monetColor(com.google.android.material.R.attr.colorError, "#FBBF24"))
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, ClawdAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) {
                return true
            }
        }
        return false
    }
}
