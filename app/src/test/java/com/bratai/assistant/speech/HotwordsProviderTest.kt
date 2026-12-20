package com.bratai.assistant.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Hotwords для Sherpa: чистка, дедупликация, лимит, boost, только кириллица.
class HotwordsProviderTest {

    private fun hotwordsFile(): File? {

        val candidates = listOf(
            File("src/main/assets/hotwords.txt"),
            File("app/src/main/assets/hotwords.txt")
        )

        return candidates.firstOrNull { it.isFile }
    }

    private fun assetLines(): List<String> {
        val file = hotwordsFile()
        assertNotNull("hotwords.txt не найден — сгенерируй tools/gen_hotwords.py", file)
        return file!!.readLines().filter { it.isNotBlank() }
    }

    @Test
    fun hotwordsFileExistsAndFitsLimit() {

        val lines = assetLines()

        assertTrue("hotwords не должны быть пустыми", lines.isNotEmpty())
        assertTrue(
            "не больше " + HotwordsProvider.MAX_LINES + " строк",
            lines.size <= HotwordsProvider.MAX_LINES
        )
    }

    @Test
    fun noDuplicatesInFile() {

        val lines = assetLines()

        assertEquals(
            "дубликаты в hotwords.txt",
            lines.size,
            lines.toSet().size
        )
    }

    @Test
    fun cyrillicOnlyWithoutLatinOrDigits() {

        assetLines().forEach { line ->

            val phrase = HotwordsProvider.phraseOnly(line)

            assertTrue("латиница или цифры: $line", HotwordsProvider.isCyrillicOnly(phrase))
        }
    }

    @Test
    fun phrasesFromDictionaryArePresent() {

        val phrases = assetLines().map { HotwordsProvider.phraseOnly(it) }

        listOf(
            "который час",
            "сколько время",
            "включи фонарик",
            "открой ютуб",
            "громкость на максимум"
        ).forEach { phrase ->
            assertTrue("нет фразы из словаря: $phrase", phrases.contains(phrase))
        }
    }

    @Test
    fun flashlightHasBoost() {

        val lines = assetLines()

        assertTrue("фонарик должен идти с boost", lines.contains("фонарик:2.0"))

        val parsed = HotwordsProvider.parse("фонарик:2.0\n")
        assertEquals(listOf("фонарик:2.0"), parsed)
        assertEquals(2.0f, HotwordsProvider.parseLine("фонарик:2.0")!!.second, 0.001f)
    }

    @Test
    fun parseCleansAndDeduplicates() {

        val text = """
            # комментарий
            Фонарик включи
            фонарик включи
            latin phrase
            max
            очень длинная фраза которую движку давать не стоит совсем
            который час:2.0
        """.trimIndent()

        val lines = HotwordsProvider.parse(text)

        assertEquals(listOf("фонарик включи", "который час:2.0"), lines)
    }

    @Test
    fun buildAppliesBoostAndLimit() {

        val letters = "абвгдежзиклмнопрстуфхцчшщыэюя"

        fun word(number: Int): String {

            var value = number
            val builder = StringBuilder()

            while (value > 0) {
                builder.append(letters[value % letters.length])
                value /= letters.length
            }

            return builder.toString()
        }

        val phrases = listOf("фонарик") + (1..600).map { "тест " + word(it) }
        val lines = HotwordsProvider.build(phrases, emptyList(), emptyList())

        assertTrue(lines.size <= HotwordsProvider.MAX_LINES)
        assertTrue(lines.contains("фонарик:2.0"))
    }

    @Test
    fun normalizeStripsPunctuationAndYo() {

        assertEquals("еще разок", HotwordsProvider.normalize("Ещё, разок!"))
        assertEquals("который час", HotwordsProvider.normalize("  который   час  "))
        assertFalse(HotwordsProvider.isCyrillicOnly("открой youtube"))
        assertTrue(HotwordsProvider.isCyrillicOnly("открой ютуб"))
    }

    @Test
    fun textIsReadyForEngine() {

        val text = HotwordsProvider.text(listOf("который час", "фонарик:2.0"))

        assertEquals("который час\nфонарик:2.0\n", text)
    }
}