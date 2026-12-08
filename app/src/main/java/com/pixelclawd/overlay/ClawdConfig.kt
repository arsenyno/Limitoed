package com.pixelclawd.overlay

import android.content.Context
import android.graphics.Color

/**
 * [AI / DEV ARCHITECTURE NOTE — ClawdConfig.kt]
 * Единый источник правды (Single Source of Truth) для всех настроек поведения, физики и кастомизации Клодика.
 *
 * ВАЖНО ДЛЯ БУДУЩИХ РАЗРАБОТЧИКОВ И НЕЙРОСЕТЕЙ:
 * 1. При добавлении нового поля в [ClawdBehaviorConfig] ОБЯЗАТЕЛЬНО продублируйте его:
 *    - в [ClawdConfigStore.load] (чтение из SharedPreferences с безопасным coerceIn);
 *    - в [ClawdConfigStore.save] (запись в SharedPreferences);
 *    - в [MainActivity.startOrUpdateOverlayService] и [BehaviorConfigActivity.saveAndSync] (передача через Intent extras);
 *    - в [ClawdOverlayService.reloadFromPrefsAndExtras] (чтение из Intent extras).
 * 2. Для полного сброса настроек используйте [ClawdConfigStore.resetToDefaults], который очищает prefs
 *    и возвращает дефолтный инстанс [ClawdBehaviorConfig].
 */
data class ClawdBehaviorConfig(
    val appUiTheme: String = "monet", // "monet" | "liquid_glass"
    val theme: String = "periwinkle",
    val customColorHex: String = "#7C89D6",
    val pixelSize: Int = 12,
    val gravity: Float = 1500f,
    // Имя файла выбранной шапочки из sprites/items/ (пустая строка = без шапочки)
    val selectedHat: String = "",
    // Смещение шапочки относительно Клодика (в пикселях спрайта)
    val hatOffsetX: Int = 0,
    val hatOffsetY: Int = 0,
    // Длительность кадра приземления после отскока, в миллисекундах (по умолчанию 75 мс)
    val landingDurationMs: Int = 75,
    // Интервал между самостоятельными прыжками, в секундах (по умолчанию 6.0 сек)
    val autoJumpIntervalSec: Float = 6.0f,
    // Диапазон высоты прыжка в пикселях спрайта (по умолчанию от 7 до 15 пикс.)
    val jumpHeightMinPx: Int = 7,
    val jumpHeightMaxPx: Int = 15,
    // Как часто Клодик меняет направление взгляда в покое, в секундах (по умолчанию 3.0 сек)
    val lookDirectionIntervalSec: Float = 3.0f,
    // Как часто Клодик переключается между ходьбой и стоянием, в секундах (по умолчанию 2.6 сек)
    val walkSwitchIntervalSec: Float = 2.6f,
    // Скорость ходьбы, пикс/сек (по умолчанию 180)
    val walkSpeedPx: Float = 180f,
    // Время удержания для начала поглаживания, в мс (от 100 до 1000 мс, по умолчанию 500 мс = 0.5 сек)
    val petDelayMs: Int = 500,
    // Включены ли живые фразы-облачка
    val phrasesEnabled: Boolean = true,
    // Интервал фраз в покое (ничего не делает), в секундах
    val idlePhraseIntervalSec: Float = 9.0f,
    // Длительность показа облачка с фразой, в секундах
    val phraseShowDurationSec: Float = 2.6f,
    // Виброотклик (в мс, 0 = выключено)
    val vibrationEnabled: Boolean = true,
    val vibTapMs: Int = 22,
    val vibBounceMs: Int = 16,
    val vibPetMs: Int = 12,
    // Новая физика (без лимита скорости + пролёт сквозь объекты на высокой скорости)
    val newPhysicsEnabled: Boolean = false,
    val noclipSpeedThreshold: Float = 1600f,
    // Может ли Клодик злиться при частых нажатиях
    val angerEnabled: Boolean = true,
    // Запрет нахождения в зоне открытой клавиатуры (выталкивает Клодика выше клавиатуры)
    val avoidKeyboardEnabled: Boolean = true,
    // Отступ нижней границы пола от самого нижнего края экрана в пикселях (0 = сидит прямо на нижней грани)
    val bottomFloorMarginPx: Int = 0
) {
    fun resolveBodyColor(): Int {
        return when (theme) {
            "custom" -> {
                try {
                    val normalized = if (customColorHex.startsWith("#")) customColorHex else "#$customColorHex"
                    Color.parseColor(normalized)
                } catch (_: Throwable) {
                    Color.parseColor("#7C89D6")
                }
            }
            "periwinkle" -> Color.parseColor("#7C89D6")
            "mint" -> Color.parseColor("#34D399")
            "gold" -> Color.parseColor("#F59E0B")
            "sakura" -> Color.parseColor("#F472B6")
            "ice" -> Color.parseColor("#38BDF8")
            "grape" -> Color.parseColor("#A78BFA")
            "crimson" -> Color.parseColor("#EF4444")
            "onyx" -> Color.parseColor("#475569")
            "liquid_glass" -> Color.parseColor("#8FE8FF")
            else -> Color.parseColor("#D97757")
        }
    }
}

