package com.bratai.assistant.kb

// Ограничение озвучки: голосом не больше 120 символов (≈9 с синтеза).
// Длинный ответ остаётся на экране целиком, а в TTS уходит первая часть —
// обрезаем по границе предложения, чтобы не рубить слово посередине.
object SpeechLimit {

    const val MAX_CHARS = 120

    fun cut(text: String): String {

        val value = text.trim()

        if (value.length <= MAX_CHARS) return value

        val window = value.substring(0, MAX_CHARS)

        // Последний знак конца предложения в окне — самый естественный обрез.
        val sentenceEnd = window.indexOfLast { it == '.' || it == '!' || it == '?' || it == '…' }

        if (sentenceEnd > 30) return window.substring(0, sentenceEnd + 1).trim()

        // Знака нет — режем по последнему пробелу и закрываем точкой.
        val space = window.indexOfLast { it == ' ' }

        if (space > 30) return window.substring(0, space).trim() + "."

        return window.trim() + "."
    }
}