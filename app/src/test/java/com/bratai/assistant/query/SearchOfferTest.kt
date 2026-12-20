package com.bratai.assistant.query

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Предложение поиска: триггеры, антиспам, тишина.
class SearchOfferTest {

    @Test
    fun offerExpiresAfterFifteenSeconds() {

        SearchOffer.clear()

        SearchOffer.ask("кто президент франции", now = 1000L)

        assertTrue(SearchOffer.isPending(1000L + 14_000))
        assertTrue(!SearchOffer.isPending(1000L + 16_000))

        SearchOffer.clear()
    }

    @Test
    fun yesTriggerOpens() {

        SearchOffer.yesTriggers = listOf("да", "ага", "давай", "го", "открой", "открывай", "посмотри", "валяй", "ну открывай уже")

        SearchOffer.clear()

        SearchOffer.ask("кто президент франции", now = 1000L)

        assertEquals(SearchOffer.Decision.OPEN, SearchOffer.decide("да", 2000L))
        assertEquals(SearchOffer.Decision.OPEN, SearchOffer.decide("ну открывай уже", 2000L))

        SearchOffer.clear()
    }

    @Test
    fun noTriggerDeclines() {

        SearchOffer.clear()

        SearchOffer.ask("кто президент франции", now = 1000L)

        assertEquals(SearchOffer.Decision.DECLINE, SearchOffer.decide("не надо", 2000L))
        assertEquals(SearchOffer.Decision.DECLINE, SearchOffer.decide("сам найду", 2000L))

        SearchOffer.clear()
    }

    @Test
    fun notATriggerClosesSilently() {

        SearchOffer.clear()

        SearchOffer.ask("кто президент франции", now = 1000L)

        assertEquals(SearchOffer.Decision.NOT_A_TRIGGER, SearchOffer.decide("включи музыку", 2000L))

        // Закрытие состояния делает вызывающий код — он же обрабатывает фразу.
        SearchOffer.clear()

        assertTrue(!SearchOffer.isPending(2000L))
    }

    @Test
    fun noOffersMoreThanOncePerMinute() {

        SearchOffer.clear()

        val base = 10_000L

        SearchOffer.ask("вопрос один", base)

        assertTrue(!SearchOffer.canOffer(base + 5_000))

        SearchOffer.clear()

        assertTrue(SearchOffer.canOffer(base + 61_000))

        SearchOffer.clear()
    }

    @Test
    fun threeRefusalsMuteForFiveMinutes() {

        SearchOffer.clear()

        val base = 100_000L

        SearchOffer.refusal(base)
        SearchOffer.refusal(base + 5_000)
        SearchOffer.refusal(base + 10_000)

        assertTrue(!SearchOffer.canOffer(base + 20_000))
        assertTrue(SearchOffer.canOffer(base + 5 * 60_000 + 11_000))

        SearchOffer.clear()
    }

    @Test
    fun cleanQueryStripsActivatorAndFillers() {

        assertEquals(
            "кто президент франции",
            SearchOffer.cleanUp("брат ну кто президент франции")
        )
    }

    @Test
    fun repeatQuestionMeansYes() {

        SearchOffer.clear()

        SearchOffer.ask("кто президент франции", now = 1000L)

        assertEquals(
            SearchOffer.Decision.OPEN,
            SearchOffer.decide("кто президент франции", 2000L)
        )

        SearchOffer.clear()
    }
}