package com.pixelclawd.overlay

import android.content.Context
import kotlin.random.Random

object PhraseRepository {

    enum class ActionType(val fileName: String, val title: String) {
        IDLE("idle.txt", "Ничего не делает"),
        GRAB("grab.txt", "Забрали / тащат"),
        TAP("tap.txt", "Нажали / прыгнул"),
        PET("pet.txt", "Погладили")
    }

    private val defaultPools: Map<ActionType, List<String>> = mapOf(
        ActionType.IDLE to listOf(
            "Хм, чем бы заняться...",
            "Пиксели сами себя не посчитают!",
            "Тут уютно~",
            "Смотрю за твоими кнопками 👀",
            "Морг-морг...",
            "Отличный денёк для прогулки по экрану!",
            "Я не жук, я маскот!",
            "О, интересное меню..."
        ),
        ActionType.GRAB to listOf(
            "Эй! Куда несёшь?!",
            "Ой-ой, высоко!",
            "Поставь на место!",
            "Я летаю! Ну почти...",
            "Аккуратнее с пикселями!",
            "Уииии! Не урони!",
            "Щекотно же!"
        ),
        ActionType.TAP to listOf(
            "Прыг!",
            "Хоп!",
            "Оп-ля!",
            "Чего тыкаешь? :3",
            "Ещё выше!",
            "Боинг-боинг!",
            "Поймал!"
        ),
        ActionType.PET to listOf(
            "Приятно~ ♥",
            "Ещё!",
            "Мур-мур... то есть, пикс-пикс!",
            "Так хорошо...",
            "Не останавливайся! ♥",
            "Уиии, гладят!",
            "Люблю тебя, человек!"
        )
    )

    private val loadedPools = HashMap<ActionType, List<String>>()
    private var isLoaded = false

    fun ensureLoaded(context: Context) {
        if (isLoaded) return
        reload(context)
    }

    fun reload(context: Context) {
        for (type in ActionType.values()) {
            val fromAssets = loadLinesFromAssets(context, type.fileName)
            loadedPools[type] = if (fromAssets.isNotEmpty()) {
                fromAssets
            } else {
                defaultPools[type].orEmpty()
            }
        }
        isLoaded = true
    }

    private fun loadLinesFromAssets(ctx: Context, fileName: String): List<String> {
        val candidatePaths = listOf(
            fileName,
            "phrases/$fileName"
        )
        for (path in candidatePaths) {
            try {
                ctx.assets.open(path).bufferedReader(Charsets.UTF_8).use { reader ->
                    val lines = reader.readLines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
                    if (lines.isNotEmpty()) {
                        return lines
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return emptyList()
    }

    fun getPool(context: Context, type: ActionType): List<String> {
        ensureLoaded(context)
        return loadedPools[type].orEmpty()
    }

    fun pickRandom(context: Context, type: ActionType, exclude: String? = null): String? {
        val pool = getPool(context, type)
        if (pool.isEmpty()) return null
        if (pool.size == 1) return pool[0]
        var candidate = pool[Random.nextInt(pool.size)]
        if (candidate == exclude) {
            candidate = pool[Random.nextInt(pool.size)]
        }
        return candidate
    }
}
