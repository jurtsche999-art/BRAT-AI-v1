package com.bratai.assistant.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Сборка ответов из данных — чистая часть базы (SQLite проверяется на устройстве).
class KbFormatterTest {

    private val indonesia = CountryRow(
        name = "Индонезия", capital = "Джакарта",
        population = 267_663_435, area = 1_904_569.0,
        currency = "индонезийская рупия", iso2 = "ID"
    )

    private val china = CountryRow(
        name = "Китай", capital = "Пекин",
        population = 1_392_730_000, area = 9_706_961.0,
        currency = "юань", iso2 = "CN"
    )

    private val russia = CountryRow(
        name = "Россия", capital = "Москва",
        population = 144_478_050, area = 17_098_242.0,
        currency = "российский рубль", iso2 = "RU"
    )

    @Test
    fun capitalAnswer() {

        val text = KbFormatter.describe(indonesia, setOf(QueryTokens.FLAG_CAPITAL))

        assertEquals("Столица Индонезии — Джакарта. Население 268 миллионов.", text)
    }

    @Test
    fun populationAnswer() {

        val text = KbFormatter.describe(china, setOf(QueryTokens.FLAG_POPULATION))

        assertEquals("Население Китая — 1,4 миллиарда.", text)
    }

    @Test
    fun currencyAndAreaAnswers() {

        assertEquals(
            "Валюта Китая — юань.",
            KbFormatter.describe(china, setOf(QueryTokens.FLAG_CURRENCY))
        )

        assertEquals(
            "Площадь России — 17 миллионов квадратных километров.",
            KbFormatter.describe(russia, setOf(QueryTokens.FLAG_AREA))
        )
    }

    @Test
    fun summaryWithoutFlag() {

        val text = KbFormatter.describe(russia, emptySet())

        assertTrue(text!!.startsWith("Россия — столица Москва."))
        assertTrue(text.contains("Население"))
    }

    @Test
    fun cityInCountryAnswer() {

        val text = KbFormatter.describeCity(
            "Казань", russia, 1_243_500, setOf(QueryTokens.FLAG_WHERE)
        )

        assertEquals("Казань находится в России. Столица — Москва.", text)
    }

    @Test
    fun cityPopulationAnswer() {

        val text = KbFormatter.describeCity(
            "Москва", russia, 10_381_222, setOf(QueryTokens.FLAG_POPULATION)
        )

        assertEquals("Население Москва — 10 миллионов.", text)
    }

    @Test
    fun humanReadsRussiansNumbers() {

        assertEquals("10 миллионов", KbFormatter.human(10_381_222))
        assertEquals("1,4 миллиарда", KbFormatter.human(1_392_730_000))
        assertEquals("268 миллионов", KbFormatter.human(267_663_435))
        assertEquals("47 тысяч", KbFormatter.human(47_000))
        assertEquals("950", KbFormatter.human(950))
    }

    @Test
    fun missingFieldsGiveNoAnswer() {

        val empty = CountryRow("Зимбабве", null, null, null, null, "ZW")

        assertEquals(null, KbFormatter.describe(empty, setOf(QueryTokens.FLAG_CAPITAL)))
        assertEquals(null, KbFormatter.describe(empty, setOf(QueryTokens.FLAG_POPULATION)))
        assertEquals(null, KbFormatter.describe(empty, setOf(QueryTokens.FLAG_CURRENCY)))
    }
}