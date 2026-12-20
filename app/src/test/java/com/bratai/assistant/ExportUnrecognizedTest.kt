package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before

// Выгрузка непонятого: формат для генератора, счётчики, скрытие чувствительного.
class ExportUnrecognizedTest {

    private fun entry(phrase: String, resolved: String = "Unknown (UNKNOWN)"): UnderstandingEntry {
        return UnderstandingEntry(
            id = 1L,
            phrase = phrase,
            resolved = resolved,
            confidence = "LOW",
            executed = null,
            timestamp = 0L,
            correction = null
        )
    }

    @Before
    fun setup() {
        // Пусто, но после теста синонимы возвращаются к дефолтным.
        com.bratai.assistant.text.Normalizer.setSynonyms(emptyMap())
    }

    @org.junit.After
    fun restore() {
        com.bratai.assistant.text.Normalizer.setSynonyms(
            mapOf(
                "фонарь" to "фонарик",
                "телега" to "телеграм",
                "тг" to "телеграм",
                "юпуб" to "ютуб",
                "ют" to "ютуб",
                "музло" to "музыка",
                "громчее" to "погромче",
                "потише" to "тише",
                "макс" to "max",
                "ватсап" to "whatsapp"
            )
        )
    }

    @Test
    fun exportHasTableFormat() {

        val text = UnderstandingInsights.exportAsDictionaryTable(
            listOf(entry("включи свет"), entry("пробки"))
        )

        assertTrue(text.startsWith("| раздел | фраза | действие |"))
        assertTrue(text.contains("| из журнала | включи свет | |"))
        assertTrue(text.contains("| из журнала | пробки | |"))
    }

    @Test
    fun duplicatesOneLineWithCounter() {

        val text = UnderstandingInsights.exportAsDictionaryTable(
            listOf(entry("пробки"), entry("пробки"), entry("пробки"))
        )

        // Одна строка с фразой, счётчик в комментарии.
        assertEquals(1, text.split("| из журнала | пробки | |").size - 1)
        assertTrue(text.contains("<!-- 3 раз -->"))
    }

    @Test
    fun sensitivePhrasesHidden() {

        assertTrue(UnderstandingInsights.isSensitive("мой пароль 1234"))
        assertTrue(UnderstandingInsights.isSensitive("запомни код 1234567"))
        assertTrue(UnderstandingInsights.isSensitive("адрес улица Ленина 5"))

        val text = UnderstandingInsights.exportAsDictionaryTable(
            listOf(entry("мой пароль 1234"), entry("пробки"))
        )

        assertTrue(text.contains("<скрыто>"))
        assertTrue(!text.contains("пароль 1234"))
    }

    @Test
    fun normalPhraseNotSensitive() {

        assertTrue(!UnderstandingInsights.isSensitive("какая погода"))
        assertTrue(!UnderstandingInsights.isSensitive("поставь будильник на семь"))
    }

    @Test
    fun emptyJournalMessage() {

        assertEquals(
            "Пока нечего выписывать.",
            UnderstandingInsights.exportSummary(emptyList())
        )
    }

    @Test
    fun summaryCountsHidden() {

        val summary = UnderstandingInsights.exportSummary(
            listOf(entry("пробки"), entry("мой пароль 1234"))
        )

        assertTrue(summary.contains("Фраз: 2"))
        assertTrue(summary.contains("скрыто чувствительных: 1"))
    }
}