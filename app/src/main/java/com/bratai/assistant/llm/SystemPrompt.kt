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
    // Малая модель (1–2B в Q4) не закрывает реплику и продолжает шаблон:
    // «Толстой. user какая самая длинная книга…» — режем жёстко, как решил хозяин
    // (слово «user» в обычном ответе практически не встречается).
    fun clean(answer: String): String {

        var text = answer

        // Сначала «законные» маркеры конца реплики — убираем, но точку ответа не трогаем.
        text = text.replace("<|im_end|>", " ").replace("<|endoftext|>", " ")

        // Всё после любого служебного маркера — уже не ответ, а шаблон.
        for (marker in CUT_MARKERS) {
            val index = text.indexOf(marker)
            if (index >= 0) text = text.substring(0, index)
        }

        // Роли чат-шаблона в любом месте строки — до первого такого слова.
        for (role in ROLE_WORDS) {
            val index = text.indexOf(role, ignoreCase = true)
            if (index > 0) text = text.substring(0, index)
        }

        text = text.replace(Regex("\\s+"), " ").trim()

        // Обработка упёрлась в лимит токенов — обрыв на полуслове: подчищаем хвост.
        return if (isTruncated(text)) dropBrokenTail(text) else text
    }

    private val CUT_MARKERS = listOf("<|", "<｜", "</s>", "<s>")

    // Роли чат-шаблона: «user», «assistant», «system» — в любом месте ответа.
    private val ROLE_WORDS = listOf(" user", " assistant", " system", "\nuser", "\nassistant", "\nsystem")

    // Признак обрыва: нет завершающей точки/вопроса/восклицания.
    fun isTruncated(text: String): Boolean =
        text.isNotEmpty() && !text.endsWith(".") && !text.endsWith("!") &&
            !text.endsWith("?") && !text.endsWith("…") && !text.endsWith(":") &&
            !text.endsWith(")") && !text.endsWith("\"")

    // Отрезаем недописанный последний кусок: до последнего знака конца предложения,
    // а если его нет — до последнего целого слова с точкой.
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