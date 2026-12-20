package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Топ непонятого: группировка по нормализованной форме, счётчики, поправки.
class UnderstandingInsightsTest {

    private fun entry(
        phrase: String,
        resolved: String,
        correction: String? = null,
        id: Long = 1L
    ): UnderstandingEntry {
        return UnderstandingEntry(
            id = id,
            phrase = phrase,
            resolved = resolved,
            confidence = "LOW",
            executed = null,
            timestamp = 0L,
            correction = correction
        )
    }

    @Test
    fun groupsSamePhraseInDifferentForms() {

        val entries = listOf(
            entry("какая погода", "Unknown (FACTUAL)"),
            entry("Какая погода?", "Unknown (FACTUAL)"),
            entry("брат какая погода", "Unknown (FACTUAL)")
        )

        val top = UnderstandingInsights.topUnrecognized(entries)

        assertEquals(1, top.size)
        assertEquals(3, top[0].count)
    }

    @Test
    fun sortsByFrequency() {

        val entries = listOf(
            entry("погода", "Unknown (FACTUAL)"),
            entry("пробки", "Unknown (FACTUAL)"),
            entry("пробки", "Unknown (FACTUAL)"),
            entry("пробки", "Unknown (FACTUAL)")
        )

        val top = UnderstandingInsights.topUnrecognized(entries)

        assertEquals("пробки", top[0].phrase)
        assertEquals(3, top[0].count)
    }

    @Test
    fun ignoresUnderstoodPhrases() {

        val entries = listOf(
            entry("открой ютуб", "OpenAnyApp"),
            entry("который час", "Dictionary"),
            entry("что-то непонятное", "Unknown (UNKNOWN)")
        )

        val top = UnderstandingInsights.topUnrecognized(entries)

        assertEquals(1, top.size)
        assertEquals("что-то непонятное", top[0].phrase)
    }

    @Test
    fun correctionsCollected() {

        val entries = listOf(
            entry("включи свет", "Unknown (UNKNOWN)", correction = "включи лампу"),
            entry("который час", "Dictionary")
        )

        val corrections = UnderstandingInsights.corrections(entries)

        assertEquals(1, corrections.size)
        assertEquals("включи свет" to "включи лампу", corrections[0])
    }

    @Test
    fun repeatedRespectsThreshold() {

        val entries = listOf(
            entry("один раз", "Unknown (UNKNOWN)"),
            entry("два раза", "Unknown (UNKNOWN)"),
            entry("два раза", "Unknown (UNKNOWN)")
        )

        val repeated = UnderstandingInsights.repeated(entries, minCount = 2)

        assertEquals(1, repeated.size)
        assertEquals("два раза", repeated[0].phrase)
    }

    @Test
    fun reportContainsNumbers() {

        val entries = listOf(
            entry("пробки", "Unknown (FACTUAL)"),
            entry("пробки", "Unknown (FACTUAL)")
        )

        val text = UnderstandingInsights.reportText(entries)

        assertTrue(text.contains("пробки"))
        assertTrue(text.contains("2"))
    }

    @Test
    fun emptyJournalIsHonest() {

        assertEquals("Непонятого пока нет.", UnderstandingInsights.reportText(emptyList()))
        assertTrue(UnderstandingInsights.topUnrecognized(emptyList()).isEmpty())
    }
}