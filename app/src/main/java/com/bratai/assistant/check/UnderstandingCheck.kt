package com.bratai.assistant.check

import com.bratai.assistant.AssistantCommand
import com.bratai.assistant.action.AppMatcher
import com.bratai.assistant.DictionaryParser
import com.bratai.assistant.MemoryFactExtractor
import com.bratai.assistant.PriorityRouter
import com.bratai.assistant.TimeKind
import com.bratai.assistant.matching.PhoneticMatcher
import com.bratai.assistant.phrases.PhraseBank
import com.bratai.assistant.query.QuestionClassifier
import com.bratai.assistant.text.Normalizer

// Проверка понимания: 30 эталонных фраз, что должно быть услышано и понято.
// Чистая логика — считается на JVM, экран только показывает.
object UnderstandingCheck {

    // Эталонная фраза: что произносим, какое действие ждём и как это называется словами.
    data class Reference(
        val phrase: String,
        val kind: String,
        val expectation: String
    )

    // Ровно 30 фраз из промта V1_05.
    val PHRASES: List<Reference> = listOf(
        Reference("который час", "TellDateTime:TIME", "сказать время"),
        Reference("сколько время", "TellDateTime:TIME", "сказать время"),
        Reference("время сколько", "TellDateTime:TIME", "сказать время (порядок слов другой)"),
        Reference("какое сегодня число", "TellDateTime:DATE", "сказать дату"),
        Reference("какой сегодня день", "TellDateTime:DAY", "сказать день недели"),
        Reference("открой телеграм", "OpenAnyApp:telegram", "открыть Telegram (лаунчер)"),
        Reference("открой ютуб", "OpenAnyApp:youtube", "открыть YouTube (лаунчер)"),
        Reference("телегу открой", "OpenAnyApp:telegram", "открыть Telegram (лаунчер)"),
        Reference("открой приложение ватсап", "OpenAnyApp:whatsapp", "универсальный лаунчер: WhatsApp"),
        Reference("запусти спотифай", "OpenApp:spotify", "открыть Spotify (словарь)"),
        Reference("включи музыку", "ListenToMusic", "включить музыку"),
        Reference("пауза", "MusicControl:PAUSE", "пауза"),
        Reference("следующий трек", "MusicControl:NEXT", "следующий трек"),
        Reference("громче", "MusicControl:LOUDER", "громче"),
        Reference("тише", "MusicControl:QUIETER", "тише"),
        Reference("громкость на максимум", "MusicControl:LOUDER_BY", "громкость на максимум"),
        Reference("включи фонарик", "Flashlight:ON", "включить фонарик"),
        Reference("выключи фонарик", "Flashlight:OFF", "выключить фонарик"),
        Reference("поставь будильник на семь", "SetAlarm:7:00", "будильник на 7:00"),
        Reference("заведи таймер на пять минут", "SetTimer:300", "таймер на 5 минут"),
        Reference("что мне пришло", "Notifications:all", "показать уведомления"),
        Reference("что пишут в телеграме", "Notifications:telegram", "уведомления Telegram"),
        Reference("что важного", "SummarizeUnread", "важные уведомления"),
        Reference("запомни, что у меня ключи в ящике", "Memory:remember", "сохранить факт"),
        Reference("где у меня ключи", "Memory:query", "вспомнить факт"),
        Reference("кто ты", "Answer:about", "ответ о себе"),
        Reference("что ты умеешь", "Capabilities", "перечень умений"),
        Reference("как дела", "Phrase", "живая реплика"),
        Reference("кто президент Франции", "Question:factual", "вопрос на факт"),
        Reference("открой поиск в интернете", "WebSearch", "поиск в браузере")
    )

    // Что поняли: машинный код (для сравнения) и словами (для показа).
    data class Understanding(val kind: String, val text: String)

    data class Result(
        val number: Int,
        val phrase: String,
        val heard: String,
        val kind: String,
        val understood: String,
        val latencyMs: Long,
        val heardCorrect: Boolean,
        val understoodCorrect: Boolean
    ) {
        // Фраза понята, но действие не то — ложный запуск.
        val falseStart: Boolean
            get() = !understoodCorrect && kind != "Unknown"
    }

