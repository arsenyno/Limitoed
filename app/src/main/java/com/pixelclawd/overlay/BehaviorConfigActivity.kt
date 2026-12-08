package com.pixelclawd.overlay

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.RangeSlider
import com.google.android.material.slider.Slider
import java.util.Locale

/**
 * [AI / DEV ARCHITECTURE NOTE — BehaviorConfigActivity.kt]
 * Экран детальной настройки поведения, физики, границ экрана, злости, клавиатуры, виброотклика и пулов фраз.
 *
 * ВАЖНО ДЛЯ БУДУЩИХ РАЗРАБОТЧИКОВ И НЕЙРОСЕТЕЙ:
 * - Все изменения сохраняются мгновенно через [saveAndSync], который записывает конфиг в [ClawdConfigStore]
 *   и отправляет Intent в работающий [ClawdOverlayService].
 * - Карточка границ и реакций содержит настройки:
 *   1. `angerEnabled` — включение/выключение злости при частых тапах;
 *   2. `avoidKeyboardEnabled` — запрет нахождения в зоне открытой клавиатуры;
 *   3. `bottomFloorMarginPx` — нижняя граница экрана (0 px = сидит прямо на самом нижнем крае дисплея).
 */
class BehaviorConfigActivity : AppCompatActivity() {

    private lateinit var config: ClawdBehaviorConfig
    private lateinit var poolsContainer: LinearLayout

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

        config = ClawdConfigStore.load(this)
        PhraseRepository.reload(this)

        val surfaceBg = monetColor(com.google.android.material.R.attr.colorSurface, "#121318")
        val surfaceContainer = monetColor(com.google.android.material.R.attr.colorSurfaceContainer, "#1E2028")
        val surfaceContainerHigh = monetColor(com.google.android.material.R.attr.colorSurfaceContainerHigh, "#282A34")
        val onSurface = monetColor(com.google.android.material.R.attr.colorOnSurface, "#E3E2E9")
        val onSurfaceVariant = monetColor(com.google.android.material.R.attr.colorOnSurfaceVariant, "#C4C6D0")
        val primaryColor = monetColor(androidx.appcompat.R.attr.colorPrimary, "#ADC6FF")
        val secondaryContainer = monetColor(com.google.android.material.R.attr.colorSecondaryContainer, "#3E4759")
        val onSecondaryContainer = monetColor(com.google.android.material.R.attr.colorOnSecondaryContainer, "#DAE2F9")
        val outlineVariant = monetColor(com.google.android.material.R.attr.colorOutlineVariant, "#44474F")

        window.statusBarColor = surfaceBg
        window.navigationBarColor = surfaceBg

        val scroll = ScrollView(this).apply {
            setBackgroundColor(surfaceBg)
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }

