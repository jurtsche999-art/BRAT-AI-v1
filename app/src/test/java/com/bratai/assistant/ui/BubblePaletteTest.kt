package com.bratai.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Пузыри ленты: цвета и геометрия без Android.
class BubblePaletteTest {

    @Test
    fun userBubbleIsDarkerThanAssistant() {

        // «ты» справа и темнее, «брат» слева и светлее — по яркости.
        val userLum = luminance(BubblePalette.USER)
        val botLum = luminance(BubblePalette.ASSISTANT)

        assertTrue("пузырь пользователя темнее ответа брата", userLum < botLum)
        assertNotEquals(BubblePalette.USER, BubblePalette.ASSISTANT)
    }

    @Test
    fun textIsDarkForBothBubbles() {

        assertTrue("текст тёмный", luminance(BubblePalette.TEXT) < 0.25f)
    }

    private fun luminance(color: Int): Float {
        val r = (color shr 16 and 0xFF) / 255f
        val g = (color shr 8 and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    @Test
    fun wrappingRespectsBubbleWidth() {

        val measure: (String) -> Float = { it.length * 7f }

        val rows = ChatLineWrapper.wrap(
            "Это довольно длинный ответ брата, который должен переноситься по словам",
            200f,
            measure
        )

        assertTrue("перенос на несколько строк", rows.size > 1)
        assertTrue("ни одна строка не шире пузыря", rows.all { measure(it) <= 200f })
    }

    @Test
    fun shortAnswerStaysInOneRow() {

        val rows = ChatLineWrapper.wrap("Джакарта.", 400f) { it.length * 7f }

        assertEquals(1, rows.size)
        assertEquals("Джакарта.", rows[0])
    }
}