    data class Summary(
        val total: Int,
        val heardOk: Int,
        val understoodOk: Int,
        val falseStarts: Int,
        val averageMs: Long
    ) {
        fun text(): String {
            val average = if (total == 0) 0 else averageMs
            return "Услышано верно: $heardOk/$total, понято верно: $understoodOk/$total, " +
                "ложных запусков: $falseStarts, среднее время: $average мс"
        }
    }

    // Накопление результатов одного прохода.
    class Session(private val references: List<Reference> = PHRASES) {

        private val results = ArrayList<Result>()

        val size: Int get() = results.size

        fun results(): List<Result> = results.toList()

        fun add(
            reference: Reference,
            number: Int,
            heard: String,
            understanding: Understanding,
            latencyMs: Long
        ): Result {

            val result = Result(
                number = number,
                phrase = reference.phrase,
                heard = heard,
                kind = understanding.kind,
                understood = understanding.text,
                latencyMs = latencyMs,
                heardCorrect = heardCorrect(reference.phrase, heard),
                understoodCorrect = understanding.kind == reference.kind
            )

            results.add(result)

            return result
        }

        fun summary(): Summary {

            val total = references.size

            return Summary(
                total = total,
                heardOk = results.count { it.heardCorrect },
                understoodOk = results.count { it.understoodCorrect },
                falseStarts = results.count { it.falseStart },
                averageMs = if (results.isEmpty()) 0 else results.sumOf { it.latencyMs } / results.size
            )
        }
    }

    // Услышано верно: совпадение нормализованных строк или фонетическая близость ≥ 0.85.
    fun heardCorrect(phrase: String, heard: String): Boolean {

        val expected = normalize(phrase)
        val actual = normalize(heard)

        if (expected.isEmpty() || actual.isEmpty()) return false
        if (expected == actual) return true

        val similarity = PhoneticMatcher.similarity(
            PhoneticMatcher.toPhoneticKey(expected),
            PhoneticMatcher.toPhoneticKey(actual)
        )

        return similarity >= PhoneticMatcher.PHRASE_THRESHOLD
    }

    fun normalize(text: String): String =
        Normalizer.normalize(text).lowercase().replace('ё', 'е')

    // Что приложение поняло из услышанной фразы.
    fun understand(
        phrase: String,
        dictionary: DictionaryParser?,
        qaQuestions: List<String> = emptyList()
    ): Understanding {

        val dispatched = PriorityRouter.resolve(phrase, dictionary)
        val command = dispatched.command

        if (command !is AssistantCommand.Unknown) {
            return Understanding(kindOf(command), describe(command))
        }

        val text = normalize(phrase)

        if (text.startsWith("запомни") || text.startsWith("запомнить")) {
            return Understanding("Memory:remember", "сохранить факт")
        }

        if (MemoryFactExtractor.extract(phrase, null) != null) {
            return Understanding("Memory:remember", "сохранить факт")
        }

        if (text.contains("ключ") || text.contains("помнишь") || text.startsWith("где у меня") ||
            text.startsWith("что у меня")
        ) {
            return Understanding("Memory:query", "вспомнить факт")
        }

        if (text.contains("что ты умеешь") || text.contains("что умеешь") || text.contains("что ты можешь")) {
            return Understanding("Capabilities", "перечень умений")
        }

        qaQuestions.forEach { question ->
            if (normalize(question) == text) {
                return Understanding("Answer:about", "ответ о себе")
            }
        }

        // Порядок как в handlePhrase: банк реплик раньше классификатора.
        if (PhraseBank.respond(phrase) != null) {
            return Understanding("Phrase", "живая реплика")
        }

        when (QuestionClassifier.analyze(phrase)) {

            QuestionClassifier.Type.FACTUAL ->
                return Understanding("Question:factual", "вопрос на факт")

            QuestionClassifier.Type.ACTION ->
                return Understanding("Question:action", "вопрос-действие")

            QuestionClassifier.Type.COMMAND_ALREADY_DONE ->
                return Understanding("Command:done", "уже выполнено")

            else -> Unit
        }

        return Understanding("Unknown", "не понято")
    }

