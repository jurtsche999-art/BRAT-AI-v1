package com.bratai.assistant.llm

// Системный промпт для локальной модели. Жёстко: коротко, без списков и символов —
// ответ идёт в Piper, а не в чат.
object SystemPrompt {

    const val RULES = "Ты голосовой помощник Брат. Отвечай 1–2 короткими предложениями, " +
        "без списков, без смайлов и символов, только текст, удобный для озвучивания."

    // Qwen2.5-Instruct понимает chat-шаблон; собираем его вручную — llama.cpp без сервера.
    fun build(phrase: String): String =
        "<|im_start|>system\n$RULES<|im_end|>\n" +
            "<|im_start|>user\n$phrase<|im_end|>\n" +
            "<|im_start|>assistant\n"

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

    // Подчистить ответ модели: обрезать хвост шаблона и лишние пробелы.
    // Малая модель (1–2B в Q4) не всегда сама закрывает реплику и продолжает
    // «<|im_start|>user …»: сначала режем по первому служебному маркеру,
    // потом убираем то, что осталось от голых тегов.
    fun clean(answer: String): String {

        var text = answer

        // Всё после первого маркера шаблона — уже не ответ.
        for (marker in CUT_MARKERS) {
            val index = text.indexOf(marker)
            if (index >= 0) text = text.substring(0, index)
        }

        // Модель может начать «новую роль» без служебных тегов.
        for (role in ROLE_MARKERS) {
            val index = text.indexOf(role, ignoreCase = true)
            if (index > 0) text = text.substring(0, index)
        }

        return text
            .replace("<|im_end|>", "")
            .replace("<|im_start|>", "")
            .trim()
            .trimEnd('.', ',', ':', ';', '—', '-')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val CUT_MARKERS = listOf("<|", "<｜", "</s>", "<s>")

    // Роли чат-шаблона: «user», «assistant», «system» на начале строки (после переноса).
    private val ROLE_MARKERS = listOf("\nuser", "\nassistant", "\nsystem", "\nUser", "\nAssistant")
}