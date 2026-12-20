package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Регрессия к правкам багов 20.12: фонарик вкл/выкл, напоминания, отключение будильника.
class Bugfixes2012Test {

    private val dictionary = DictionaryParser(
        listOf(
            DictionaryParser.Entry(
                "приложения",
                listOf("включи фонарик", "фонарик включи"),
                "включить фонарик"
            ),
            DictionaryParser.Entry(
                "приложения",
                listOf("выключи фонарик", "фонарик выключи", "погаси фонарик"),
                "выключить фонарик"
            ),
            DictionaryParser.Entry(
                "будильник и напоминания",
                listOf("напомни в шесть про лекарства"),
                "напомнить в 6:00"
            ),
            DictionaryParser.Entry(
                "будильник и напоминания",
                listOf("поставь будильник на семь"),
                "создать будильник на 7:00"
            ),
            DictionaryParser.Entry(
                "будильник и напоминания",
                listOf("убери будильник на шесть"),
                "отключить будильник на 6:00"
            )
        )
    )

    @Test
    fun flashlightOn() {

        val command = dictionary.resolve("включи фонарик")

        assertTrue(command is AssistantCommand.Flashlight)
        assertEquals(true, (command as AssistantCommand.Flashlight).on)
    }

    @Test
    fun flashlightOff() {

        val command = dictionary.resolve("выключи фонарик")

        assertTrue(command is AssistantCommand.Flashlight)
        assertEquals(false, (command as AssistantCommand.Flashlight).on)
    }

    @Test
    fun flashlightOffByPhraseOrder() {

        // «фонарик выключи» — тоже выключение.
        val command = dictionary.resolve("фонарик выключи")

        assertTrue(command is AssistantCommand.Flashlight)
        assertEquals(false, (command as AssistantCommand.Flashlight).on)
    }

    @Test
    fun flashlightDim() {

        val command = dictionary.resolve("погаси фонарик")

        assertTrue(command is AssistantCommand.Flashlight)
        assertEquals(false, (command as AssistantCommand.Flashlight).on)
    }

    @Test
    fun reminderIsTimerNotAlarm() {

        // «напомни в шесть» — таймер до нужного времени, не будильник.
        val command = dictionary.resolve("напомни в шесть про лекарства")

        assertTrue(command is AssistantCommand.SetTimer)
        assertTrue((command as AssistantCommand.SetTimer).seconds >= 60L)
    }

    @Test
    fun alarmStaysAlarm() {

        val command = dictionary.resolve("поставь будильник на семь")

        assertTrue(command is AssistantCommand.SetAlarm)
    }

    @Test
    fun disableAlarmOpensClock() {

        val command = dictionary.resolve("убери будильник на шесть")

        assertTrue(command is AssistantCommand.SayText)

        val say = command as AssistantCommand.SayText

        assertTrue(say.openClock)
        assertTrue(say.text.contains("6:00"))
    }
}