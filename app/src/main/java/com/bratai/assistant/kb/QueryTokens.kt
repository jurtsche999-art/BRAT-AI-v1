package com.bratai.assistant.kb

// Разбор фразы в запрос к FTS5 — за пару миллисекунд, без модели.
// «какая столица Индонезии» → «столиц* AND индон*».
object QueryTokens {

    // Стоп-слова и обороты: выбрасываем целиком, они не ищутся в базе.
    private val STOP_WORDS = setOf(
        "что", "такое", "кто", "какой", "какая", "какое", "какие", "каков",
        "расскажи", "подскажи", "скажи", "пожалуйста", "мне", "это", "про",
        "где", "находится", "пребывает", "в", "во", "на", "у", "и", "а", "с",
        "сколько", "какого", "каком", "какую", "чем", "для", "из", "по",
        "есть", "ли", "самый", "самая", "самое", "самые", "ты", "знаешь",
        "если", "бы", "же", "же", "не", "так", "вот", "ну", "да", "нет",
        "мне", "нам", "тебе", "вам", "его", "её", "их", "мой", "моя", "моё"
    )

    // Слова, которые описывают вопрос, а не объект поиска: превращаются в
    // специальные «признаки», по которым затем выбирается форма ответа.
    private val FEATURES = mapOf(
        "столица" to "столиц", "столице" to "столиц", "столицу" to "столиц",
        "население" to "населен", "жителей" to "жител", "жители" to "жител",
        "людей" to "жител", "проживает" to "жител",
        "площадь" to "площад", "площади" to "площад", "территория" to "площад",
        "валюта" to "валют", "валюту" to "валют", "деньги" to "валют",
        "город" to "город", "городе" to "город", "города" to "город",
        "страна" to "стран", "стране" to "стран", "страны" to "стран"
    )

    // Признаки вопроса: что именно просят про объект.
    val FLAG_CAPITAL = "столиц"
    val FLAG_POPULATION = "жител"
    val FLAG_AREA = "площад"
    val FLAG_CURRENCY = "валют"
    val FLAG_WHERE = "стран"

    fun flags(phrase: String): Set<String> {

        val tokens = words(phrase)

        val found = HashSet<String>()

        tokens.forEach { word ->
            when {
                word.startsWith("столиц") || word.startsWith("столиц") -> found.add(FLAG_CAPITAL)
                word.startsWith("населен") || word.startsWith("жител") ||
                    word == "людей" || word.startsWith("прожива") -> found.add(FLAG_POPULATION)
                word.startsWith("площад") || word.startsWith("территор") -> found.add(FLAG_AREA)
                word.startsWith("валют") || word == "деньги" -> found.add(FLAG_CURRENCY)
                word.startsWith("стран") || word == "стране" || word == "страны" -> found.add(FLAG_WHERE)
                word.startsWith("город") -> found.add("город")
            }
        }

        return found
    }

    // Запрос к FTS5: основы слов через AND. null — искать нечего.
    fun toMatch(phrase: String): String? {

        val tokens = words(phrase)

        // Сначала значимые слова (не признаки, не стоп-слова).
        val meaningful = tokens.filter { word ->
            word !in STOP_WORDS && word.length >= 3 && !FEATURES.containsKey(word)
        }

        if (meaningful.isEmpty()) return null

        return meaningful
            .map { stem(it) }
            .distinct()
            .joinToString(" AND ") { "$it*" }
    }

    // Слова без пунктуации, в нижнем регистре.
    private fun words(phrase: String): List<String> {

        return phrase
            .lowercase()
            .replace(Regex("[^а-яёa-z0-9\\s-]"), " ")
            .split(Regex("[\\s-]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in STOP_WORDS }
    }

    // Основа слова: срезаем гласное окончание, основа кончается на согласную.
    // «Индонезии» → «индонези»? нет: → «индонез», «Зимбабве» → «зимбабв»,
    // «Китае» → «кит», «Москве» → «москв», «подорожник» → «подорожн».
    // Так FTS-префикс задевает любой падеж и не задевает соседние слова.
    fun stem(word: String): String {

        var clean = word.trim().lowercase()

        if (clean.length <= 3) return clean

        // Латиницу не режем: name_en ищется как есть.
        if (clean.any { it in "abcdefghijklmnopqrstuvwxyz" }) return clean

        // Срезаем до 3 гласных на конце: «Индонезии» → «индонез», «Китае» → «кит».
        var cut = 0
        while (cut < 3 && clean.length - cut > 4 && clean.last() in VOWELS) {
            clean = clean.dropLast(1)
            cut++
        }

        return clean
    }

    // Гласные русского языка: основа должна кончаться на согласную.
    private const val VOWELS = "аеёиоуыэюяьй"
}