package com.bratai.assistant.llm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Задание 02.01.27: модель не должна подмешивать латиницу в русский ответ
// («potsy» и обрывки шаблонов).
class LatinDropTest {

    @Test
    fun longLatinChunkIsDropped() {

        val cleaned = SystemPrompt.dropLatin("Борщ варится час, potsy добавлять в конце.")

        assertFalse(cleaned.contains("potsy"))
        assertTrue(cleaned.contains("Борщ варится"))
    }

    @Test
    fun latinOnlyAnswerIsUntouched() {

        // Если русского в ответе нет, латиницу не трогаем (перевод, названия).
        val text = "Ubuntu is ready"

        assertTrue(SystemPrompt.dropLatin(text) == text)
    }

    @Test
    fun latinWordInsideRussianIsDropped() {

        val cleaned = SystemPrompt.dropLatin("Поставь Ubuntu и жди.")

        assertTrue("латинское слово в русской фразе — мусор: $cleaned", !cleaned.contains("Ubuntu"))
        assertTrue(cleaned.contains("Поставь"))
    }

    @Test
    fun russianTextIsUntouched() {

        val text = "Возьми свёклу, капусту и вари 40 минут."

        assertTrue(SystemPrompt.dropLatin(text) == text)
    }
}