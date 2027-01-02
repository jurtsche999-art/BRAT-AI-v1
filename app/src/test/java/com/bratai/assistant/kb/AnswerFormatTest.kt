package com.bratai.assistant.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Форма ответа по kind и решение «идти ли в поиск».
class AnswerFormatTest {

    @Test
    fun capitalForm() {

        assertEquals(
            "Столица Индонезии — Джакарта.",
            KbFormatter.formatFact("Индонезия", "capital", "Джакарта")
        )
    }

    @Test
    fun currencyForm() {

        assertEquals(
            "Валюта Швейцарии — швейцарский франк.",
            KbFormatter.formatFact("Швейцария", "currency", "швейцарский франк")
        )
    }

    @Test
    fun populationIsSpokenAsWords() {

        val text = KbFormatter.formatFact("Москва", "population", "10381222")

        assertTrue(text!!.startsWith("Население Москвы — "))
        assertTrue("число словами: $text", text.contains("10 миллионов"))
    }

    @Test
    fun areaIsSpokenAsWords() {

        val text = KbFormatter.formatFact("Россия", "area", "17098242.0")

        assertEquals("Площадь России — 17 миллионов квадратных километров.", text)
    }

    @Test
    fun locationForm() {

        assertEquals(
            "Экваториальная Гвинея находится в регионе Центральная Африка.",
            KbFormatter.formatFact("Экваториальная Гвинея", "location", "Центральная Африка")
        )
    }

    @Test
    fun definitionStaysAsIs() {

        val text = KbFormatter.formatFact(
            "Пушкин", "definition", "Пушкин — русский поэт"
        )

        assertEquals("Пушкин — русский поэт", text)
    }

    @Test
    fun emptyValueGivesNothing() {

        assertNull(KbFormatter.formatFact("Россия", "capital", "  "))
    }

    @Test
    fun factualQuestionsGoToSearch() {

        assertTrue(SearchGate.isFactual("кто такой Пушкин"))
        assertTrue(SearchGate.isFactual("что такое фотосинтез"))
        assertTrue(SearchGate.isFactual("где находится Казань"))
        assertTrue(SearchGate.isFactual("в каком году построили Эверест"))
        assertTrue(SearchGate.isFactual("какая погода завтра"))
        assertTrue(SearchGate.isFactual("найди рецепт борща"))
    }

    @Test
    fun chatAndAdviceStayWithModel() {

        assertFalse("почему — модели", SearchGate.isFactual("почему небо голубое"))
        assertFalse(SearchGate.isFactual("придумай тост"))
        // Задание 02.01.27: готовку модель не сочиняет — уходит в поиск.
        assertTrue("рецепт — в поиск, не модель", SearchGate.isFactual("как приготовить плов"))
        assertFalse(SearchGate.isFactual("переведи на английский"))
        assertFalse(SearchGate.isFactual("успокой меня"))
        assertFalse(SearchGate.isFactual("как дела"))
        assertFalse(SearchGate.isFactual(""))
    }

    @Test
    fun dbVersionChangesWhenSchemaGrows() {

        // Старая база без facts не должна оставаться в приложении:
        // проверка идёт по версии и наличию таблицы, а не по размеру.
        assertEquals(4, com.bratai.assistant.kb.FactsBase.DB_VERSION)
        assertEquals(144_897, com.bratai.assistant.kb.FactsBase.EXPECTED_FACTS)
    }

    @Test
    fun speechIsLimitedTo120Chars() {

        val long = "Это длинный ответ брата, который не должен занимать двадцать секунд озвучки. " +
            "Второе предложение тоже тут есть, и третье, и четвёртое для проверки обрезки."

        val cut = SpeechLimit.cut(long)

        assertTrue("не длиннее 120 символов", cut.length <= SpeechLimit.MAX_CHARS)
        assertTrue("заканчивается знаком предложения", cut.last() == '.' || cut.last() == '!')

        // Короткий текст не трогаем вовсе.
        assertEquals("Джакарта.", SpeechLimit.cut("Джакарта."))
    }

    @Test
    fun cityListAnswerAndThreshold() {

        assertEquals(
            "Крупные города Кубы: Гавана, Сантьяго-де-Куба, Камагуэй.",
            KbFormatter.countryCities("Куба", listOf("Гавана", "Сантьяго-де-Куба", "Камагуэй"))
        )

        assertEquals(null, KbFormatter.countryCities("Исландия", emptyList()))

        // Порог крупного города — 300 000 жителей.
        assertEquals(300_000, com.bratai.assistant.kb.FactsBase.MIN_CITY_POPULATION)
    }
}
