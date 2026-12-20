package com.bratai.assistant

import java.util.Locale

enum class MusicAction {
    PLAY,
    PAUSE,
    RESUME,
    NEXT,
    PREVIOUS,
    STOP,
    LOUDER,
    QUIETER,
    LOUDER_BY,
    QUIETER_BY,
    MUTE,
    UNMUTE
}

enum class TimeKind {
    TIME, DATE, DAY, MONTH
}

sealed class AssistantCommand {

    data class OpenApp(
        val packages: List<String>,
        val appName: String
    ) : AssistantCommand()

    data class MusicControl(
        val action: MusicAction,
        val steps: Int = 2
    ) : AssistantCommand()

    object ListenToMusic : AssistantCommand()

    data class Clarify(
        val question: String
    ) : AssistantCommand()

    object TellTime : AssistantCommand()

    data class TellDateTime(
        val kind: TimeKind
    ) : AssistantCommand()

    data class SayText(
        val text: String,
        val openClock: Boolean = false
    ) : AssistantCommand()

    object SayVolume : AssistantCommand()

    data class Flashlight(
        val on: Boolean
    ) : AssistantCommand()

    object Camera : AssistantCommand()

    object Gallery : AssistantCommand()

    object OpenCallLog : AssistantCommand()

    data class WebSearch(
        val query: String
    ) : AssistantCommand()

    object RepeatPrevious : AssistantCommand()

    data class Unknown(
        val original: String
    ) : AssistantCommand()

    data class SetAlarm(
        val hour: Int,
        val minute: Int
    ) : AssistantCommand()

    data class SetTimer(
        val seconds: Long
    ) : AssistantCommand()

    data class ReadNotifications(
        val appFilter: String? = null
    ) : AssistantCommand()

    object SummarizeUnread : AssistantCommand()

    data class OpenAnyApp(
        val appName: String
    ) : AssistantCommand()
}

object CommandParser {

