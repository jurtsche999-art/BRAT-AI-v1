package com.bratai.assistant.text

import java.util.Locale

// Нормализация фраз: одна и та же для словаря и для входящей речи —
// иначе точное совпадение не сработает.
object Normalizer {

    private val fillers = listOf("слушай", "так", "ну", "э")

    // Синонимы-сленг: только то, что не меняет смысла. Заполняется из
    // assets/synonyms.json при старте (или дефолтом).
    @Volatile
    private var synonyms: Map<String, String> = mapOf(
        "фонарь" to "фонарик",
        "телега" to "телеграм",
        "тг" to "телеграм",
        "юпуб" to "ютуб",
        "ют" to "ютуб",
        "музло" to "музыка",
        "громчее" to "погромче",
        "потише" to "тише",
        "макс" to "max",
        "ватсап" to "whatsapp"
    )

    fun setSynonyms(map: Map<String, String>) {
        synonyms = map
    }

    fun currentSynonyms(): Map<String, String> = synonyms

    // Слова-синонимы в пофразном режиме.
    private fun applySynonyms(text: String): String {

        return text.split(" ").joinToString(" ") { word ->
            synonyms[word] ?: word
        }
    }

    // Ключ без учёта порядка слов: слова по алфавиту.
    // Используется как второй проход после точного совпадения.
    fun sortKey(phrase: String): String {

        val normalized = applySynonyms(normalize(phrase))

        if (normalized.isEmpty()) return ""

        return normalized.split(" ")
            .filter { it.isNotBlank() }
            .sorted()
            .joinToString(" ")
    }

    // Совпадают ли множества слов (защита от ложной склейки).
    fun sameWords(a: String, b: String): Boolean {

        fun words(text: String): Set<String> =
            applySynonyms(normalize(text)).split(" ").filter { it.isNotBlank() }.toSet()

        return words(a) == words(b)
    }

    fun normalize(phrase: String): String {

        var text = phrase
            .lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("[^а-яa-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        // Активатор в начале — обращение, срезаем.
        text = text.replaceFirst(Regex("^э\\s*й\\s+брат\\b"), "")
        text = text.replaceFirst(Regex("^братан\\b"), "")
        text = text.replaceFirst(Regex("^брат\\b"), "")

        // Филлеры в начале: максимум три подряд.
        repeat(3) {
            text = text.trim().let { trimmed ->
                fillers.firstOrNull { trimmed == it || trimmed.startsWith("$it ") }
                    ?.let { trimmed.removePrefix(it).trim() } ?: trimmed
            }
        }

        // Вежливые хвосты не несут смысла: «сколько время, пожалуйста».
        val tail = listOf("пожалуйста", "пожалуйсто", "плиз")

        repeat(2) {
            text = text.trim().let { trimmed ->
                tail.firstOrNull { trimmed.endsWith(" $it") }
                    ?.let { trimmed.removeSuffix(it).trim() } ?: trimmed
            }
        }

        return applySynonyms(text.trim())
    }
}