    // Машинный код команды — по нему сравниваем с ожиданием.
    fun kindOf(command: AssistantCommand): String {

        return when (command) {

            is AssistantCommand.TellDateTime -> "TellDateTime:" + command.kind.name

            is AssistantCommand.OpenApp -> "OpenApp:" + command.appName.lowercase()

            // Лаунчер сам снимает «приложение» и синонимы — сравниваем тем же ключом.
            is AssistantCommand.OpenAnyApp -> "OpenAnyApp:" + AppMatcher.normalize(command.appName)

            is AssistantCommand.ListenToMusic -> "ListenToMusic"

            is AssistantCommand.MusicControl -> "MusicControl:" + command.action.name

            is AssistantCommand.SayVolume -> "Volume:SAY"

            is AssistantCommand.SayText -> {
                val lower = command.text.lowercase()
                when {
                    lower.contains("громче") || lower.contains("громкость выше") -> "Volume:UP"
                    lower.contains("тише") || lower.contains("громкость ниже") -> "Volume:DOWN"
                    lower.contains("максимум") -> "Volume:MAX"
                    lower.contains("минимум") -> "Volume:MIN"
                    else -> "SayText"
                }
            }

            is AssistantCommand.Flashlight -> if (command.on) "Flashlight:ON" else "Flashlight:OFF"

            is AssistantCommand.SetAlarm ->
                "SetAlarm:" + command.hour + ":" + command.minute.toString().padStart(2, '0')

            is AssistantCommand.SetTimer -> "SetTimer:" + command.seconds

            is AssistantCommand.ReadNotifications -> "Notifications:" + (command.appFilter ?: "all")

            is AssistantCommand.SummarizeUnread -> "SummarizeUnread"

            is AssistantCommand.WebSearch -> "WebSearch"

            is AssistantCommand.Camera -> "Camera"

            is AssistantCommand.Gallery -> "Gallery"

            is AssistantCommand.OpenCallLog -> "CallLog"

            is AssistantCommand.RepeatPrevious -> "Repeat"

            is AssistantCommand.Clarify -> "Clarify"

            is AssistantCommand.TellTime -> "TellTime"

            else -> "Unknown"
        }
    }

    fun describe(command: AssistantCommand): String {

        return when (command) {

            is AssistantCommand.TellDateTime -> when (command.kind) {
                TimeKind.TIME -> "сказать время"
                TimeKind.DATE -> "сказать дату"
                TimeKind.DAY -> "сказать день недели"
                TimeKind.MONTH -> "сказать месяц"
            }

            is AssistantCommand.OpenApp -> "открыть " + command.appName

            is AssistantCommand.OpenAnyApp -> "открыть приложение " + command.appName

            is AssistantCommand.ListenToMusic -> "включить музыку"

            is AssistantCommand.MusicControl -> "музыка: " + command.action.name.lowercase()

            is AssistantCommand.Flashlight -> if (command.on) "включить фонарик" else "выключить фонарик"

            is AssistantCommand.SetAlarm ->
                "будильник на " + command.hour + ":" + command.minute.toString().padStart(2, '0')

            is AssistantCommand.SetTimer -> "таймер на " + command.seconds + " с"

            is AssistantCommand.ReadNotifications ->
                "уведомления" + (command.appFilter?.let { ": $it" } ?: "")

            is AssistantCommand.SummarizeUnread -> "важные уведомления"

            is AssistantCommand.WebSearch -> "поиск в браузере"

            is AssistantCommand.SayText -> "сказать: " + command.text

            is AssistantCommand.SayVolume -> "текущая громкость"

            is AssistantCommand.Camera -> "камера"

            is AssistantCommand.Gallery -> "галерея"

            is AssistantCommand.OpenCallLog -> "журнал звонков"

            is AssistantCommand.RepeatPrevious -> "повторить"

            is AssistantCommand.Clarify -> "уточнение"

            is AssistantCommand.TellTime -> "сказать время"

            else -> "не понято"
        }
    }
}