object ClawdConfigStore {
    private const val PREFS_NAME = "pixel_clawd_prefs"

    fun load(context: Context): ClawdBehaviorConfig {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val minH = sp.getInt("jumpHeightMinPx", 7).coerceIn(3, 30)
        val maxH = sp.getInt("jumpHeightMaxPx", 15).coerceIn(minH, 35)

        // Миграция со старого флага santaHat на selectedHat
        val savedHat = if (sp.contains("selectedHat")) {
            sp.getString("selectedHat", "") ?: ""
        } else if (sp.getBoolean("santaHat", false)) {
            "newyearhat.png"
        } else {
            ""
        }

        return ClawdBehaviorConfig(
            appUiTheme = sp.getString("appUiTheme", "monet") ?: "monet",
            theme = sp.getString("theme", "periwinkle") ?: "periwinkle",
            customColorHex = sp.getString("customColorHex", "#7C89D6") ?: "#7C89D6",
            pixelSize = sp.getInt("pixelSize", 12).coerceIn(6, 22),
            gravity = sp.getFloat("gravity", 1500f).coerceIn(600f, 3500f),
            selectedHat = savedHat,
            hatOffsetX = sp.getInt("hatOffsetX", 0).coerceIn(-16, 16),
            hatOffsetY = sp.getInt("hatOffsetY", 0).coerceIn(-16, 16),
            landingDurationMs = sp.getInt("landingDurationMs", 75).coerceIn(30, 350),
            autoJumpIntervalSec = sp.getFloat("autoJumpIntervalSec", 6.0f).coerceIn(1.5f, 30.0f),
            jumpHeightMinPx = minH,
            jumpHeightMaxPx = maxH,
            lookDirectionIntervalSec = sp.getFloat("lookDirectionIntervalSec", 3.0f).coerceIn(0.8f, 15.0f),
            walkSwitchIntervalSec = sp.getFloat("walkSwitchIntervalSec", 2.6f).coerceIn(0.8f, 15.0f),
            walkSpeedPx = sp.getFloat("walkSpeedPx", 180f).coerceIn(60f, 450f),
            petDelayMs = sp.getInt("petDelayMs", 500).coerceIn(100, 1000),
            phrasesEnabled = sp.getBoolean("phrasesEnabled", true),
            idlePhraseIntervalSec = sp.getFloat("idlePhraseIntervalSec", 9.0f).coerceIn(3.0f, 45.0f),
            phraseShowDurationSec = sp.getFloat("phraseShowDurationSec", 2.6f).coerceIn(1.0f, 6.0f),
            vibrationEnabled = sp.getBoolean("vibrationEnabled", true),
            vibTapMs = sp.getInt("vibTapMs", 22).coerceIn(0, 150),
            vibBounceMs = sp.getInt("vibBounceMs", 16).coerceIn(0, 150),
            vibPetMs = sp.getInt("vibPetMs", 12).coerceIn(0, 100),
            newPhysicsEnabled = sp.getBoolean("newPhysicsEnabled", false),
            noclipSpeedThreshold = sp.getFloat("noclipSpeedThreshold", 1600f).coerceIn(300f, 6000f),
            angerEnabled = sp.getBoolean("angerEnabled", true),
            avoidKeyboardEnabled = sp.getBoolean("avoidKeyboardEnabled", true),
            bottomFloorMarginPx = sp.getInt("bottomFloorMarginPx", 0).coerceIn(0, 300)
        )
    }

