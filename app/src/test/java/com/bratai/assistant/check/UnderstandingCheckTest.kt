package com.bratai.assistant.check

import com.bratai.assistant.DictionaryParser
import com.bratai.assistant.JsonCodec
import com.bratai.assistant.phrases.PhraseBank
import com.bratai.assistant.query.QuestionClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Проверка понимания: список 30 фраз, подсчёт сводки, сравнение «услышано/понято».
class UnderstandingCheckTest {

    private fun assetsDir(): File {

        val candidates = listOf(File("src/main/assets"), File("app/src/main/assets"))
        val dir = candidates.firstOrNull { it.isDirectory }

        assertNotNull("не нашёл папку assets", dir)

        return dir!!
    }

    private fun dictionary(): DictionaryParser {

        val items = JsonCodec.parseArray(File(assetsDir(), "commands.json").readText())

        return DictionaryParser(
            items.map { item ->
                DictionaryParser.Entry(
                    section = JsonCodec.string(item, "section"),
                    phrases = (item["phrases"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                    action = JsonCodec.string(item, "action")
                )
            }
        )
    }

    private fun prepareClassifier() {

        val words = JsonCodec.parseObject(File(assetsDir(), "classifier_words.json").readText())

        QuestionClassifier.commandVerbs =
            (words["command_verbs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        QuestionClassifier.commandNouns =
            (words["command_nouns"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        QuestionClassifier.questionWords =
            (words["question_words"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
    }

    private fun qaQuestions(): List<String> =
        JsonCodec.parseArray(File(assetsDir(), "qa_seed.json").readText())
            .mapNotNull { it["question"] as? String }

    @Test
    fun referenceListHasExactlyThirtyPhrases() {

        assertEquals(30, UnderstandingCheck.PHRASES.size)

        val expected = listOf(
            "который час",
            "сколько время",
            "время сколько",
            "какое сегодня число",
            "какой сегодня день",
            "открой телеграм",
            "открой ютуб",
            "телегу открой",
            "открой приложение ватсап",
            "запусти спотифай",
            "включи музыку",
            "пауза",
            "следующий трек",
            "громче",
            "тише",
            "громкость на максимум",
            "включи фонарик",
            "выключи фонарик",
            "поставь будильник на семь",
            "заведи таймер на пять минут",
            "что мне пришло",
            "что пишут в телеграме",
            "что важного",
            "запомни, что у меня ключи в ящике",
            "где у меня ключи",
            "кто ты",
            "что ты умеешь",
            "как дела",
            "кто президент Франции",
            "открой поиск в интернете"
        )

        assertEquals(expected, UnderstandingCheck.PHRASES.map { it.phrase })

        UnderstandingCheck.PHRASES.forEach { reference ->
            assertTrue("пустое ожидание у ${reference.phrase}", reference.expectation.isNotBlank())
            assertTrue("пустой код у ${reference.phrase}", reference.kind.isNotBlank())
        }
    }

    @Test
    fun heardCorrectUsesNormalizationAndPhonetics() {

        assertTrue(UnderstandingCheck.heardCorrect("открой ютуб", "открой ютуб"))
        assertTrue(UnderstandingCheck.heardCorrect("открой ютуб", "Открой, ютуб!"))
        assertTrue(UnderstandingCheck.heardCorrect("включи фонарик", "включи фонарек"))
        assertFalse(UnderstandingCheck.heardCorrect("включи музыку", "включи мультики"))
        assertFalse(UnderstandingCheck.heardCorrect("который час", ""))
    }

    @Test
    fun summaryCountsHeardUnderstoodAndFalseStarts() {

        val session = UnderstandingCheck.Session(UnderstandingCheck.PHRASES)

        // 1: услышано и понято верно.
        session.add(
            UnderstandingCheck.PHRASES[0], 1, "который час",
            UnderstandingCheck.Understanding("TellDateTime:TIME", "сказать время"), 120
        )

        // 2: услышано верно, понято неверно — ложный запуск.
        session.add(
            UnderstandingCheck.PHRASES[1], 2, "сколько время",
            UnderstandingCheck.Understanding("MusicControl:PLAY", "включить музыку"), 200
        )

        // 3: услышано неверно, не понято вовсе — не ложный запуск.
        session.add(
            UnderstandingCheck.PHRASES[2], 3, "совсем другое",
            UnderstandingCheck.Understanding("Unknown", "не понято"), 300
        )

        val summary = session.summary()

        assertEquals(30, summary.total)
        assertEquals(2, summary.heardOk)
        assertEquals(1, summary.understoodOk)
        assertEquals(1, summary.falseStarts)
        assertEquals((120 + 200 + 300) / 3, summary.averageMs)

        assertTrue(summary.text().startsWith("Услышано верно: 2/30, понято верно: 1/30"))
    }

    @Test
    fun emptySessionHasZeroAverage() {

        val summary = UnderstandingCheck.Session(UnderstandingCheck.PHRASES).summary()

        assertEquals(0, summary.heardOk)
        assertEquals(0, summary.understoodOk)
        assertEquals(0L, summary.averageMs)
    }

    @Test
    fun understandMatchesExpectationsExceptKnownGap() {

        prepareClassifier()

        val dictionary = dictionary()
        val qa = qaQuestions()

        val mismatches = UnderstandingCheck.PHRASES.filter { reference ->
            UnderstandingCheck.understand(reference.phrase, dictionary, qa).kind != reference.kind
        }.map { it.phrase }

        // Известный пробел словаря: фразы «громкость на максимум» в commands.json нет
        // (есть только «звук на максимум»). Если пробел закрыли — уберите фразу отсюда.
        assertEquals(listOf("громкость на максимум"), mismatches)
    }

    @Test
    fun understandDescribesActionsInWords() {

        prepareClassifier()

        val dictionary = dictionary()

        assertEquals(
            "сказать время",
            UnderstandingCheck.understand("который час", dictionary).text
        )

        assertEquals(
            "включить фонарик",
            UnderstandingCheck.understand("включи фонарик", dictionary).text
        )

        assertEquals(
            "не понято",
            UnderstandingCheck.understand("фыва пролд", dictionary).text
        )
    }

    @Test
    fun phraseBankAnswerIsNotUnknown() {

        prepareClassifier()

        // «как дела» — живая реплика, а не «не понято».
        assertNotNull(PhraseBank.respond("как дела"))
        assertEquals("Phrase", UnderstandingCheck.understand("как дела", dictionary()).kind)
    }
}