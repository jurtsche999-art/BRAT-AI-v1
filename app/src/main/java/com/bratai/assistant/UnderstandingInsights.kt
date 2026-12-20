package com.bratai.assistant

import com.bratai.assistant.text.Normalizer

// Анализ журнала понимания: топ непонятых фраз по частоте.
// Основа для пополнения словаря и Q/A-памяти — то, ради чего журнал и нужен.
object UnderstandingInsights {

    data class UnrecognizedGroup(
        val phrase: String,
        val count: Int,
        val samples: List<String>
    )

    // Фразы «ничего не понял» — неизменённые и с поправками (пользователь
    // сказал иначе, значит разбор промахнулся).
    private fun isUnrecognized(entry: UnderstandingEntry): Boolean {

        val resolved = entry.resolved.lowercase()

        return resolved.startsWith("unknown") ||
            resolved.contains("не распозна") ||
            resolved.contains("без активатора") ||
            resolved.contains("пустое название") ||
            resolved.contains("приложение не найдено")
    }

    // Топ непонятых фраз, сгруппированных по нормализованной форме.
    fun topUnrecognized(
        entries: List<UnderstandingEntry>,
        limit: Int = 20
    ): List<UnrecognizedGroup> {

        val groups = LinkedHashMap<String, MutableList<UnderstandingEntry>>()

        entries.forEach { entry ->

            if (!isUnrecognized(entry) || entry.phrase.isBlank()) {
                return@forEach
            }

            val key = Normalizer.normalize(entry.phrase).ifBlank { entry.phrase.lowercase() }

            groups.getOrPut(key) { mutableListOf() }.add(entry)
        }

        return groups.entries
            .map { (_, items) ->
                UnrecognizedGroup(
                    phrase = items.first().phrase,
                    count = items.size,
                    samples = items.map { it.phrase }.distinct().take(3)
                )
            }
            .sortedByDescending { it.count }
            .take(limit)
    }

    // Непонятые фразы, которые встречались минимум minCount раз.
    fun repeated(entries: List<UnderstandingEntry>, minCount: Int = 2): List<UnrecognizedGroup> {
        return topUnrecognized(entries, limit = Int.MAX_VALUE)
            .filter { it.count >= minCount }
    }

    // Фразы с поправками: что пользователь хотел сказать на самом деле.
    fun corrections(entries: List<UnderstandingEntry>): List<Pair<String, String>> {

        return entries.mapNotNull { entry ->

            val correction = entry.correction ?: return@mapNotNull null

            entry.phrase to correction
        }
    }

    // Текст для экрана «Топ непонятого» (копирование/письмо в отчёт).
    fun reportText(entries: List<UnderstandingEntry>, limit: Int = 20): String {

        val top = topUnrecognized(entries, limit)

        if (top.isEmpty()) {
            return "Непонятого пока нет."
        }

        return buildString {

            appendLine("Топ непонятого (${top.size}):")

            top.forEachIndexed { index, group ->
                appendLine("${index + 1}. ${group.phrase} — ${group.count} раз")
            }

            val corrections = corrections(entries)

            if (corrections.isNotEmpty()) {
                appendLine()
                appendLine("С поправками (${corrections.size}):")
                corrections.take(limit).forEach { (said, wanted) ->
                    appendLine("«$said» → «$wanted»")
                }
            }
        }
    }

    // Чувствительная фраза: цифры 6+, слова пароль/пин/код, похоже на адрес.
    fun isSensitive(phrase: String): Boolean {

        val lowered = phrase.lowercase()

        if (Regex("\\d{6,}").containsMatchIn(lowered)) return true

        if (listOf("пароль", "пин", "pin", "код доступа", "cvv", "карт").any { lowered.contains(it) }) {
            return true
        }

        // Адрес: улица + число, «д.», «кв.».
        if (Regex("(ул\\.|улица|проспект|переулок|д\\.\\s*\\d|кв\\.\\s*\\d)").containsMatchIn(lowered)) {
            return true
        }

        return false
    }

    // Текст для файла словаря: таблица | раздел | фраза | действие |.
    // Повторяющиеся фразы — одна строка со счётчиком в комментарии.
    // Чувствительные — <скрыто>.
    fun exportAsDictionaryTable(
        entries: List<UnderstandingEntry>,
        limit: Int = 100
    ): String {

        val top = topUnrecognized(entries, limit)

        val builder = StringBuilder()

        builder.appendLine("| раздел | фраза | действие |")
        builder.appendLine("|---|---|---|")

        top.forEach { group ->

            val phrase = if (isSensitive(group.phrase)) "<скрыто>" else group.phrase

            if (group.count > 1) {
                builder.appendLine("<!-- ${group.count} раз -->")
            }

            builder.appendLine("| из журнала | $phrase | |")
        }

        return builder.toString()
    }

    // Сколько записей будет выгружено и сколько скрыто.
    fun exportSummary(entries: List<UnderstandingEntry>, limit: Int = 100): String {

        val top = topUnrecognized(entries, limit)

        if (top.isEmpty()) {
            return "Пока нечего выписывать."
        }

        val hidden = top.count { isSensitive(it.phrase) }

        return "Фраз: ${top.size}" + if (hidden > 0) ", скрыто чувствительных: $hidden" else ""
    }
}