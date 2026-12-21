package com.bratai.assistant

import com.bratai.assistant.notifications.NotificationCommands
import com.bratai.assistant.scenario.AlarmCommandParser

// Единый порядок разбора фразы. Все правила в одном месте,
// чтобы приоритет был по СМЫСЛУ, а не по порядку строк в коде.
//
// Порядок:
//   1. уведомления (вопрос «что пишут/пришло/важного»)
//   2. будильник и таймер (строгое время)
//   3. точные команды (открыть приложение, музыка, время, повтори)
//   4. общее намерение (fuzzy)
//   5. неизвестно — дальше решает банк реплик
object PriorityRouter {

    // Явные вопросительные конструкции про уведомления: их нельзя
    // отдавать лаунчеру, даже если внутри есть «телеграм».
    private val notificationMarkers = listOf(
        "что мне пришло",
        "что пришло",
        "что пишут",
        "что важного",
        "что важно",
        "прочитай последнее",
        "прочитай сообщение",
        "кто звонил",
        "пропущенные звонки"
    )

    // Явный глагол открытия — приоритет лаунчера.
    private val openMarkers = listOf(
        "открой ", "открыть ", "запусти ", "запустить "
    )

    fun asksAboutNotifications(phrase: String): Boolean {

        val text = normalize(phrase)

        return notificationMarkers.any { text.contains(it) }
    }

    fun isExplicitOpen(phrase: String): Boolean {

        val text = normalize(phrase)

        return openMarkers.any { text.startsWith(it) }
    }

    fun resolve(
        phrase: String,
        dictionary: DictionaryParser? = null
    ): CommandDispatcher.DispatchDetailed {

        // 1. Уведомления — только если это явно вопрос про них.
        //    «Открой телеграм и покажи сообщения» — сценарий, его не забираем.
        if (asksAboutNotifications(phrase) && !isScenarioLike(phrase)) {

            val notificationCommand = NotificationCommands.parse(phrase)

            if (notificationCommand != null) {
                return CommandDispatcher.DispatchDetailed(
                    command = notificationCommand,
                    confidence = ConfidenceLevel.HIGH,
                    resolved = notificationCommand::class.simpleName ?: "Notifications"
                )
            }
        }

        // 1.5 Явный поиск в интернете — браузер, а не приложение «Поиск».
        val webSearch = webSearchQuery(phrase)

        if (webSearch != null) {
            return CommandDispatcher.DispatchDetailed(
                command = AssistantCommand.WebSearch(webSearch),
                confidence = ConfidenceLevel.HIGH,
                resolved = "WebSearch"
            )
        }

        // 2. Будильник и таймер — строгий разбор времени.
        val alarmCommand = AlarmCommandParser.parse(phrase)

        if (alarmCommand != null) {
            return CommandDispatcher.DispatchDetailed(
                command = alarmCommand,
                confidence = ConfidenceLevel.HIGH,
                resolved = alarmCommand::class.simpleName ?: "Alarm"
            )
        }

        // 3. Словарь команд: точное совпадение → действие.
        dictionary?.let { parser ->

            val dictCommand = parser.resolve(phrase)

            if (dictCommand != null) {
                return CommandDispatcher.DispatchDetailed(
                    command = dictCommand,
                    confidence = ConfidenceLevel.HIGH,
                    resolved = "Dictionary"
                )
            }
        }

        // 4. Точные команды. Явный глагол открытия гарантирует,
        //    что фразу не отнимет никакое другое правило.
        val strictCommand = CommandParser.parse(phrase)

        if (isExplicitOpen(phrase) && strictCommand is AssistantCommand.Unknown) {
            // CommandParser не понял, но глагол открытия есть — универсальный лаунчер.
            val target = normalize(phrase)
                .removePrefix("открой ")
                .removePrefix("открыть ")
                .removePrefix("запусти ")
                .removePrefix("запустить ")
                .trim()

            if (target == "поиск" || target == "интернет" || target == "браузер") {
                return CommandDispatcher.DispatchDetailed(
                    command = AssistantCommand.WebSearch(""),
                    confidence = ConfidenceLevel.HIGH,
                    resolved = "WebSearch"
                )
            }

            if (target.isNotEmpty()) {
                return CommandDispatcher.DispatchDetailed(
                    command = AssistantCommand.OpenAnyApp(target),
                    confidence = ConfidenceLevel.HIGH,
                    resolved = "OpenAnyApp"
                )
            }
        }

        if (strictCommand !is AssistantCommand.Unknown) {
            return CommandDispatcher.DispatchDetailed(
                command = strictCommand,
                confidence = ConfidenceLevel.HIGH,
                resolved = strictCommand::class.simpleName ?: "Command"
            )
        }

        // 4. Общее намерение.
        val analysis = IntentResolver.resolve(phrase)

        if (analysis.needsClarification) {
            return CommandDispatcher.DispatchDetailed(
                command = AssistantCommand.Clarify(
                    "Ты хочешь включить музыку или сделать что-то другое?"
                ),
                confidence = analysis.confidence,
                resolved = "Clarify"
            )
        }

        val bestCandidate = analysis.candidates.firstOrNull()
            ?: return CommandDispatcher.DispatchDetailed(
                command = AssistantCommand.Unknown(phrase),
                confidence = analysis.confidence,
                resolved = "Unknown"
            )

        return when (val intent = bestCandidate.intent) {

            AssistantIntent.ListenToMusic ->
                CommandDispatcher.DispatchDetailed(
                    command = AssistantCommand.ListenToMusic,
                    confidence = analysis.confidence,
                    resolved = "ListenToMusic"
                )

            is AssistantIntent.ControlMusic ->
                CommandDispatcher.DispatchDetailed(
                    command = AssistantCommand.MusicControl(intent.action),
                    confidence = analysis.confidence,
                    resolved = "ControlMusic"
                )

            else ->
                CommandDispatcher.DispatchDetailed(
                    command = AssistantCommand.Unknown(phrase),
                    confidence = analysis.confidence,
                    resolved = "Unknown"
                )
        }
    }

