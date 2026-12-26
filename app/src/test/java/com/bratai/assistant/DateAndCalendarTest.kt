package com.bratai.assistant

import com.bratai.assistant.action.Action
import com.bratai.assistant.TimeKind
import com.bratai.assistant.action.TimeExecutor
import com.bratai.assistant.llm.SystemPrompt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

// Регрессия на скриншот 26.12.26: на вопрос «посмотри какое сегодня число»
// помощник ответил «17 октября 2023 года» (дата из обученной модели).
// Здесь три проверки: словарь понимает такие фразы, исполнитель времени
// добавляет год, а модель получает настоящую дату в системном промпте.
class DateAndCalendarTest {

    private val probe = liveDictionary()

    private fun assetFile(name: String): File {
        val candidates = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name"))
        return candidates.firstOrNull { it.isFile } ?: error("нет $name")
    }

    private fun liveDictionary(): DictionaryParser {

        val items = JsonCodec.parseArray(assetFile("commands.json").readText())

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

    @After
    fun restorePrompt() {
        SystemPrompt.todayProvider = { SystemPrompt.defaultToday() }
    }

    @Test
    fun spokenDatePhrasesReachDateCommand() {

        val phrases = listOf(
            "посмотри какое сегодня число",
            "скажи сегодняшнее число",
            "сегодняшнее число",
            "какое число сегодня",
            "какая сегодня дата",
            "какое сегодня число на календаре"
        )

        phrases.forEach { phrase ->
            val command = probe.resolve(phrase)
            assertTrue(
                "«$phrase» должно давать «сказать дату», а не уходить в модель",
                command is AssistantCommand.TellDateTime &&
                    command.kind == TimeKind.DATE
            )
        }
    }

    @Test
    fun calendarAppStillOpens() {

        val command = probe.resolve("календарь открой")

        assertTrue(
            "«календарь открой» должно открывать приложение",
            command is AssistantCommand.OpenAnyApp && command.appName == "календарь"
        )
    }

    @Test
    fun dateAnswerIncludesYear() {

        val executor = TimeExecutor(
            { LocalTime.of(13, 49) },
            { LocalDate.of(2026, 12, 26) }
        )

        val result = executor.execute(
            Action.TellDateTime(TimeKind.DATE)
        )

        assertEquals("Сегодня 26 декабря 2026 года", result.spoken)
    }

    @Test
    fun systemPromptCarriesRealToday() {

        SystemPrompt.todayProvider = { "26 декабря 2026 года, суббота, 13:49" }

        val prompt = SystemPrompt.build("какое сегодня число")

        assertTrue(prompt.contains("Сегодня 26 декабря 2026 года, суббота, 13:49."))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))

        // Текст вопроса не подменяется.
        assertTrue(prompt.contains("какое сегодня число"))
    }

    @Test
    fun defaultTodayIsHumanReadable() {

        val today = SystemPrompt.defaultToday()

        assertFalse(today.isEmpty())
        assertTrue("должен быть год", today.contains("года"))

        // Не дата из обучающих данных модели.
        assertFalse(today.startsWith("17 октября 2023"))
    }
}