        // Верхняя панель с кнопкой Назад
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }

        val backBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "← Назад"
            textSize = 13f
            cornerRadius = dp(14)
            setTextColor(onSecondaryContainer)
            backgroundTintList = ColorStateList.valueOf(secondaryContainer)
            strokeWidth = 0
            setOnClickListener { finish() }
        }

        val title = TextView(this).apply {
            text = "Поведение, вибро и фразы"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(dp(12), 0, 0, 0)
        }

        topBar.addView(backBtn)
        topBar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val subtitle = TextView(this).apply {
            text = "Настройка физики, границ экрана, злости, таймингов анимаций и виброотклика."
            textSize = 14f
            setTextColor(onSurfaceVariant)
            setPadding(0, 0, 0, dp(16))
        }

        // Карточка: Границы экрана, клавиатура и злость
        val rulesCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val rulesInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val rulesHeader = TextView(this).apply {
            text = "Границы и реакции"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, 0, 0, dp(8))
        }

        // Переключатель злости
        val angerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        val angerTitle = TextView(this).apply {
            text = "Злость от частых нажатий"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }
        val angerSwitch = MaterialSwitch(this).apply {
            isChecked = config.angerEnabled
            setOnCheckedChangeListener { _, checked ->
                config = config.copy(angerEnabled = checked)
                saveAndSync()
            }
        }
        angerRow.addView(angerTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        angerRow.addView(angerSwitch)

        val angerDesc = TextView(this).apply {
            text = "Если часто тыкать Клодика без высокого прыжка, после 5-го нажатия он разозлится."
            textSize = 12f
            setTextColor(onSurfaceVariant)
            setPadding(0, dp(2), 0, dp(10))
        }

        // Переключатель запрета зоны клавиатуры
        val kbRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        val kbTitle = TextView(this).apply {
            text = "Не заходить в зону клавиатуры"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }
        val kbSwitch = MaterialSwitch(this).apply {
            isChecked = config.avoidKeyboardEnabled
            setOnCheckedChangeListener { _, checked ->
                config = config.copy(avoidKeyboardEnabled = checked)
                saveAndSync()
            }
        }
        kbRow.addView(kbTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        kbRow.addView(kbSwitch)

        val kbDesc = TextView(this).apply {
            text = "Когда открыта клавиатура, Клодик остаётся выше неё и не падает на клавиши во время набора текста."
            textSize = 12f
            setTextColor(onSurfaceVariant)
            setPadding(0, dp(2), 0, dp(10))
        }

        // Ползунок нижней границы экрана
        val floorMarginLabel = TextView(this).apply {
            text = "Отступ от нижней грани экрана: ${config.bottomFloorMarginPx} пикс."
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(4), 0, 0)
        }

        val floorMarginHint = TextView(this).apply {
            text = "0 пикс. — Клодик сидит прямо на самой нижней грани экрана."
            textSize = 12f
            setTextColor(onSurfaceVariant)
        }

        val floorMarginSlider = Slider(this).apply {
            valueFrom = 0f
            valueTo = 200f
            stepSize = 4f
            value = config.bottomFloorMarginPx.toFloat().coerceIn(0f, 200f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(bottomFloorMarginPx = v.toInt())
                floorMarginLabel.text = "Отступ от нижней грани экрана: ${config.bottomFloorMarginPx} пикс."
                saveAndSync()
            }
        }

        rulesInner.addView(rulesHeader)
        rulesInner.addView(angerRow)
        rulesInner.addView(angerDesc)
        rulesInner.addView(kbRow)
        rulesInner.addView(kbDesc)
        rulesInner.addView(floorMarginLabel)
        rulesInner.addView(floorMarginHint)
        rulesInner.addView(floorMarginSlider)
        rulesCard.addView(rulesInner)

        // Карточка: Новая физика (без лимита скорости + пролёт сквозь объекты)
        val physicsCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val physicsInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val physicsTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val physicsHeader = TextView(this).apply {
            text = "Новая физика"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val physicsSwitch = MaterialSwitch(this).apply {
            isChecked = config.newPhysicsEnabled
            setOnCheckedChangeListener { _, checked ->
                config = config.copy(newPhysicsEnabled = checked)
                saveAndSync()
            }
        }

        physicsTopRow.addView(physicsHeader, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        physicsTopRow.addView(physicsSwitch)

        val physicsDesc = TextView(this).apply {
            text = "Убирает ограничение скорости броска. На высокой скорости Клодик пролетает сквозь кнопки и окна интерфейса, а при замедлении снова приземляется на них."
            textSize = 12f
            setTextColor(onSurfaceVariant)
            setPadding(0, dp(4), 0, 0)
        }

        val noclipThresholdLabel = TextView(this).apply {
            text = "Порог пролёта сквозь объекты: ${config.noclipSpeedThreshold.toInt()} пикс/с"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val noclipThresholdHint = TextView(this).apply {
            text = "Пока скорость полёта выше этого порога, элементы интерфейса не останавливают Клодика (от границ экрана он всё равно отскакивает)."
            textSize = 12f
            setTextColor(onSurfaceVariant)
        }

        val noclipThresholdSlider = Slider(this).apply {
            valueFrom = 400f
            valueTo = 5000f
            stepSize = 100f
            value = config.noclipSpeedThreshold.coerceIn(400f, 5000f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(noclipSpeedThreshold = v)
                noclipThresholdLabel.text = "Порог пролёта сквозь объекты: ${config.noclipSpeedThreshold.toInt()} пикс/с"
                saveAndSync()
            }
        }

        physicsInner.addView(physicsTopRow)
        physicsInner.addView(physicsDesc)
        physicsInner.addView(noclipThresholdLabel)
        physicsInner.addView(noclipThresholdHint)
        physicsInner.addView(noclipThresholdSlider)
        physicsCard.addView(physicsInner)

        // Карточка 0: Контролируемая вибрация (Haptics)
        val vibCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val vibInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val vibTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val vibHeader = TextView(this).apply {
            text = "Виброотклик (Haptics)"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val vibSwitch = MaterialSwitch(this).apply {
            isChecked = config.vibrationEnabled
            setOnCheckedChangeListener { _, checked ->
                config = config.copy(vibrationEnabled = checked)
                saveAndSync()
            }
        }

        vibTopRow.addView(vibHeader, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        vibTopRow.addView(vibSwitch)

        val vibTapLabel = TextView(this).apply {
            text = "Вибрация при тапе / прыжке: ${config.vibTapMs} мс"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val vibTapSlider = Slider(this).apply {
            valueFrom = 0f
            valueTo = 120f
            stepSize = 2f
            value = config.vibTapMs.toFloat().coerceIn(0f, 120f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, fromUser ->
                config = config.copy(vibTapMs = v.toInt())
                vibTapLabel.text = "Вибрация при тапе / прыжке: ${config.vibTapMs} мс"
                if (fromUser && config.vibrationEnabled && config.vibTapMs > 0) {
                    ClawdVibrator.vibrate(this@BehaviorConfigActivity, config.vibTapMs)
                }
                saveAndSync()
            }
        }

        val vibBounceLabel = TextView(this).apply {
            text = "Вибрация при отскоке от края / интерфейса: ${config.vibBounceMs} мс"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(8), 0, 0)
        }

        val vibBounceSlider = Slider(this).apply {
            valueFrom = 0f
            valueTo = 120f
            stepSize = 2f
            value = config.vibBounceMs.toFloat().coerceIn(0f, 120f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, fromUser ->
                config = config.copy(vibBounceMs = v.toInt())
                vibBounceLabel.text = "Вибрация при отскоке от края / интерфейса: ${config.vibBounceMs} мс"
                if (fromUser && config.vibrationEnabled && config.vibBounceMs > 0) {
                    ClawdVibrator.vibrate(this@BehaviorConfigActivity, config.vibBounceMs)
                }
                saveAndSync()
            }
        }

        val vibPetLabel = TextView(this).apply {
            text = "Импульс при глажении: ${config.vibPetMs} мс"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(8), 0, 0)
        }

        val vibPetHint = TextView(this).apply {
            text = "Чем быстрее водишь пальцем при глажении, тем чаще импульсы и сердечки."
            textSize = 12f
            setTextColor(onSurfaceVariant)
        }

        val vibPetSlider = Slider(this).apply {
            valueFrom = 0f
            valueTo = 80f
            stepSize = 2f
            value = config.vibPetMs.toFloat().coerceIn(0f, 80f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, fromUser ->
                config = config.copy(vibPetMs = v.toInt())
                vibPetLabel.text = "Импульс при глажении: ${config.vibPetMs} мс"
                if (fromUser && config.vibrationEnabled && config.vibPetMs > 0) {
                    ClawdVibrator.vibrate(this@BehaviorConfigActivity, config.vibPetMs)
                }
                saveAndSync()
            }
        }

        vibInner.addView(vibTopRow)
        vibInner.addView(vibTapLabel)
        vibInner.addView(vibTapSlider)
        vibInner.addView(vibBounceLabel)
        vibInner.addView(vibBounceSlider)
        vibInner.addView(vibPetLabel)
        vibInner.addView(vibPetHint)
        vibInner.addView(vibPetSlider)
        vibCard.addView(vibInner)

        // Карточка 1: Тайминги анимаций
        val animCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val animInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val animHeader = TextView(this).apply {
            text = "Тайминги анимаций"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, 0, 0, dp(12))
        }

        val landingLabel = TextView(this).apply {
            text = "Кадр приземления (9.png): ${config.landingDurationMs} мс"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val landingHint = TextView(this).apply {
            text = "Чем меньше значение, тем быстрее проскакивает прижатие при отскоке."
            textSize = 12f
            setTextColor(onSurfaceVariant)
        }

        val landingSlider = Slider(this).apply {
            valueFrom = 30f
            valueTo = 350f
            stepSize = 5f
            value = config.landingDurationMs.toFloat().coerceIn(30f, 350f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(landingDurationMs = v.toInt())
                landingLabel.text = "Кадр приземления (9.png): ${config.landingDurationMs} мс"
                saveAndSync()
            }
        }

        val jumpHeightLabel = TextView(this).apply {
            text = "Диапазон высоты прыжка: ${config.jumpHeightMinPx}–${config.jumpHeightMaxPx} пикс."
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val jumpHeightHint = TextView(this).apply {
            text = "Каждый прыжок случайно выбирает высоту из этого диапазона."
            textSize = 12f
            setTextColor(onSurfaceVariant)
        }

        val jumpHeightRangeSlider = RangeSlider(this).apply {
            valueFrom = 3f
            valueTo = 28f
            stepSize = 1f
            values = listOf(
                config.jumpHeightMinPx.toFloat().coerceIn(3f, 28f),
                config.jumpHeightMaxPx.toFloat().coerceIn(3f, 28f)
            )
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { slider, _, _ ->
                val vals = slider.values
                if (vals.size >= 2) {
                    val minV = vals[0].toInt()
                    val maxV = vals[1].toInt()
                    config = config.copy(jumpHeightMinPx = minV, jumpHeightMaxPx = maxV)
                    jumpHeightLabel.text = "Диапазон высоты прыжка: ${minV}–${maxV} пикс."
                    saveAndSync()
                }
            }
        }

        val autoJumpLabel = TextView(this).apply {
            text = String.format(Locale.US, "Частота авто-прыжков: каждые %.1f сек", config.autoJumpIntervalSec)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val autoJumpSlider = Slider(this).apply {
            valueFrom = 1.5f
            valueTo = 30.0f
            stepSize = 0.5f
            value = config.autoJumpIntervalSec.coerceIn(1.5f, 30.0f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(autoJumpIntervalSec = v)
                autoJumpLabel.text = String.format(Locale.US, "Частота авто-прыжков: каждые %.1f сек", config.autoJumpIntervalSec)
                saveAndSync()
            }
        }

        val lookDirLabel = TextView(this).apply {
            text = String.format(Locale.US, "Смена взгляда в покое: каждые %.1f сек", config.lookDirectionIntervalSec)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val lookDirSlider = Slider(this).apply {
            valueFrom = 0.8f
            valueTo = 15.0f
            stepSize = 0.2f
            value = config.lookDirectionIntervalSec.coerceIn(0.8f, 15.0f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(lookDirectionIntervalSec = v)
                lookDirLabel.text = String.format(Locale.US, "Смена взгляда в покое: каждые %.1f сек", config.lookDirectionIntervalSec)
                saveAndSync()
            }
        }

        val walkSwitchLabel = TextView(this).apply {
            text = String.format(Locale.US, "Смена ходьбы и отдыха: каждые %.1f сек", config.walkSwitchIntervalSec)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val walkSwitchSlider = Slider(this).apply {
            valueFrom = 0.8f
            valueTo = 15.0f
            stepSize = 0.2f
            value = config.walkSwitchIntervalSec.coerceIn(0.8f, 15.0f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(walkSwitchIntervalSec = v)
                walkSwitchLabel.text = String.format(Locale.US, "Смена ходьбы и отдыха: каждые %.1f сек", config.walkSwitchIntervalSec)
                saveAndSync()
            }
        }

        val walkSpeedLabel = TextView(this).apply {
            text = "Скорость ходьбы: ${config.walkSpeedPx.toInt()} пикс/с"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val walkSpeedSlider = Slider(this).apply {
            valueFrom = 60f
            valueTo = 450f
            stepSize = 10f
            value = config.walkSpeedPx.coerceIn(60f, 450f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(walkSpeedPx = v)
                walkSpeedLabel.text = "Скорость ходьбы: ${config.walkSpeedPx.toInt()} пикс/с"
                saveAndSync()
            }
        }

        animInner.addView(animHeader)
        animInner.addView(landingLabel)
        animInner.addView(landingHint)
        animInner.addView(landingSlider)
        animInner.addView(jumpHeightLabel)
        animInner.addView(jumpHeightHint)
        animInner.addView(jumpHeightRangeSlider)
        animInner.addView(autoJumpLabel)
        animInner.addView(autoJumpSlider)
        animInner.addView(lookDirLabel)
        animInner.addView(lookDirSlider)
        animInner.addView(walkSwitchLabel)
        animInner.addView(walkSwitchSlider)
        animInner.addView(walkSpeedLabel)
        animInner.addView(walkSpeedSlider)
        animCard.addView(animInner)

        // Карточка 2: Живые фразы
        val phraseCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val phraseInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val phraseTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val phraseHeader = TextView(this).apply {
            text = "Живые фразы Клодика"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val phraseSwitch = MaterialSwitch(this).apply {
            isChecked = config.phrasesEnabled
            setOnCheckedChangeListener { _, checked ->
                config = config.copy(phrasesEnabled = checked)
                saveAndSync()
            }
        }

        phraseTopRow.addView(phraseHeader, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        phraseTopRow.addView(phraseSwitch)

        val idleIntervalLabel = TextView(this).apply {
            text = String.format(Locale.US, "Фраза в покое: каждые %.1f сек", config.idlePhraseIntervalSec)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(10), 0, 0)
        }

        val idleIntervalSlider = Slider(this).apply {
            valueFrom = 3.0f
            valueTo = 45.0f
            stepSize = 1.0f
            value = config.idlePhraseIntervalSec.coerceIn(3.0f, 45.0f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(idlePhraseIntervalSec = v)
                idleIntervalLabel.text = String.format(Locale.US, "Фраза в покое: каждые %.1f сек", config.idlePhraseIntervalSec)
                saveAndSync()
            }
        }

        val showDurationLabel = TextView(this).apply {
            text = String.format(Locale.US, "Длительность облачка: %.1f сек", config.phraseShowDurationSec)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
            setPadding(0, dp(8), 0, 0)
        }

        val showDurationSlider = Slider(this).apply {
            valueFrom = 1.0f
            valueTo = 6.0f
            stepSize = 0.2f
            value = config.phraseShowDurationSec.coerceIn(1.0f, 6.0f)
            thumbTintList = ColorStateList.valueOf(primaryColor)
            trackActiveTintList = ColorStateList.valueOf(primaryColor)
            trackInactiveTintList = ColorStateList.valueOf(surfaceContainerHigh)
            addOnChangeListener { _, v, _ ->
                config = config.copy(phraseShowDurationSec = v)
                showDurationLabel.text = String.format(Locale.US, "Длительность облачка: %.1f сек", config.phraseShowDurationSec)
                saveAndSync()
            }
        }

        phraseInner.addView(phraseTopRow)
        phraseInner.addView(idleIntervalLabel)
        phraseInner.addView(idleIntervalSlider)
        phraseInner.addView(showDurationLabel)
        phraseInner.addView(showDurationSlider)
        phraseCard.addView(phraseInner)

        // Карточка 3: Пулы фраз и внешняя папка phrases/
        val poolsCard = MaterialCardView(this).apply {
            radius = dp(24).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = outlineVariant
            setCardBackgroundColor(surfaceContainer)
        }

        val poolsOuter = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        val poolsHeader = TextView(this).apply {
            text = "Пулы фраз (жук-лимитоед/phrases/)"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(onSurface)
        }

        val poolsDesc = TextView(this).apply {
            text = "Положи файлы idle.txt, grab.txt, tap.txt, pet.txt и angry.txt в папку phrases/ рядом с проектом (по одной фразе на строку). Если файлов нет — используются встроенные."
            textSize = 12f
            setTextColor(onSurfaceVariant)
            setPadding(0, dp(4), 0, dp(12))
        }

        poolsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        poolsOuter.addView(poolsHeader)
        poolsOuter.addView(poolsDesc)
        poolsOuter.addView(poolsContainer)
        poolsCard.addView(poolsOuter)

        fun renderPools() {
            poolsContainer.removeAllViews()
            for (type in PhraseRepository.ActionType.values()) {
                val items = PhraseRepository.getPool(this, type)
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(surfaceContainerHigh)
                    }
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }

                val headRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                val nameTv = TextView(this).apply {
                    text = "${type.title} (${type.fileName}) — ${items.size} шт."
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(onSurface)
                }

                val testBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Тест"
                    textSize = 11f
                    cornerRadius = dp(10)
                    insetTop = 0
                    insetBottom = 0
                    minimumHeight = dp(30)
                    setTextColor(onSecondaryContainer)
                    backgroundTintList = ColorStateList.valueOf(secondaryContainer)
                    strokeWidth = 0
                    setOnClickListener {
                        val sample = PhraseRepository.pickRandom(this@BehaviorConfigActivity, type) ?: "..."
                        Toast.makeText(this@BehaviorConfigActivity, "Клодик: «$sample»", Toast.LENGTH_SHORT).show()
                    }
                }

                headRow.addView(nameTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                headRow.addView(testBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(30)))

                val previewLines = items.take(3).joinToString(separator = "\n") { "• $it" } +
                        if (items.size > 3) "• и ещё ${items.size - 3}" else ""

                val listTv = TextView(this).apply {
                    text = previewLines
                    textSize = 12f
                    setTextColor(onSurfaceVariant)
                    setPadding(0, dp(6), 0, 0)
                }

                box.addView(headRow)
                box.addView(listTv)
                poolsContainer.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        }
        renderPools()

        val cardSpacing = dp(14)
        root.addView(topBar)
        root.addView(subtitle)
        root.addView(rulesCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        root.addView(physicsCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        root.addView(vibCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        root.addView(animCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        root.addView(phraseCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = cardSpacing
        })
        root.addView(poolsCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val palette = AppThemeHelper.resolvePalette(this, config)
        scroll.addView(root)
        if (palette.isLiquidGlass) {
            AppThemeHelper.styleLiquidGlassSubViews(this, root, palette)
        }
        setContentView(AppThemeHelper.wrapContentWithBackdrop(this, scroll, palette))
        AppThemeHelper.enableEdgeToEdge(this, root, palette)
    }

    private fun saveAndSync() {
        ClawdConfigStore.save(this, config)
        if (isOverlayServiceRunning()) {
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
    }

    @Suppress("DEPRECATION")
    private fun isOverlayServiceRunning(): Boolean {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return am.getRunningServices(Int.MAX_VALUE).any {
            it.service.className == ClawdOverlayService::class.java.name
        }
    }
}
