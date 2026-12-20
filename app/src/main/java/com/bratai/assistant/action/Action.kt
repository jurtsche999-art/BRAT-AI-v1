package com.bratai.assistant.action

import com.bratai.assistant.AppTarget
import com.bratai.assistant.MusicAction

// Единый контракт выполнения: действие → исполнитель → результат.
// Действие описывает ЧТО сделать, исполнитель — КАК. Добавление новой
// команды = новый исполнитель в реестре, без правок в MainActivity.

sealed class Action {

    data class OpenApp(
        val target: AppTarget
    ) : Action()

    data class Music(
        val action: MusicAction,
        val steps: Int = 2
    ) : Action()

    object ListenToMusic : Action()

    object TellTime : Action()

    data class TellDateTime(
        val kind: com.bratai.assistant.TimeKind
    ) : Action()

    data class SayText(
        val text: String,
        val openClock: Boolean = false
    ) : Action()

    object SayVolume : Action()

    data class Flashlight(
        val on: Boolean
    ) : Action()

    object Camera : Action()

    object Gallery : Action()

    object OpenCallLog : Action()

    data class WebSearch(
        val query: String
    ) : Action()

    object RepeatPrevious : Action()

    data class Clarify(
        val question: String
    ) : Action()

    data class Unknown(
        val raw: String
    ) : Action()

    data class SetAlarm(
        val hour: Int,
        val minute: Int
    ) : Action()

    data class SetTimer(
        val seconds: Long
    ) : Action()

    // Прочитать уведомления: без фильтра или по приложению.
    data class ReadNotifications(
        val appFilter: String? = null
    ) : Action()

    object SummarizeUnread : Action()

    // Открыть ЛЮБОЕ приложение по названию (универсальный лаунчер).
    data class OpenAnyApp(
        val query: String
    ) : Action()
}

data class ExecutionResult(
    val spoken: String,
    val status: String,
    val handled: Boolean,
    val executorId: String? = null
) {
    companion object {
        val NOT_HANDLED = ExecutionResult(
            spoken = "",
            status = "",
            handled = false
        )
    }
}

interface ActionExecutor {
    val id: String
    fun canExecute(action: Action): Boolean
    fun execute(action: Action): ExecutionResult
}
