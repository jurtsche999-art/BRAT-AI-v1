
package com.bratai.assistant

import com.bratai.assistant.action.Action

object CommandDispatcher {

    // Маппинг команды в действие для реестра исполнителей.
    // MainActivity остаётся без знаний о реестре — только вызов.
    fun toAction(command: AssistantCommand): Action {

        return when (command) {

            is AssistantCommand.OpenApp -> Action.OpenApp(
                targetFor(command.packages)
            )

            is AssistantCommand.MusicControl ->
                Action.Music(command.action, command.steps)

            AssistantCommand.ListenToMusic -> Action.ListenToMusic

            is AssistantCommand.Clarify -> Action.Clarify(command.question)

            AssistantCommand.TellTime -> Action.TellTime

            is AssistantCommand.TellDateTime -> Action.TellDateTime(command.kind)

            is AssistantCommand.SayText -> Action.SayText(command.text, command.openClock)

            AssistantCommand.SayVolume -> Action.SayVolume

            is AssistantCommand.Flashlight -> Action.Flashlight(command.on)

            AssistantCommand.Camera -> Action.Camera

            AssistantCommand.Gallery -> Action.Gallery

            AssistantCommand.OpenCallLog -> Action.OpenCallLog

            is AssistantCommand.WebSearch -> Action.WebSearch(command.query)

            AssistantCommand.RepeatPrevious -> Action.RepeatPrevious

            is AssistantCommand.Unknown -> Action.Unknown(command.original)

            is AssistantCommand.SetAlarm -> Action.SetAlarm(command.hour, command.minute)

            is AssistantCommand.SetTimer -> Action.SetTimer(command.seconds)

            is AssistantCommand.ReadNotifications ->
                Action.ReadNotifications(command.appFilter)

            AssistantCommand.SummarizeUnread -> Action.SummarizeUnread

            is AssistantCommand.OpenAnyApp ->
                Action.OpenAnyApp(command.appName)
        }
    }

    private fun targetFor(packages: List<String>): AppTarget {

        return when (packages.firstOrNull()) {

            "com.spotify.music" -> AppTarget.SPOTIFY

            "com.zhiliaoapp.musically" -> AppTarget.TIKTOK

            else -> AppTarget.TELEGRAM
        }
    }

    fun dispatch(phrase: String): AssistantCommand {
        return dispatchDetailed(phrase).command
    }

    // Разбор с деталями для журнала понимания: команда, уверенность
    // и тип того, что понял.
    class DispatchDetailed(
        val command: AssistantCommand,
        val confidence: ConfidenceLevel,
        val resolved: String
    )

    // Порядок разбора живёт в PriorityRouter — единая точка истины.
    fun dispatchDetailed(
        phrase: String,
        dictionary: DictionaryParser? = null
    ): DispatchDetailed {
        return PriorityRouter.resolve(phrase, dictionary)
    }
}
