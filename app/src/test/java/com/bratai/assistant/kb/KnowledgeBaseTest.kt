package com.bratai.assistant.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// База знаний на JVM: чистая сборка ответов + разбор JSON модели-парсера.
// Сам SQLite-запрос идёт через Android SQLiteDatabase и проверяется на устройстве.
class KnowledgeBaseTest {

    private val indonesia = CountryRow(
        name = "Индонезия", capital = "Джакарта",
        population = 267_663_435, area = 1_904_569.0,
        currency = "индонезийская рупия", iso2 = "ID"
    )

    private val china = CountryRow(
        name = "Китай", capital = "Пекин",
        population = 1_392_730_000, area = 9_596_960.0,
        currency = "юань", iso2 = "CN"
    )

    @Test
    fun capitalAnswerIsBuiltFromData() {

        assertEquals(
            "Столица Индонезии — Джакарта. Население 268 миллионов.",
            KbFormatter.capital(indonesia)
        )
    }

    @Test
    fun populationIsHumanReadable() {

        assertEquals("1,4 миллиарда", KbFormatter.human(1_392_730_000))

        assertEquals(
            "Население Китая — 1,4 миллиарда.",
            KbFormatter.population(china)
        )
    }

    @Test
    fun cityCountryIsBuiltFromCityAndCountry() {

        assertEquals(
            "Казань находится в России. Столица — Москва.",
            KbFormatter.cityCountry(
                "Казань",
                CountryRow("Россия", "Москва", 146_000_000, null, "рубль", "RU")
            )
        )
    }

    @Test
    fun missingFieldsGiveNoAnswer() {

        val empty = CountryRow("Зимбабве", null, null, null, null, "ZW")

        assertEquals(null, KbFormatter.capital(empty))
        assertEquals(null, KbFormatter.population(empty))
        assertEquals(null, KbFormatter.currency(empty))
    }

    @Test
    fun parserReadsFactJson() {

        val raw = """{"kind":"fact","query":"столица","arg":"Индонезия"}"""

        val parsed = ParserResult.parse(raw)

        assertTrue(parsed is ParseResult.Fact)
        parsed as ParseResult.Fact
        assertEquals("столица", parsed.query)
        assertEquals("Индонезия", parsed.arg)
    }

    @Test
    fun parserReadsWebJsonInsideNoise() {

        // Маленькие модели любят добавить ```json и пояснения вокруг.
        val raw = "```json\n{\"kind\": \"web\", \"question\": \"погода в Казани завтра\"}\n```"

        val parsed = ParserResult.parse(raw)

        assertTrue(parsed is ParseResult.Web)
        parsed as ParseResult.Web
        assertEquals("погода в Казани завтра", parsed.question)
    }

    @Test
    fun parserRejectsUnknownQuery() {

        val raw = """{"kind":"fact","query":"погода","arg":"Казань"}"""

        assertEquals(ParseResult.None, ParserResult.parse(raw))
    }

    @Test
    fun parserNoneStaysNone() {

        assertEquals(ParseResult.None, ParserResult.parse("""{"kind":"none"}"""))
        assertEquals(ParseResult.None, ParserResult.parse("я не понял"))
        assertEquals(ParseResult.None, ParserResult.parse(""))
    }
}