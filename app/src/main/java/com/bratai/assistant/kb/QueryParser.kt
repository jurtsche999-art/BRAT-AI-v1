package com.bratai.assistant.kb

import java.util.Locale

// Разбор фразы в (kind, entity) — чистый Kotlin, без модели.
// Таблица правил идёт сверху вниз: узкие триггеры раньше общих.
object QueryParser {

    // Мусор в начале/внутри фразы — вырезаем до правил.
    private val NOISE = setOf(
        "брат", "подскажи", "пожалуйста", "а", "ну", "слушай", "скажи",
        "мне", "пожалуй", "будь", "добр", "можно", "скажите", "подскажите"
    )

    // Правило: kind, триггеры, что вырезать после срабатывания.
    private class Rule(
        val kind: String,
        val triggers: List<String>,
        val remove: Set<String>
    )

    private val RULES = listOf(

        Rule(
            "currency",
            listOf("валюта", "валютой", "валюту", "деньги", "денежная единица", "какие деньги"),
            setOf("какая", "какие", "какой", "в", "во", "у", "на", "стране", "страны", "это")
        ),

        // «сколько» без признака — население по умолчанию (жителей), но
        // «сколько квадратных километров» перехватывается правилом площади ниже.
        Rule(
            "population",
            listOf(
                "население", "сколько людей", "сколько человек", "сколько жителей",
                "численность", "сколько проживает", "сколько живёт", "сколько живет"
            ),
            setOf("какое", "какая", "какой", "в", "во", "у", "на", "проживает", "живёт", "живет", "это")
        ),

        Rule(
            "area",
            listOf("площадь", "сколько квадратных километров", "размер территории"),
            setOf("какая", "какой", "у", "в", "во", "территории", "это")
        ),

        Rule(
            "capital",
            listOf("столица", "столицей", "столицу", "главный город"),
            setOf("какая", "какой", "у", "в", "во", "страны", "государства", "назови", "это")
        ),

        Rule(
            "location",
            listOf("где находится", "где расположена", "где расположен", "в какой части света", "на каком материке"),
            setOf("на", "в", "во", "это", "страна", "город", "сейчас")
        ),

        Rule(
            "definition",
            listOf(
                "что такое", "кто такой", "кто такая", "кто такие",
                "расскажи про", "расскажи о", "опиши", "что за"
            ),
            setOf("это", "такое", "такой", "такая", "такие", "за", "мне", "про", "о", "об")
        )
    )

    // Общая справка, если триггера нет вовсе.
    private const val DEFAULT_KIND = "definition"

    data class Parsed(
        val kind: String,
        val entity: String,
        val raw: String
    ) {
        // Основа для поиска в базе: первые 5 букв объекта (или всё слово, если короче).
        val stem: String get() = QueryParser.stem(entity)
    }

    fun parse(phrase: String): Parsed {

        val lowered = phrase.lowercase(Locale("ru")).trim()

        var kind: String? = null
        var matchedTrigger = ""

        var text = lowered

        // Узкие правила первыми; внутри правила — самые длинные триггеры.
        for (rule in RULES) {
            val trigger = rule.triggers.sortedByDescending { it.length }.firstOrNull { lowered.contains(it) }
            if (trigger != null) {
                kind = rule.kind
                matchedTrigger = trigger
                text = removeWords(text, rule.remove + NOISE)
                break
            }
        }

        if (kind == null) {
            text = removeWords(text, NOISE)
        }

        // Из оставшегося убираем ВСЕ слова триггера:
        // «что за растение» → «…», «какие деньги в японии» → «японии».
        if (matchedTrigger.isNotEmpty()) {
            matchedTrigger.split(Regex("\\s+")).forEach { word ->
                if (word.isNotBlank()) {
                    text = text.replace(Regex("\\b" + Regex.escape(word) + "\\b"), " ")
                }
            }
        }

        val entity = cleanEntity(text, phrase)

        return Parsed(kind ?: DEFAULT_KIND, entity, lowered)
    }

    // Слова-мусор и служебные уходят, остаётся название.
    private fun removeWords(text: String, stop: Set<String>): String {

        return text
            .replace(Regex("[^а-яёa-z\\s-]"), " ")
            .split(Regex("[\\s-]+"))
            .filter { word -> word.isNotEmpty() && word !in stop }
            .joinToString(" ")
    }

    // Название: если после чистки ничего не осталось — берём исходную фразу
    // без триггера (на случай нестандартной формулировки).
    private fun cleanEntity(cleaned: String, original: String): String {

        val value = cleaned.trim()
        if (value.isNotEmpty()) return value

        return original
            .lowercase(Locale("ru"))
            .replace(Regex("[^а-яёa-z\\s-]"), " ")
            .trim()
    }

    // Первые 5 букв названия; более короткие слова — целиком.
    fun stem(entity: String): String {

        val first = entity.split(Regex("\\s+")).firstOrNull { it.isNotBlank() } ?: return ""

        val clean = first.lowercase(Locale("ru"))

        return if (clean.length <= 5) clean else clean.take(5)
    }
}