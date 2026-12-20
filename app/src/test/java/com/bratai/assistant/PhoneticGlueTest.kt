package com.bratai.assistant

import com.bratai.assistant.action.AppMatcher
import com.bratai.assistant.matching.AppIndex
import com.bratai.assistant.matching.PhoneticMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Сращивание фонетики со старым путём: порядок проходов и приоритет синонима.
class PhoneticGlueTest {

    // Словарь фраз, ровно тот порядок проходов, о котором просил промт:
    // точный → sortKey → фонетика (0.85).
    private val dictionary = DictionaryParser(
        listOf(
            DictionaryParser.Entry(
                "приложения",
                listOf("фонарик включи", "включи фонарик"),
                "включить фонарик"
            ),
            DictionaryParser.Entry(
                "приложения",
                listOf("открой ютуб", "открой телегу"),
                "открыть youtube"
            ),
            DictionaryParser.Entry(
                "музыка и звук",
                listOf("включи музыку", "музыку давай"),
                "запустить музыку"
            )
        )
    )

    private fun dictionaryFromAssets(): DictionaryParser {

        val candidates = listOf(
            File("src/main/assets/commands.json"),
            File("app/src/main/assets/commands.json")
        )

        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("commands.json не найден", file)

        val items = JsonCodec.parseArray(file!!.readText())

        val entries = items.map { item ->
            DictionaryParser.Entry(
                section = JsonCodec.string(item, "section"),
                phrases = (item["phrases"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                action = JsonCodec.string(item, "action")
            )
        }

        return DictionaryParser(entries)
    }

    @Test
    fun fonarFindsFlashlightInDictionary() {

        val flash = dictionary.resolve("фонарь включи")

        assertTrue(
            "«фонарь включи» должно находить действие с фонариком через фонетику",
            flash is AssistantCommand.Flashlight && flash.on
        )
    }

    @Test
    fun exactPhraseStillWinsOverPhonetics() {

        // Точное совпадение не должно уехать в фонетический проход.
        val command = dictionary.resolve("включи музыку")

        assertTrue(command is AssistantCommand.ListenToMusic)
    }

    @Test
    fun musicAndCartoonsDoNotMerge() {

        assertNull(
            "«включи мультики» — не музыка",
            dictionary.resolve("включи мультики")
        )
    }

    @Test
    fun dictionaryFromAssetsHasFlashlight() {

        val flash = dictionaryFromAssets().resolve("фонарь включи")

        assertTrue("в реальном словаре фонарь тоже должен находиться", flash is AssistantCommand.Flashlight)
    }

    @Test
    fun appMatcherPhoneticAfterExact() {

        val apps = listOf(
            "YouTube" to "com.google.android.youtube",
            "Telegram" to "org.telegram.messenger",
            "MAX" to "ru.oneme.app",
            "Максидом" to "ru.maxidom.app"
        )

        // Точное название — как раньше.
        assertEquals("com.google.android.youtube", AppMatcher.bestMatch("youtube", apps)?.second)

        // Ошибка распознавания — подхватывает фонетика.
        assertEquals("org.telegram.messenger", AppMatcher.bestMatch("телегам", apps)?.second)
        assertEquals("ru.oneme.app", AppMatcher.bestMatch("макс", apps)?.second)
    }

    @Test
    fun aliasBeatsPhonetics() {

        val index = AppIndex(null)

        index.refreshNow(
            listOf(
                AppIndex.App("MAX", "ru.oneme.app", "app"),
                AppIndex.App("Максидом", "ru.maxidom.app", "maxidom")
            ),
            mapOf("макс" to "MAX")
        )

        assertEquals("ru.oneme.app", index.find("макс")?.packageName)
    }

    @Test
    fun thresholdsAreFromPrompt() {

        assertEquals(0.75, PhoneticMatcher.APP_THRESHOLD, 0.0001)
        assertEquals(0.85, PhoneticMatcher.PHRASE_THRESHOLD, 0.0001)
    }
}