package com.bratai.assistant.speech

// Сборка hotwords для Sherpa-ONNX. Логика чистая: файл assets/hotwords.txt
// генерирует tools/gen_hotwords.py, здесь — разбор, чистка, лимит и boost.
// Формат строки: "фраза" или "фраза:boost" (например "фонарик:2.0").
object HotwordsProvider {

    const val MAX_LINES = 500
    const val MAX_CHARS = 40
    const val MAX_WORDS = 5

    // Слова, которым даём усиление (совпадает с BOOST в tools/gen_hotwords.py).
    val BOOST: Map<String, Float> = mapOf(
        "фонарик" to 2.0f,
        "будильник" to 2.0f,
        "напомни" to 2.0f,
        "телеграм" to 2.0f,
        "погромче" to 2.0f,
        "тише" to 2.0f
    )

    // Только кириллица, пробел и дефис: латиница и цифры движку не нужны.
    fun isCyrillicOnly(text: String): Boolean {

        if (text.isEmpty()) return false

        for (char in text) {
            val lower = char.lowercaseChar()
            val isLetter = lower in 'а'..'я' || lower == 'ё'
            if (!isLetter && char != ' ' && char != '-') return false
        }

        return text != "-" && !text.startsWith("-") && !text.endsWith("-")
    }

    fun normalize(text: String): String {

        val builder = StringBuilder(text.length)

        for (char in text.lowercase()) {
            val mapped = if (char == 'ё') 'е' else char
            val keep = mapped in 'а'..'я' || mapped == ' ' || mapped == '-'
            builder.append(if (keep) mapped else ' ')
        }

        return builder.toString().split(" ")
            .filter { it.isNotEmpty() }
            .joinToString(" ")
    }

    // Разбор строки на фразу и boost. Возвращает null, если фраза не проходит чистку.
    fun parseLine(raw: String): Pair<String, Float>? {

        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return null

        val colon = trimmed.lastIndexOf(':')

        val phrasePart: String
        var boost = 0f

        if (colon > 0) {
            val maybeBoost = trimmed.substring(colon + 1).trim().toFloatOrNull()
            if (maybeBoost != null && maybeBoost > 0f) {
                phrasePart = trimmed.substring(0, colon)
                boost = maybeBoost
            } else {
                phrasePart = trimmed
            }
        } else {
            phrasePart = trimmed
        }

        val phrase = normalize(phrasePart)
        if (phrase.isEmpty() || phrase.length > MAX_CHARS) return null
        if (phrase.split(" ").size > MAX_WORDS) return null
        if (!isCyrillicOnly(phrase)) return null

        return phrase to boost
    }

    // Файл целиком → строки для передачи в движок.
    fun parse(assetText: String): List<String> {

        val commands = ArrayList<String>()
        val seen = HashSet<String>()

        for (raw in assetText.lineSequence()) {

            val parsed = parseLine(raw) ?: continue
            val phrase = parsed.first
            if (!seen.add(phrase)) continue
            if (commands.size >= MAX_LINES) break

            val boost = if (parsed.second > 0f) parsed.second else BOOST[phrase]
            commands.add(if (boost != null && boost > 0f) "$phrase:$boost" else phrase)
        }

        return commands
    }

    // Сборка из частей: фразы словаря + названия действий + синонимы.
    fun build(
        phrases: List<String>,
        actions: List<String>,
        synonyms: List<String>
    ): List<String> {

        val commands = ArrayList<String>()
        val seen = HashSet<String>()

        fun add(raw: String) {

            val phrase = normalize(raw)
            if (phrase.isEmpty() || phrase.length > MAX_CHARS) return
            if (phrase.split(" ").size > MAX_WORDS) return
            if (!isCyrillicOnly(phrase)) return
            if (!seen.add(phrase)) return
            if (commands.size >= MAX_LINES) return

            val boost = BOOST[phrase]
            commands.add(if (boost != null) "$phrase:$boost" else phrase)
        }

        phrases.forEach { add(it) }
        actions.forEach { add(it) }
        synonyms.forEach { add(it) }

        return commands
    }

    // Строка для движка: без boost у той фразы, которой усиление не задано.
    fun phraseOnly(line: String): String {
        val colon = line.lastIndexOf(':')
        return if (colon > 0 && line.substring(colon + 1).toFloatOrNull() != null) {
            line.substring(0, colon)
        } else {
            line
        }
    }

    fun text(lines: List<String>): String = lines.joinToString("\n") + "\n"
}