    fun parse(phrase: String): AssistantCommand {

        val command = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val hasMediaObject = containsAny(
            command,
            listOf(
                "трек",
                "песн",
                "музык",
                "воспроизвед",
                "композици"
            )
        )

        val hasSwitchAction = containsAny(
            command,
            listOf(
                "переключи",
                "переключить",
                "пропусти",
                "скипни"
            )
        )

        val hasNextDirection = containsAny(
            command,
            listOf(
                "следующ",
                "вперед",
                "дальше"
            )
        )

        val hasPreviousDirection = containsAny(
            command,
            listOf(
                "предыдущ",
                "прошл",
                "назад"
            )
        )

        val hasStopAction = containsAny(
            command,
            listOf(
                "выключи",
                "выключить",
                "останови",
                "остановить",
                "хватит"
            )
        )

        val hasNegativeDesire = containsAny(
            command,
            listOf(
                "не хочу",
                "не хочется",
                "не желаю",
                "надоело"
            )
        )

        val hasPauseAction = containsAny(
            command,
            listOf(
                "поставь",
                "приостанови"
            )
        )

        val hasPlayAction = containsAny(
            command,
            listOf(
                "включи",
                "запусти",
                "играй",
                "воспроизведи"
            )
        )

        val hasResumeAction = containsAny(
            command,
            listOf(
                "продолжи",
                "возобнови"
            )
        )

        return when {

            // Громкость — до музыкальных действий: «тише» не должно
            // превращаться в «выключи» или попадать в банк реплик.
            parseVolume(command) != null -> parseVolume(command)!!


            containsAny(
                command,
                listOf(
                    "telegram",
                    "телеграм",
                    "телеграмм",
                    "телегу",
                    "телега",
                    "телег"
                )
            ) -> AssistantCommand.OpenApp(
                listOf(
                    "org.telegram.messenger",
                    "org.thunderdog.challegram"
                ),
                "Telegram"
            )

            containsAny(
                command,
                listOf(
                    "spotify",
                    "спотифай",
                    "спотиф",
                    "споти фай",
                    "споти"
                )
            ) -> AssistantCommand.OpenApp(
                listOf("com.spotify.music"),
                "Spotify"
            )

            containsAny(
                command,
                listOf(
                    "tiktok",
                    "tik tok",
                    "тикток",
                    "тик ток"
                )
            ) -> AssistantCommand.OpenApp(
                listOf("com.zhiliaoapp.musically"),
                "TikTok"
            )

            (
                (hasStopAction || hasNegativeDesire) &&
                hasMediaObject
            ) || command == "хватит музыки" ->
                AssistantCommand.MusicControl(
                    MusicAction.STOP
                )

            hasPreviousDirection &&
            (hasMediaObject || hasSwitchAction) ->
                AssistantCommand.MusicControl(
                    MusicAction.PREVIOUS
                )

            hasNextDirection &&
            (hasMediaObject || hasSwitchAction) ->
                AssistantCommand.MusicControl(
                    MusicAction.NEXT
                )

            hasSwitchAction && hasMediaObject ->
                AssistantCommand.MusicControl(
                    MusicAction.NEXT
                )

            hasPlayAction && command.contains("на паузу") ->
                AssistantCommand.Clarify(
                    "Ты хочешь включить музыку или поставить её на паузу?"
                )

            command == "пауза" ||
            command == "поставь на паузу" ||
            ((hasPauseAction || command.contains("на паузу")) &&
                (hasMediaObject || command.contains("на паузу"))) ->
                AssistantCommand.MusicControl(
                    MusicAction.PAUSE
                )

            hasResumeAction && hasMediaObject ->
                AssistantCommand.MusicControl(
                    MusicAction.RESUME
                )

            hasPlayAction && hasMediaObject ->
                AssistantCommand.MusicControl(
                    MusicAction.PLAY
                )

            containsAny(
                command,
                listOf(
                    "который час",
                    "сколько времени",
                    "скажи время"
                )
            ) -> AssistantCommand.TellTime

            command == "повтори" ||
            command == "повтори последнюю фразу" ->
                AssistantCommand.RepeatPrevious

            // Универсальный лаунчер: «открой/открыть/запусти/запустить <что угодно>».
            // Распознавание часто возвращает инфинитив — понимаем оба вида.
            // Ставится ПОСЛЕ всех известных команд, чтобы не перехватывать их.
            (
                command.startsWith("открой ") ||
                command.startsWith("открыть ") ||
                command.startsWith("запусти ") ||
                command.startsWith("запустить ")
            ) && command.length > 8 ->
                AssistantCommand.OpenAnyApp(
                    command.substringAfter(" ").trim()
                )

            else -> AssistantCommand.Unknown(phrase)
        }
    }

    // Громкость: «громче», «тише», «громче на пять», «выключи звук».
    // Возвращает null, если фраза не про громкость.
    private fun parseVolume(command: String): AssistantCommand? {

        val numberWords = mapOf(
            "один" to 1, "два" to 2, "три" to 3, "четыре" to 4, "пять" to 5,
            "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10
        )

        fun stepsAfter(text: String): Int? {

            val after = Regex("(?:громче|тише|потише|погромче)\\s+(?:на\\s+)?(\\S+)")
                .find(text)?.groupValues?.get(1) ?: return null

            return after.toIntOrNull() ?: numberWords[after]
        }

        if (command.contains("верни звук") ||
            command.contains("включи звук") ||
            command.contains("включи громкость")
        ) {
            return AssistantCommand.MusicControl(MusicAction.UNMUTE)
        }

        if (command.contains("выключи звук") ||
            command.contains("без звука") ||
            command.contains("глуши звук")
        ) {
            return AssistantCommand.MusicControl(MusicAction.MUTE)
        }

        if (command.contains("громче") || command.contains("погромче")) {

            val steps = stepsAfter(command)

            return if (steps != null) {
                AssistantCommand.MusicControl(MusicAction.LOUDER_BY, steps)
            } else {
                AssistantCommand.MusicControl(MusicAction.LOUDER)
            }
        }

        if (command.contains("тише") || command.contains("потише") ||
            command.contains("сбавь звук") || command.contains("убавь звук")
        ) {

            val steps = stepsAfter(command)

            return if (steps != null) {
                AssistantCommand.MusicControl(MusicAction.QUIETER_BY, steps)
            } else {
                AssistantCommand.MusicControl(MusicAction.QUIETER)
            }
        }

        return null
    }

    private fun containsAny(
        text: String,
        variants: List<String>
    ): Boolean {
        return variants.any { text.contains(it) }
    }
}
