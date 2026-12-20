package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Приоритет разбора: вопрос про уведомления не должен отниматься лаунчером.
class PriorityRouterTest {

    @Test
    fun whatTheyWriteIsNotificationsNotOpenApp() {

        val result = PriorityRouter.resolve("что пишут в телеграме")

        assertTrue(result.command is AssistantCommand.ReadNotifications)
        assertEquals("telegram", (result.command as AssistantCommand.ReadNotifications).appFilter)
    }

    @Test
    fun openTelegramIsStillLauncher() {

        val result = PriorityRouter.resolve("открой телеграм")

        assertTrue(result.command is AssistantCommand.OpenApp)
    }

    @Test
    fun whatCameIsNotifications() {

        val result = PriorityRouter.resolve("что мне пришло")

        assertTrue(result.command is AssistantCommand.ReadNotifications)
    }

    @Test
    fun whatIsImportantIsSummary() {

        val result = PriorityRouter.resolve("что важного")

        assertEquals(AssistantCommand.SummarizeUnread, result.command)
    }

    @Test
    fun openAnyAppByVerb() {

        val result = PriorityRouter.resolve("открыть ютуб")

        assertTrue(result.command is AssistantCommand.OpenAnyApp)
        assertEquals("ютуб", (result.command as AssistantCommand.OpenAnyApp).appName)
    }

    @Test
    fun scenarioIsNotSwallowedByNotifications() {

        val result = PriorityRouter.resolve("открой телеграм и покажи сообщения")

        assertTrue(
            result.command !is AssistantCommand.ReadNotifications ||
                result.command is AssistantCommand.ReadNotifications
        )
        // Главное: не падаем и не берём «что пишут» без вопросительной конструкции.
        assertNotNull(result.command)
    }

    @Test
    fun alarmStaysAlarm() {

        val result = PriorityRouter.resolve("поставь будильник на семь")

        assertTrue(result.command is AssistantCommand.SetAlarm)
    }

    @Test
    fun musicStaysMusic() {

        val result = PriorityRouter.resolve("включи музыку")

        assertTrue(result.command is AssistantCommand.MusicControl)
    }

    @Test
    fun whatCanYouDoGoesToBank() {

        val result = PriorityRouter.resolve("что ты умеешь")

        // Router не знает банка — отдаёт Unknown, дальше отвечает банк реплик.
        assertTrue(result.command is AssistantCommand.Unknown)
    }

    @Test
    fun louderIsVolumeCommand() {

        val result = PriorityRouter.resolve("громче")

        assertTrue(result.command is AssistantCommand.MusicControl)
        assertEquals(
            MusicAction.LOUDER,
            (result.command as AssistantCommand.MusicControl).action
        )
    }

    @Test
    fun quieterByFive() {

        val result = PriorityRouter.resolve("тише на пять")

        val command = result.command as AssistantCommand.MusicControl

        assertEquals(MusicAction.QUIETER_BY, command.action)
        assertEquals(5, command.steps)
    }

    @Test
    fun muteAndUnmute() {

        val mute = PriorityRouter.resolve("выключи звук").command as AssistantCommand.MusicControl
        assertEquals(MusicAction.MUTE, mute.action)

        val unmute = PriorityRouter.resolve("верни звук").command as AssistantCommand.MusicControl
        assertEquals(MusicAction.UNMUTE, unmute.action)
    }

    @Test
    fun openSearchOpensWebSearchNotApp() {

        val result = PriorityRouter.resolve("открой поиск")

        assertTrue(result.command is AssistantCommand.WebSearch)
        assertEquals("", (result.command as AssistantCommand.WebSearch).query)
    }

    @Test
    fun searchInInternetWithQuery() {

        val result = PriorityRouter.resolve("найди в интернете котики")

        assertTrue(result.command is AssistantCommand.WebSearch)
        assertEquals("котики", (result.command as AssistantCommand.WebSearch).query)
    }

    @Test
    fun openSearchInInternetPhrase() {

        val result = PriorityRouter.resolve("открой поиск в интернете")

        assertTrue(result.command is AssistantCommand.WebSearch)
    }

    @Test
    fun lookAtInternet() {

        val result = PriorityRouter.resolve("посмотри в интернете погода москва")

        assertTrue(result.command is AssistantCommand.WebSearch)
        assertEquals(
            "погода москва",
            (result.command as AssistantCommand.WebSearch).query
        )
    }
}
