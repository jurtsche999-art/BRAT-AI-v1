package com.bratai.assistant.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Разбор фразы в запрос FTS5 — 12 фраз из задания плюс падежи и стоп-слова.
class QueryTokensTest {

    private fun match(phrase: String): String? = QueryTokens.toMatch(phrase)

    @Test
    fun capitalQuestionKeepsOnlyNameStem() {

        assertEquals("индонез*", match("какая столица Индонезии"))
        assertEquals("зимбабв*", match("какая столица Зимбабве"))
    }

    @Test
    fun whereQuestionDropsPrepositions() {

        assertEquals("казан*", match("где находится Казань"))
        assertEquals("казан*", match("в какой стране Казань"))
    }

    @Test
    fun populationQuestionKeepsCityStem() {

        assertEquals("москв*", match("сколько жителей в Москве"))
        assertEquals("кита*", match("сколько людей в Китае"))
    }

    @Test
    fun questionWordIsDroppedButSubjectStays() {

        assertEquals("растен* AND подорожник*", match("что за растение подорожник"))
    }

    @Test
    fun stemsCutLongWordsToFiveLetters() {

        assertEquals("швейцар", QueryTokens.stem("Швейцария"))
        assertEquals("индонез", QueryTokens.stem("Индонезии"))
        assertEquals("казан", QueryTokens.stem("Казани"))
        assertEquals("берн", QueryTokens.stem("Берн"))
        assertEquals("кита", QueryTokens.stem("Китае"))
        assertEquals("москв", QueryTokens.stem("Москве"))
        assertEquals("nur", QueryTokens.stem("nur"))
    }

    @Test
    fun flagsDescribeQuestionKind() {

        assertTrue(
            QueryTokens.FLAG_CAPITAL in QueryTokens.flags("какая столица Индонезии")
        )
        assertTrue(
            QueryTokens.FLAG_POPULATION in QueryTokens.flags("сколько жителей в Москве")
        )
        assertTrue(
            QueryTokens.FLAG_WHERE in QueryTokens.flags("в какой стране Казань")
        )
        assertTrue(
            QueryTokens.FLAG_CURRENCY in QueryTokens.flags("какая валюта в Китае")
        )
        assertTrue(
            QueryTokens.FLAG_AREA in QueryTokens.flags("какая площадь Китая")
        )
    }

    @Test
    fun emptyOrStopWordsGiveNoQuery() {

        assertNull(match(""))
        assertNull(match("что такое"))
        assertNull(match("расскажи пожалуйста"))
        assertNull(match("и в на у"))
    }

    @Test
    fun severalWordsJoinedWithAnd() {

        val result = match("телецкое озеро")

        assertEquals("телецк* AND озер*", result)
    }
}