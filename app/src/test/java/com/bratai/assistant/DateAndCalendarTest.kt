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
import java.time.LocalDate
import java.time.LocalTime

// Регрессия на скриншот 26.12.26: на вопрос «посмотри какое сегодня число»
// помощник ответил «17 октября 2023 года» (дата из обученной модели).
// Здесь три проверки: словарь понимает такие фразы, исполнитель времени
// добавляет год, а модель получает настоящую дату в системном промпте.
class DateAndCalendarTest {

    // Словарь на минимальном наборе: тест не зависит от файлов assets
    // и окружающего окружения (на CI чтение файла давало другой результат).
    private val dictionary = DictionaryParser(
        listOf(
            DictionaryParser.Entry(
                "время и дата",
                listOf(
                    "число какое", "какое сегодня число", "посмотри какое сегодня число",
                    "скажи сегодняшнее число", "сегодняшнее число", "какое число сегодня",
                    "какая сегодня дата", "какое сегодня число на календаре"
                ),
                "сказать дату"
            ),
            DictionaryParser.Entry(
                "приложения",
                listOf("календарь открой"),
                "открыть календарь"
            )
        )
    )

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
            val command = dictionary.resolve(phrase)
            assertTrue(
                "«$phrase» должно давать «сказать дату», а не уходить в модель",
                command is AssistantCommand.TellDateTime &&
                    command.kind == TimeKind.DATE
            )
        }
    }

    @Test
    fun calendarAppStillOpens() {

        val command = dictionary.resolve("календарь открой")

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