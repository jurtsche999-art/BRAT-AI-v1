package com.bratai.assistant.kb

// Разбор ответа модели-парсера: она возвращает строго JSON по грамматике,
// но маленькие модели иногда добавляют префиксы/кавычки — разбираем терпимо.
sealed class ParseResult {

    // Факт для базы знаний.
    data class Fact(val query: String, val arg: String) : ParseResult()

    // Нужен веб-поиск.
    data class Web(val question: String) : ParseResult()

    // Модель не поняла — дальше «Не знаю».
    object None : ParseResult()
}

object ParserResult {

    // Допустимые query базы.
    private val QUERIES = KnowledgeBase.QUERIES

    fun parse(raw: String): ParseResult {

        val json = extractJson(raw) ?: return ParseResult.None

        val kind = field(json, "kind")?.lowercase() ?: return ParseResult.None

        return when (kind) {

            "fact" -> {
                val query = field(json, "query")?.trim().orEmpty()
                val arg = field(json, "arg")?.trim().orEmpty()

                if (query !in QUERIES || arg.isEmpty()) ParseResult.None
                else ParseResult.Fact(query, arg)
            }

            "web" -> field(json, "question")?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { ParseResult.Web(it) } ?: ParseResult.None

            else -> ParseResult.None
        }
    }

    // Первый объект в ответе модели: снимаем ```json, лишние слова вокруг.
    fun extractJson(raw: String): String? {

        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')

        if (start < 0 || end <= start) return null

        return raw.substring(start, end + 1)
    }

    // Строковое поле верхнего уровня без сторонних JSON-библиотек.
    fun field(json: String, name: String): String? {

        val regex = Regex("\"$name\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

        val match = regex.find(json) ?: return null

        return match.groupValues[1]
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .trim()
    }
}