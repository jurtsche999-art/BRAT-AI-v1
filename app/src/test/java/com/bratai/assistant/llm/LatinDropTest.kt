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
    fun shortNamesStay() {

        val cleaned = SystemPrompt.dropLatin("Поставь Ubuntu и жди.")

        assertTrue("названия не выкидываем: $cleaned", cleaned.contains("Ubuntu"))
    }

    @Test
    fun russianTextIsUntouched() {

        val text = "Возьми свёклу, капусту и вари 40 минут."

        assertTrue(SystemPrompt.dropLatin(text) == text)
    }
}