    // Шаблоны поиска — поля, не по 5 компиляций на каждую фразу.
    private val openSearchOnly = Regex("^(?:открой|открыть|запусти|запустить)\\s+(?:поиск|браузер|интернет)(?:\\s+в\\s+интернете)?\\s*$")
    private val findInet = Regex("^найди\\s+(?:мне\\s+)?в\\s+интернете\\s+(.+)$")
    private val lookInet = Regex("^посмотри\\s+(?:мне\\s+)?в\\s+интернете\\s+(.+)$")
    private val searchInet = Regex("^поищи\\s+(.+?)\\s+в\\s+интернете\\s*$")
    private val googleIt = Regex("^погугли\\s+(.+)$")

    // Явный поиск в интернете → браузер. Возвращает запрос (может быть пуст).
    private fun webSearchQuery(phrase: String): String? {

        val text = normalize(phrase)

        if (text.isEmpty()) return null

        // «открой поиск / браузер / интернет [в интернете]» — просто открыть.
        if (openSearchOnly.containsMatchIn(text)) {
            return ""
        }

        // «найди в интернете X», «посмотри в интернете X», «поищи X в интернете».
        findInet.find(text)?.let { return it.groupValues[1].trim() }

        lookInet.find(text)?.let { return it.groupValues[1].trim() }

        searchInet.find(text)?.let { return it.groupValues[1].trim() }

        googleIt.find(text)?.let { return it.groupValues[1].trim() }

        return null
    }

    // Похоже на сценарий из нескольких действий — не перехватываем.
    private fun isScenarioLike(phrase: String): Boolean {

        val text = normalize(phrase)

        return text.contains(" и ") || text.contains("потом ") || text.contains("затем ")
    }

    // Regex'ы — поля: normalize зовётся 5–6 раз за каждую фразу на главном потоке.
    private val noise = Regex("[^а-яёa-z0-9\\s]")
    private val spaces = Regex("\\s+")

    private fun normalize(phrase: String): String {

        return phrase
            .lowercase()
            .replace(noise, " ")
            .replace(spaces, " ")
            .trim()
            .removePrefix("брат ")
            .trim()
    }
}