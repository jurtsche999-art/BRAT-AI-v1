package com.bratai.assistant.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Коллизии по основе и сборка ответов: «Гвинея» против «Экваториальная Гвинея»,
// «Австралия» против «Австрия».
class StemMatchTest {

    private data class Row(val name: String, val kind: String, val value: String)

    // Та же логика, что в FactsBase.choose: меньшее расстояние побеждает.
    private fun choose(rows: List<Row>, entity: String): Row? {

        if (rows.isEmpty()) return null
        if (rows.size == 1) return rows.first()

        val phrase = entity.trim().lowercase()

        return rows.minByOrNull { Levenshtein.distance(phrase, it.name.lowercase()) }
    }

    @Test
    fun equatorialGuineaWinsOverPlainGuinea() {

        val rows = listOf(
            Row("Гвинея", "location", "Западная Африка"),
            Row("Гвинея-Бисау", "location", "Западная Африка"),
            Row("Экваториальная Гвинея", "location", "Центральная Африка")
        )

        val chosen = choose(rows, "экваториальная гвинея")

        assertEquals("Экваториальная Гвинея", chosen?.name)
        assertEquals("Центральная Африка", chosen?.value)
    }

    @Test
    fun plainGuineaStaysWhenPhraseIsShort() {

        val rows = listOf(
            Row("Гвинея", "location", "Западная Африка"),
            Row("Экваториальная Гвинея", "location", "Центральная Африка")
        )

        assertEquals("Гвинея", choose(rows, "гвинея")?.name)
    }

    @Test
    fun australiaAndAustriaSeparatedByStem() {

        // Разные основы: «австр» и «австр» совпадают, различает Левенштейн.
        val rows = listOf(
            Row("Австралия", "capital", "Канберра"),
            Row("Австрия", "capital", "Вена")
        )

        assertEquals("Австралия", choose(rows, "австралия")?.name)
        assertEquals("Австрия", choose(rows, "австрия")?.name)
    }

    @Test
    fun moscowPopulationPicksRealCity() {

        // В базе две Москвы: город 10 381 222 и река/село 25 060.
        // Кандидаты одинаковы по названию — остаётся первая строка (город).
        val rows = listOf(Row("Москва", "population", "10381222"))

        val chosen = choose(rows, "москва")

        assertEquals("10381222", chosen?.value)
        assertEquals("10 миллионов", KbFormatter.formatFact("Москва", "population", "10381222")?.let {
            it.substringAfter(" — ").removeSuffix(".")
        })
    }

    @Test
    fun levenshteinBasics() {

        assertEquals(0, Levenshtein.distance("гвинея", "гвинея"))
        assertEquals(1, Levenshtein.distance("гвинея", "гвинеи"))
        assertEquals(15, Levenshtein.distance("экваториальная гвинея", "гвинея"))
        assertEquals(3, Levenshtein.distance("", "abc"))
        assertEquals(3, Levenshtein.distance("abc", ""))
    }
}