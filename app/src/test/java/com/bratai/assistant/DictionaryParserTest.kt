package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Словарь: каждая фраза мапится в действие; спот-тесты на живые фразы.
class DictionaryParserTest {

    private val parser = DictionaryParser(
        listOf(
            DictionaryParser.Entry(
                "время и дата",
                listOf("который час", "сколько времени", "время"),
                "сказать время"
            ),
            DictionaryParser.Entry(
                "время и дата",
                listOf("какое сегодня число", "какой сегодня день", "какой месяц сейчас"),
                "сказать дату"
            ),
            DictionaryParser.Entry(
                "время и дата",
                listOf("день недели какой"),
                "сказать день недели"
            ),
            DictionaryParser.Entry(
                "музыка и звук",
                listOf("громче", "сделай погромче", "тише"),
                "увеличить громкость"
            ),
            DictionaryParser.Entry(
                "музыка и звук",
                listOf("громкость на максимум"),
                "громкость на максимум"
            ),
            DictionaryParser.Entry(
                "уведомления",
                listOf("что пишут в телеграме", "что мне пришло"),
                "показать уведомления telegram"
            ),
            DictionaryParser.Entry(
                "звонки и сообщения",
                listOf("кто звонил", "открыть журнал звонков"),
                "открыть журнал звонков"
            ),
            DictionaryParser.Entry(
                "приложения",
                listOf("открой ютуб"),
                "открыть youtube"
            ),
            DictionaryParser.Entry(
                "приложения",
                listOf("открыть камеру"),
                "открыть камеру"
            ),
            DictionaryParser.Entry(
                "приложения",
                listOf("открыть галерею"),
                "открыть галерею"
            ),
            DictionaryParser.Entry(
                "не умею",
                listOf("сосчитай до ста"),
                "честно: так не умею"
            ),
            DictionaryParser.Entry(
                "бытовые вопросы к помощнику",
                listOf("включи свет"),
                "честно: не управляю светом"
            )
        )
    )

    @Test
    fun everyPhraseResolvesToSomething() {

        // Каждая фраза словаря либо мапится, либо честно уходит дальше
        // (память/будильник/банк). Здесь проверяем мапящиеся.
        assertNotNull(parser.resolve("который час"))
        assertNotNull(parser.resolve("какое сегодня число"))
        assertNotNull(parser.resolve("кто звонил"))
        assertNotNull(parser.resolve("открой ютуб"))
    }

    @Test
    fun timeAction() {

        val command = parser.resolve("который час")

        assertTrue(command is AssistantCommand.TellDateTime)
        assertEquals(
            TimeKind.TIME,
            (command as AssistantCommand.TellDateTime).kind
        )
    }

    @Test
    fun dayAction() {

        val command = parser.resolve("день недели какой")

        assertEquals(
            TimeKind.DAY,
            (command as AssistantCommand.TellDateTime).kind
        )
    }

    @Test
    fun volumeFromDictionary() {

        val louder = parser.resolve("сделай погромче")

        assertTrue(louder is AssistantCommand.MusicControl)
        assertEquals(MusicAction.LOUDER, (louder as AssistantCommand.MusicControl).action)

        val max = parser.resolve("громкость на максимум")

        assertEquals(MusicAction.LOUDER_BY, (max as AssistantCommand.MusicControl).action)
    }

    @Test
    fun notificationsFromDictionary() {

        val command = parser.resolve("что пишут в телеграме")

        assertTrue(command is AssistantCommand.ReadNotifications)
        assertEquals("telegram", (command as AssistantCommand.ReadNotifications).appFilter)
    }

    @Test
    fun callLogOpensSystemLog() {

        val command = parser.resolve("кто звонил")

        assertEquals(AssistantCommand.OpenCallLog, command)
    }

    @Test
    fun honestAnswerStrippedPrefix() {

        val command = parser.resolve("сосчитай до ста")

        assertTrue(command is AssistantCommand.SayText)
        assertTrue(
            (command as AssistantCommand.SayText).text.startsWith("так не умею")
        )
    }

    @Test
    fun cameraAndGalleryAreSystemIntents() {

        assertEquals(AssistantCommand.Camera, parser.resolve("открыть камеру"))
        assertEquals(AssistantCommand.Gallery, parser.resolve("открыть галерею"))
    }

    @Test
    fun appSectionFallsBackToLauncherWhenUnknown() {

        // «Открой X» без известного имени — в лаунчер через старый парсер.
        assertNull(parser.resolve("открой что-то новенькое"))
    }

    @Test
    fun fillersAndBrotherStripped() {

        val command = parser.resolve("брат ну слушай который час")

        assertNotNull(command)
        assertTrue(command is AssistantCommand.TellDateTime)
    }

    @Test
    fun brotherInsidePhraseNotStripped() {

        // «брат» в середине не режется: фраза не найдётся в словаре.
        assertNull(parser.resolve("мой брат который час поменял"))
    }
}