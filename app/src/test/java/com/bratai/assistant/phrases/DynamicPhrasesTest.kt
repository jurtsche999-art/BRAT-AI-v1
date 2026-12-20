package com.bratai.assistant.phrases

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Динамические реплики: подстановка слотов, отсутствие данных, триггеры.
class DynamicPhrasesTest {

    private val slots = mapOf(
        "time" to "09:41",
        "date" to "16 декабря, среда",
        "battery" to "41",
        "facts" to "3 факта"
    )

    @Test
    fun timePhraseUnderstood() {

        val answer = DynamicPhrases.respond("сколько время", slots)

        assertTrue(answer != null)
        assertTrue(answer!!.contains("09:41"))
    }

    @Test
    fun slangTimeTriggers() {

        assertTrue(DynamicPhrases.respond("который щас час", slots) != null)
        assertTrue(DynamicPhrases.respond("час сколько", slots) != null)
    }

    @Test
    fun datePhraseUnderstood() {

        val answer = DynamicPhrases.respond("какой день недели", slots)

        assertTrue(answer != null)
        assertTrue(answer!!.contains("16 декабря"))
    }

    @Test
    fun batteryPhraseUnderstood() {

        val answer = DynamicPhrases.respond("сколько зарядки", slots)

        assertTrue(answer != null)
        assertTrue(answer!!.contains("41"))
    }

    @Test
    fun memoryCountPhraseUnderstood() {

        val answer = DynamicPhrases.respond("что у тебя с памятью", slots)

        assertTrue(answer != null)
        assertTrue(answer!!.contains("3 факта"))
    }

    @Test
    fun missingSlotMeansNotFound() {

        // Нет слота battery — фразы про заряд не отвечаются.
        val withoutBattery = slots - "battery"

        assertNull(DynamicPhrases.respond("сколько зарядки", withoutBattery))
    }

    @Test
    fun unknownPhraseReturnsNull() {

        assertNull(DynamicPhrases.respond("открой телеграм", slots))
    }
}