    fun save(context: Context, cfg: ClawdBehaviorConfig) {
        val minH = cfg.jumpHeightMinPx.coerceIn(3, 30)
        val maxH = cfg.jumpHeightMaxPx.coerceIn(minH, 35)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("appUiTheme", cfg.appUiTheme)
            .putString("theme", cfg.theme)
            .putString("customColorHex", cfg.customColorHex)
            .putInt("pixelSize", cfg.pixelSize)
            .putFloat("gravity", cfg.gravity)
            .putString("selectedHat", cfg.selectedHat)
            .putInt("hatOffsetX", cfg.hatOffsetX.coerceIn(-16, 16))
            .putInt("hatOffsetY", cfg.hatOffsetY.coerceIn(-16, 16))
            .putBoolean("santaHat", cfg.selectedHat.isNotEmpty())
            .putInt("landingDurationMs", cfg.landingDurationMs)
            .putFloat("autoJumpIntervalSec", cfg.autoJumpIntervalSec)
            .putInt("jumpHeightMinPx", minH)
            .putInt("jumpHeightMaxPx", maxH)
            .putFloat("lookDirectionIntervalSec", cfg.lookDirectionIntervalSec.coerceIn(0.8f, 15.0f))
            .putFloat("walkSwitchIntervalSec", cfg.walkSwitchIntervalSec.coerceIn(0.8f, 15.0f))
            .putFloat("walkSpeedPx", cfg.walkSpeedPx.coerceIn(60f, 450f))
            .putInt("petDelayMs", cfg.petDelayMs.coerceIn(100, 1000))
            .putBoolean("phrasesEnabled", cfg.phrasesEnabled)
            .putFloat("idlePhraseIntervalSec", cfg.idlePhraseIntervalSec)
            .putFloat("phraseShowDurationSec", cfg.phraseShowDurationSec)
            .putBoolean("vibrationEnabled", cfg.vibrationEnabled)
            .putInt("vibTapMs", cfg.vibTapMs.coerceIn(0, 150))
            .putInt("vibBounceMs", cfg.vibBounceMs.coerceIn(0, 150))
            .putInt("vibPetMs", cfg.vibPetMs.coerceIn(0, 100))
            .putBoolean("newPhysicsEnabled", cfg.newPhysicsEnabled)
            .putFloat("noclipSpeedThreshold", cfg.noclipSpeedThreshold.coerceIn(300f, 6000f))
            .putBoolean("angerEnabled", cfg.angerEnabled)
            .putBoolean("avoidKeyboardEnabled", cfg.avoidKeyboardEnabled)
            .putInt("bottomFloorMarginPx", cfg.bottomFloorMarginPx.coerceIn(0, 300))
            .apply()
    }

    /**
     * Полностью сбрасывает настройки поведения и внешнего вида к значениям по умолчанию.
     */
    fun resetToDefaults(context: Context): ClawdBehaviorConfig {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        val defaults = ClawdBehaviorConfig()
        save(context, defaults)
        return defaults
    }
}
