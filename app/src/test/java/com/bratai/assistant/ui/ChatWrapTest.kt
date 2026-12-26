package com.bratai.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Перенос строк ленты: раньше ellipsize резал длинный ответ «…»,
// теперь текст переносится по словам и растёт вверх.
// Ширина символа считается простым счётчиком — Android.Paint на JVM не работает.
class ChatWrapTest {

    // 1 символ = 1.0 «пикселя»: удобно проверять перенос без Android.
    private fun measure(text: String): Float = text.length.toFloat()

    @Test
    fun shortTextStaysOneRow() {

        val rows = ChatLineWrapper.wrap("коротко", 1000f) { measure(it) }

        assertEquals(1, rows.size)
        assertEquals("коротко", rows[0])
    }

    @Test
    fun longTextWrapsInsteadOfTruncating() {

        val text = "это довольно длинный ответ который не должен обрезаться точками в конце"

        val rows = ChatLineWrapper.wrap(text, 20f) { measure(it) }

        assertTrue("строк должно быть больше одной", rows.size > 1)
        assertEquals(text.replace(" ", ""), rows.joinToString("").replace(" ", ""))
        assertTrue("точки обрезки не появляются", rows.none { it.endsWith("…") })
    }

    @Test
    fun everyRowFitsWidth() {

        val text = "слово ".repeat(40).trim()

        val rows = ChatLineWrapper.wrap(text, 15f) { measure(it) }

        rows.forEach { row ->
            assertTrue("строка шире лимита: «$row»", measure(row) <= 15f)
        }
    }

    @Test
    fun overlongWordIsBrokenByCharacters() {

        val address = "https://example.com/very/long/path/without/spaces/abcdefghijklmnopqrstuvwxyz"

        val rows = ChatLineWrapper.wrap(address, 12f) { measure(it) }

        assertTrue("адрес должен разбиться", rows.size > 1)
        assertEquals(address, rows.joinToString(""))
    }

    @Test
    fun emptyTextGivesSingleEmptyRow() {

        assertEquals(listOf(""), ChatLineWrapper.wrap("", 100f) { measure(it) })
    }
}