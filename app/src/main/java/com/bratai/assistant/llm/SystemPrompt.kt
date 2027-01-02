package com.bratai.assistant.llm

// Системный промпт для локальной модели. Жёстко: коротко, без списков и символов —
// ответ идёт в Piper, а не в чат.
object SystemPrompt {

    const val RULES = "Ты голосовой помощник Брат. Отвечай 1–2 короткими предложениями, " +
        "без списков, без смайлов и символов, только текст, удобный для озвучивания."

    // Модель не знает реальной даты: Qwen2.5 отвечал «Сегодня 17 октября 2023 года» —
    // дата из обучающих данных. Теперь настоящий день подставляется в системный промпт.
    // Провайдер меняется в тестах; в приложении работает дефолтный.
    var todayProvider: () -> String = { defaultToday() }

    fun build(phrase: String): String {

        val today = todayProvider().trim()

        val context = if (today.isEmpty()) RULES else "$RULES Сегодня $today."

        return "<|im_start|>system\n$context<|im_end|>\n" +
            "<|im_start|>user\n$phrase<|im_end|>\n" +
            "<|im_start|>assistant\n"
    }

    // «26 декабря 2026 года, суббота, 13:49» — для озвучки моделью без перевода.
    fun defaultToday(): String {

        return try {
            val date = java.time.LocalDate.now()
            val time = java.time.LocalTime.now()

            val months = listOf(
                "января", "февраля", "марта", "апреля", "мая", "июня",
                "июля", "августа", "сентября", "октября", "ноября", "декабря"
            )

            val days = listOf(
                "понедельник", "вторник", "среда", "четверг",
                "пятница", "суббота", "воскресенье"
            )

            val clock = time.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

            "${date.dayOfMonth} ${months[date.monthValue - 1]} ${date.year} года, " +
                "${days[date.dayOfWeek.value - 1]}, $clock"
        } catch (e: Exception) {
            ""
        }
    }

    // Ответ пригоден для озвучки: непустой, без markdown и списков.
    fun isSpeakable(answer: String): Boolean {

        val text = answer.trim()

        if (text.isEmpty()) return false
        if (text.length > 400) return false
        if (text.contains("```")) return false
        if (text.contains("\n- ")) return false
        if (text.contains("\n* ")) return false

        return true
    }

    // Подчистить ответ модели: срезать хвост шаблона и оборванный конец.
    // Малая модель (1–2B в Q4) не закрывает реплику и продолжает шаблон:
    // «Толстой. user какая самая длинная книга…» — режем жёстко, как решил хозяин
    // (слово «user» в обычном русском ответе практически не встречается).
    // Латиница внутри русского ответа — почти всегда огрызок шаблона или «potsy»,
    // которого в ответе быть не должно (задание 02.01.27). Выбрасываем такие куски,
    // но сохраняем короткие аббревиатуры латиницей, если они стоят отдельно.
    private val LATIN_CHUNK = Regex("[A-Za-z][A-Za-z'`-]*")

    fun dropLatin(text: String): String {

        if (text.isEmpty()) return text

        // Явные англоязычные фразы (три слова латиницей подряд) — выкидываем целиком.
        // В русском ответе латинские слова — почти всегда мусор шаблона,
        // поэтому убираем все. Не трогаем только строки, где русского нет вовсе
        // (ответ пользователю латиницей), — так просит проверка 02.01.27.
        val hasRussian = text.any { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }
        if (!hasRussian) return text

        var value = LATIN_CHUNK.replace(text, " ")

        value = value.replace(Regex("\\s+"), " ").trim()
        return value
    }

    fun clean(answer: String): String {

        var text = answer

        // Сначала «законные» маркеры конца реплики — снимаем, но точку ответа не трогаем.
        text = text.replace("<|im_end|>", " ").replace("<|endoftext|>", " ")

        // Всё после любого служебного маркера — уже не ответ, а шаблон.
        for (marker in CUT_MARKERS) {
            val index = text.indexOf(marker)
            if (index >= 0) text = text.substring(0, index)
        }

        // Роли чат-шаблона — только как отдельное слово, в любом месте строки.
        val role = ROLE_REGEX.find(text.removePrefix("\n"))
        if (role != null && role.range.first > 0) {
            text = text.substring(0, role.range.first)
        } else if (role != null) {
            text = text.substring(text.indexOf('\n').let { if (it > 0) it + 1 else 0 })
        }

        text = dropLatin(text)

        text = text.replace(Regex("\\s+"), " ").trim()

        // Упёрлись в лимит токенов — конец обрывается. Знак конца предложения уже есть
        // (обрезка шаблона могла его срезать) — просто ставим точку, иначе режем
        // до последнего законченного предложения.
        if (!isTruncated(text)) return text

        return if (text.contains('.')) dropBrokenTail(text) else "$text."
    }

    private val CUT_MARKERS = listOf("<|", "<｜", "</s>", "<s>")

    // Роль чат-шаблона отдельным словом: «user», «assistant», «system».
    private val ROLE_REGEX = Regex("(^|\\s)(user|assistant|system)(\\s|$)", RegexOption.IGNORE_CASE)

    // Признак обрыва: нет завершающей точки/вопроса/восклицания.
    fun isTruncated(text: String): Boolean =
        text.isNotEmpty() && !text.endsWith(".") && !text.endsWith("!") &&
            !text.endsWith("?") && !text.endsWith("…") && !text.endsWith(":") &&
            !text.endsWith(")") && !text.endsWith("\"")

    // Отрезаем недописанный последний кусок: до последнего знака конца предложения.
    fun dropBrokenTail(text: String): String {

        val end = text.indexOfLast { it == '.' || it == '!' || it == '?' }

        if (end > 0) {
            return text.substring(0, end + 1).trim()
        }

        val space = text.indexOfLast { it == ' ' }
        if (space > 0) {
            return text.substring(0, space).trim() + "."
        }

        return text
    }
}