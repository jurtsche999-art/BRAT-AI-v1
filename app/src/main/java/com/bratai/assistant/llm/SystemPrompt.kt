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

    // Подчистить ответ модели: убрать служебные хвосты шаблона и лишние пробелы.
    fun clean(answer: String): String =
        answer
            .replace("<|im_end|>", "")
            .replace("<|im_start|>", "")
            .replace(Regex("\\s+"), " ")
            .trim()
}