package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.EditText
import java.util.Locale
import com.bratai.assistant.action.Action
import com.bratai.assistant.action.AppExecutor
import com.bratai.assistant.kb.Answer
import com.bratai.assistant.kb.FactsBase
import com.bratai.assistant.kb.QueryParser
import com.bratai.assistant.kb.SearchGate
import com.bratai.assistant.kb.SpeechLimit
import com.bratai.assistant.kb.WikiSearch
import com.bratai.assistant.llm.LlamaEngine
import com.bratai.assistant.llm.LlmModelManager
import com.bratai.assistant.llm.LlmRouter
import com.bratai.assistant.llm.NativeLlamaCompleter
import com.bratai.assistant.matching.AppIndex
import com.bratai.assistant.action.ClarifyExecutor
import com.bratai.assistant.action.ExecutorRegistry
import com.bratai.assistant.action.MusicExecutor
import com.bratai.assistant.action.RepeatExecutor
import com.bratai.assistant.action.ReadNotificationsExecutor
import com.bratai.assistant.action.SetAlarmExecutor
import com.bratai.assistant.action.SetTimerExecutor
import com.bratai.assistant.action.SummarizeUnreadExecutor
import com.bratai.assistant.action.TimeExecutor
import com.bratai.assistant.action.UniversalAppExecutor
import com.bratai.assistant.action.SayTextExecutor
import com.bratai.assistant.action.SayVolumeExecutor
import com.bratai.assistant.action.FlashlightExecutor
import com.bratai.assistant.action.IntentExecutor
import com.bratai.assistant.action.WebSearchExecutor
import com.bratai.assistant.action.UnknownExecutor
import com.bratai.assistant.notifications.NotificationStore
import com.bratai.assistant.speech.AndroidTtsEngine
import com.bratai.assistant.speech.TtsEngine
import com.bratai.assistant.speech.sherpa.PiperTtsEngine
import com.bratai.assistant.speech.sherpa.SherpaRecognizerEngine
import com.bratai.assistant.speech.sherpa.SpeechEngines
import com.bratai.assistant.speech.sherpa.VoiceRepository
import com.bratai.assistant.scenario.ScenarioParser
import com.bratai.assistant.scenario.ScenarioRunner
import com.bratai.assistant.scenario.ScenarioStep
import com.bratai.assistant.notifications.NotificationParser
import com.bratai.assistant.phrases.DynamicPhrases
import com.bratai.assistant.phrases.PhraseBank
import com.bratai.assistant.ui.MainScreen
import com.bratai.assistant.ui.UiCall
import com.bratai.assistant.ui.OrbState
import com.bratai.assistant.ChatFeed
import com.bratai.assistant.wake.WakeWordDetector
import com.bratai.assistant.memory.QaEntryParser
import com.bratai.assistant.memory.QaMemory
import com.bratai.assistant.query.QuestionClassifier
import com.bratai.assistant.query.SearchOffer

class MainActivity : Activity() {

    private lateinit var sherpaEngine: SherpaRecognizerEngine
    private lateinit var appIndex: AppIndex
    private lateinit var llmModels: LlmModelManager
    private lateinit var llmEngine: LlamaEngine
    private lateinit var llmRouter: LlmRouter

    // База фактов (SQLite) и справка из Википедии — без модели-парсера.
    private var factsBase: FactsBase? = null
    private val wikiSearch = WikiSearch { message -> android.util.Log.w("BRAT", message) }
    private lateinit var voiceRepository: VoiceRepository
    private lateinit var piperTts: PiperTtsEngine
    private lateinit var androidTts: AndroidTtsEngine



    private lateinit var musicController: MusicController
    private lateinit var volumeController: VolumeController
    private lateinit var executorRegistry: ExecutorRegistry
    private lateinit var understandingLog: UnderstandingLog
    private lateinit var scenarioRunner: ScenarioRunner

    private val conversationManager = ConversationManager()
    private val conversationContext = ConversationContext()
    private lateinit var conversationMemory: ConversationMemory
    private lateinit var longTermMemory: LongTermMemory

    private lateinit var mainScreen: MainScreen

    // Лента диалога на главном экране (редизайн: строки вместо подсказки).
    private lateinit var chatFeed: ChatFeed

    // Статусы старой логики больше не показываются на главном: пишутся в
    // откреплённые TextView, а реплики диалога идут в chatFeed.
    private lateinit var status: TextView
    private lateinit var result: TextView

    private var lastPhrase = ""
    private var previousPhrase = ""
    private var currentLogId: Long? = null
    private var pendingScenario: List<ScenarioStep>? = null
    private var pendingScenarioLogId: Long? = null

    private val requestCode = 100

    private var consecutiveErrors = 0

    private var dictionaryParser: DictionaryParser = DictionaryParser(emptyList())

    private lateinit var qaMemory: QaMemory

    private val unknownReplies = listOf(
        "Не понял, что ты хочешь. Скажи иначе.",
        "Это не моё. Может, поиск открыть?",
        "Не умею такое. Уточни, что сделать."
    )

    private val factualOffers = listOf(
        "Не знаю. Может, открыть поиск?",
        "Сам не читаю. Поиск открыть?",
        "Об этом не в курсе. Открыть поиск?"
    )

    private fun seedQaMemory() {

        val preferences = getSharedPreferences("brat_settings", MODE_PRIVATE)

        if (preferences.getBoolean("qa_seeded", false)) {
            return
        }

        preferences.edit().putBoolean("qa_seeded", true).apply()

        if (qaMemory.size() > 0) {
            return
        }

        try {

            val raw = assets.open("qa_seed.json").bufferedReader().use { it.readText() }

            val parsed = JsonCodec.parseArray(raw)

            parsed.forEach { element ->
                (element as? Map<*, *>)?.let { obj ->

                    val question = obj["question"] as? String ?: return@let
                    val answers = (obj["answers"] as? List<*>)
                        ?.filterIsInstance<String>()
                        .orEmpty()

                    if (question.isNotEmpty() && answers.isNotEmpty()) {
                        qaMemory.add(question, answers, "затравка")
                    }
                }
            }
        } catch (e: Exception) {
            // Без затравки тоже работаем.
        }

        // Имя пользователя, если факт уже есть.
        longTermMemory.get("name")?.let { nameFact ->
            qaMemory.add("как меня зовут", listOf("Тебя зовут ${nameFact.value}."), "факт памяти")
        }
    }

    private fun loadCapabilities() {

        try {

            val raw = assets.open("capabilities.json").bufferedReader().use { it.readText() }

            val obj = JsonCodec.parseObject(raw)

            fun list(name: String): List<String> =
                (obj[name] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

            Capabilities.short = list("short")
            Capabilities.noAccess = list("noAccess")
            Capabilities.missing = list("missing")
            Capabilities.detailed = list("detailed")
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "capabilities.json не прочитан: ${e.message}")
        }
    }

    private fun loadSynonyms() {

        try {

            val raw = assets.open("synonyms.json").bufferedReader().use { it.readText() }

            val obj = JsonCodec.parseObject(raw)

            val map = HashMap<String, String>()

            obj.forEach { (key, value) ->
                if (value is String && key.isNotBlank() && value.isNotBlank()) {
                    map[key] = value
                }
            }

            if (map.isNotEmpty()) {
                com.bratai.assistant.text.Normalizer.setSynonyms(map)
            }
        } catch (e: Exception) {
            // Остаётся дефолтный список в Normalizer.
            android.util.Log.w("BRAT", "synonyms.json не прочитан: ${e.message}")
        }
    }

    private fun loadClassifierWords() {

        try {

            val raw = assets.open("classifier_words.json").bufferedReader().use { it.readText() }

            val obj = JsonCodec.parseObject(raw)

            QuestionClassifier.commandVerbs = (obj["command_verbs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            QuestionClassifier.commandNouns = (obj["command_nouns"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            QuestionClassifier.questionWords = (obj["question_words"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        } catch (e: Exception) {
            // Дефолтные списки в классификаторе.
        }
    }

    private fun loadSearchTriggers() {

        try {

            val raw = assets.open("triggers.json").bufferedReader().use { it.readText() }

            val obj = JsonCodec.parseObject(raw)

            SearchOffer.yesTriggers = (obj["yes"] as? List<*>)?.filterIsInstance<String>() ?: SearchOffer.yesTriggers
            SearchOffer.noTriggers = (obj["no"] as? List<*>)?.filterIsInstance<String>() ?: SearchOffer.noTriggers
        } catch (e: Exception) {
            // Дефолтные списки в SearchOffer.
        }
    }

    // Открыть поиск с чистым запросом: ACTION_WEB_SEARCH, иначе ya.ru.
    private fun openSearch(query: String) {

        val webSearch = Intent(android.app.SearchManager.QUERY.let {
            Intent(Intent.ACTION_WEB_SEARCH)
        }.let { it.action }, null).let { Intent(Intent.ACTION_WEB_SEARCH) }

        try {

            webSearch.putExtra(android.app.SearchManager.QUERY, query)

            if (webSearch.resolveActivity(packageManager) != null) {
                startActivity(webSearch)
            } else {

                val url = "https://ya.ru/search/?text=" +
                    java.net.URLEncoder.encode(query, "UTF-8")

                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
            }

            status.text = "Открыл поиск"
        } catch (e: Exception) {
            status.text = "Поиск не открылся"
        }
    }
    private var listeningActive = false

    // Движок поднимается в фоне после тапа: второй тап не запускает вторую загрузку.
    private var engineLoading = false

    // Защита от эха: не слушать, пока сами говорим, и не принимать
    // в качестве команды собственный только что произнесённый ответ.
    private var suspendedForSpeech = false
    private var lastSpokenPhrase = ""
    private var lastSpeechDoneAt = 0L


    private val speechWatchdog = Runnable {
        if (suspendedForSpeech) {
            suspendedForSpeech = false
            lastSpeechDoneAt = System.currentTimeMillis()
            mainScreen.setOrb(OrbState.IDLE)
            resumeAfterSpeech()
        }
    }


    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    // Единая точка логов llm/озвучки (фильтр в logcat: BRAT).
    private fun onLog(msg: String) {
        android.util.Log.w("BRAT", msg)
    }


    private companion object {

        const val LLM_IDLE_CHECK_MS = 30_000L

        // Тик кольца загрузки модели: 120 мс достаточно для плавного заполнения.
        const val MODEL_TICK_MS = 120L

        const val KEY_NOTIFICATION_EXPLAINED = "notification_explained"
        const val KEY_FAVORITE_CONTACTS = "favorite_contacts"
        const val NOTIFICATIONS_PREFS = "brat_notifications"
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        handlePhraseIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.let { handlePhraseIntent(it) }

        // hwui: страховка «экран жив» для всех экранов через ActivityLifecycleCallbacks.
        UiCall.install(application)

        conversationContext.initialize(this)

        conversationMemory = ConversationMemory(this)
        longTermMemory = LongTermMemory(SharedPreferencesFactStorage(this))
        understandingLog = UnderstandingLog(SharedPreferencesLogStorage(this))

        // Движок один на приложение: экраны «Голос» и «Проверка понимания» берут его же,
        // а не поднимают вторую onnx-сессию в памяти.
        sherpaEngine = SpeechEngines.recognizer(this)
        // Индекс установленных приложений: алиасы сразу, пакеты в фоне.
        appIndex = AppIndex(this)
        appIndex.start()

        // Четвёртая ступень — локальная модель. В профиле Lite не поднимается вовсе.
        llmModels = LlmModelManager(this)
        llmEngine = LlamaEngine(
            NativeLlamaCompleter(
                nativeLibraryDir = applicationInfo.nativeLibraryDir,
                onLog = { message -> android.util.Log.w("BRAT", message) }
            ),
            onLog = { message -> android.util.Log.w("BRAT", message) }
        )
        llmRouter = LlmRouter(
            llmEngine,
            enabled = llmModels.isEnabled(),
            onLog = { message -> android.util.Log.w("BRAT", message) }
        )
        llmRouter.modelPath = llmModels.modelFile().absolutePath

        // База «страны и города» (FTS5) распакуется из assets при первом запросе.

        // Кольцо на кнопке = прогресс загрузки «мозга», в т.ч. когда модель
        // грузит роутер по требованию (первый после паузы вопрос), а не
        // только на старте приложения.
        llmEngine.onLoadingChanged = { loading ->
            UiCall.call(this) ui@{
                // Экран может быть ещё не собран (загрузка стартует в onCreate).
                if (!::mainScreen.isInitialized || isDestroyed) return@ui
                if (loading) {
                    mainScreen.setOrb(OrbState.MODEL_LOADING)
                } else {
                    // Загрузка кончилась: кольцо и подпись убираем сразу,
                    // иначе «Загружаю модель… 95%» висит навсегда.
                    mainHandler.removeCallbacks(modelStateTick)
                    mainScreen.setModelLoading(false)

                    // Отказ загрузки видно словами, а не только в logcat.
                    llmEngine.lastLoadError?.let { reason ->
                        status.text = reason
                        chatFeed.add(false, "$reason. Перекачайте мозг в настройках.")
                        mainScreen.setLines(chatFeed.all())
                    }
                }
                refreshModelState()
            }
        }

        if (llmModels.isEnabled() && llmModels.isReady()) {

            val model = llmModels.modelFile()

            // 2,8 ГБ GGUF на этом телефоне не поднимется: llama падала на загрузке,
            // а пользователь слышал фолбэк «не знаю». Грузим только разумный размер.
            if (model.length() > LlmModelManager.MAX_LOAD_BYTES) {
                android.util.Log.w(
                    "BRAT",
                    "модель не грузим: ${model.name} ${model.length() / 1024 / 1024} МБ > " +
                        "лимита ${LlmModelManager.MAX_LOAD_BYTES / 1024 / 1024} МБ"
                )
            } else {
                llmEngine.loadAsync(model.absolutePath)
            }
        }

        // Простой: держать 900 МБ в памяти без дела нельзя.
        mainHandler.postDelayed(llmIdleCheck, LLM_IDLE_CHECK_MS)

        voiceRepository = VoiceRepository(this)
        piperTts = SpeechEngines.piper(this, { ready ->
            // Колбэк приходит из потока прогрева: View трогаем только из UI
            // и только пока экран жив, иначе гонка с уничтоженным окном (hwui).
            UiCall.call(this@MainActivity) ui@{
                if (!ready && !isDestroyed) {
                    status.text = "Голос Piper не поднялся, включу системный"
                }
            }
        }, { onSpeechDone() })

        androidTts = AndroidTtsEngine(this, { ready ->
            if (!ready) {
                status.text = "Русский голос недоступен"
            }
        }, { onSpeechDone() })

        // Прогрев: первая фраза не должна ждать инициализацию голоса.
        piperTts.warmUp()
        musicController = MusicController(this)
        volumeController = VolumeController(this)



        executorRegistry = ExecutorRegistry(
            listOf(
                AppExecutor(this),
                MusicExecutor(musicController, volumeController),
                TimeExecutor(),
                RepeatExecutor { previousPhrase },
                SetAlarmExecutor(this) { note ->
                    try {
                        understandingLog.add(note, "Будильник", "MEDIUM")
                    } catch (e: Exception) {
                        android.util.Log.w("BRAT", "журнал будильника: ${e.message}")
                    }
                },
                SetTimerExecutor(this),
                UniversalAppExecutor(this),
                SayTextExecutor(this),
                SayVolumeExecutor(volumeController),
                FlashlightExecutor(this),
                IntentExecutor(this),
                WebSearchExecutor(this),
                ReadNotificationsExecutor(
                    NotificationStore(
                        SharedPreferencesLogStorage(this, NOTIFICATIONS_PREFS)
                    )
                ) { hasNotificationAccess() },
                SummarizeUnreadExecutor(
                    NotificationStore(
                        SharedPreferencesLogStorage(this, NOTIFICATIONS_PREFS)
                    ),
                    { hasNotificationAccess() },
                    { loadFavoriteContacts() }
                ),
                ClarifyExecutor(),
                UnknownExecutor()
            )
        )

        scenarioRunner = ScenarioRunner(executorRegistry)

        mainScreen = MainScreen(
            this,
            object : MainScreen.Callbacks {

                override fun onMicTap() {
                    // Тап во время подъёма движка/скачивания модели игнорируем:
                    // раньше он ставил вторую загрузку и экран моргал «не поднялся».
                    if (engineLoading) return

                    if (listeningActive) {
                        stopListening()
                    } else {
                        startListening()
                    }
                }

                override fun onSettings() {
                    startActivity(
                        Intent(this@MainActivity, SettingsScreen::class.java)
                    )
                }



                override fun onNotThis() {
                    currentLogId?.let { logId -> showCorrectionDialog(logId) }
                }
            }
        )

        // Сколько символов реально нарисовано и можно ли листать пузырь (задание 02.01.27).
        mainScreen.onBubbleMeasured = { chars, dpHeight, scrollable, fits ->
            onLog("bubble: пузырь $chars символов, высота $dpHeight dp, " +
                (if (fits) "влез=да" else "влез=нет") +
                (if (scrollable) ", прокрутка yes" else ", прокрутка no"))
        }

        mainScreen.onScrollChanged = { offset, max ->
            onLog("scroll: offset=$offset max=$max")
        }

        chatFeed = ChatFeed(ChatFeed.PrefsStore(this))

        // Откреплённые TextView: статусы старой логики («Команда распознана»
        // и т.п.) не занимают экран, но существующий код не падает.
        status = TextView(this)
        result = TextView(this)

        mainScreen.setLines(chatFeed.all())
        mainScreen.setNotThisVisible(false)

        setContentView(mainScreen.root)

        // Уведомления: объяснение при первом запуске после обновления.
        maybeShowNotificationExplanation()

        // Вшитая модель GigaAM: распаковка из assets и подъём — только в фоне.
        // На главном потоке это белый экран и ANR (задание 01.01.27).
        if (sherpaEngine.isAvailable()) {
            sherpaEngine.loadModelAsync { }
        }

        // Q/A-память: отдельный файл, сид при первом запуске версии.
        qaMemory = QaMemory(SharedPreferencesQaStorage(this))
        seedQaMemory()

        // Перечень умений: из assets/capabilities.json.
        loadCapabilities()

        // Синонимы-сленг: из assets/synonyms.json (одна точка для словаря и речи).
        loadSynonyms()

        // Классификатор вопросов и триггеры поиска: из assets.
        loadClassifierWords()
        loadSearchTriggers()

        // Словарь команд: из assets/commands.json.
        dictionaryParser = try {

            val raw = assets.open("commands.json").bufferedReader().use { it.readText() }

            val parsed = JsonCodec.parseArray(raw)

            val entries = parsed.mapNotNull { element ->
                (element as? Map<*, *>)?.let { obj ->
                    val phrases = (obj["phrases"] as? List<*>)?.filterIsInstance<String>()
                    val action = obj["action"] as? String
                    val section = obj["section"] as? String ?: ""

                    if (phrases.isNullOrEmpty() || action == null) null else {
                        DictionaryParser.Entry(section, phrases, action)
                    }
                }
            }

            DictionaryParser(entries)
        } catch (e: Exception) {
            DictionaryParser(emptyList())
        }
    }

    // Приём фразы от любого движка: облачный или локальный.
    private fun onPhraseRecognized(phrase: String) {

        consecutiveErrors = 0

        // Одна фраза — один ответ: микрофон закрываем ДО ответа. Иначе движок
        // слушает дальше, слышит собственную озвучку (эхо ловится не всегда),
        // и жжёт ядро и батарею, пока экран открыт.
        sherpaEngine.stop()
        listeningActive = false

        // Ручной тап: фраза всегда валидна, окно диалога только открываем.
        val stripped = WakeWordDetector.stripActivator(phrase)

        if (stripped != null && stripped.isBlank()) {
            // «Брат» без продолжения — короткое «Слушаю», без конвейера.
            vibrate()
            status.text = "Слушаю"
            mainScreen.setOrb(OrbState.IDLE)
            return
        }

        if (stripped != null) {
            vibrate()
        }

        val spoken = if (stripped != null && stripped.isNotBlank()) stripped else phrase

        conversationMemory.addUserMessage(spoken)

        // Лента: реплика пользователя снизу, живой частичный текст гасим.
        chatFeed.add(true, spoken)
        mainScreen.setLines(chatFeed.all())
        mainScreen.setLivePartial(null)
        status.text = "Команда распознана"

        previousPhrase = lastPhrase
        lastPhrase = spoken

        handlePhrase(spoken)

        // Микрофон сам не включается: одно распознавание — один ответ.
    }

    private fun onErrorReceived(message: String) {

        // Ошибка могла прийти из сеанса, который ещё держит микрофон — закрываем.
        sherpaEngine.stop()
        listeningActive = false

        // Движок один — Sherpa; ошибка означает, что фраза не распознана.
        chatFeed.add(false, "Не расслышал. Попробуй ещё раз.")
        mainScreen.setLines(chatFeed.all())
        mainScreen.setOrb(OrbState.IDLE)

    }

    // Внешняя проверка фразы без микрофона: am start -a com.bratai.assistant.PHRASE
    // -e phrase "какая столица Индонезии". Нужно для тестов на устройстве.
    private fun handlePhraseIntent(intent: android.content.Intent?) {

        if (intent?.action != "com.bratai.assistant.PHRASE") return

        val phrase = intent.getStringExtra("phrase")?.trim().orEmpty()

        if (phrase.isEmpty()) return

        android.util.Log.w("BRAT", "проверка фразы извне: $phrase")

        mainHandler.postDelayed({
            onPhraseRecognized(phrase)
        }, 500)
    }

    private fun handlePhrase(phrase: String) {

        mainScreen.setNotThisVisible(false)


        // Эхо: только что сами произнесли эту фразу — игнорируем
        // на любом входе (микрофон Activity, wake-служба, поправки).
        val sinceSpeech = System.currentTimeMillis() - lastSpeechDoneAt

        if (sinceSpeech in 0..8000 && isEchoOfOwnAnswer(phrase)) {

            status.text = "Эхо моего ответа — игнорирую"
            mainScreen.setOrb(OrbState.IDLE)

            return
        }

        // Предложение поиска живо? Фраза проверяется ПЕРВОЙ на триггер.
        if (SearchOffer.isPending()) {

            when (SearchOffer.decide(phrase)) {

                SearchOffer.Decision.OPEN -> {

                    val q = SearchOffer.cleanQuery()

                    SearchOffer.clear()

                    try {
                        understandingLog.add("поиск: $q", "Предложение принято", "HIGH")
                    } catch (e: Exception) {
                        android.util.Log.w("BRAT", "журнал поиска: ${e.message}")
                    }

                    openSearch(q)

                    speak("Открыл поиск.")

                    return
                }

                SearchOffer.Decision.DECLINE -> {

                    SearchOffer.clear()
                    SearchOffer.refusal()

                    try {
                        understandingLog.add("поиск: отказ", "Предложение отклонено", "LOW")
                    } catch (e: Exception) {
                        android.util.Log.w("BRAT", "журнал поиска: ${e.message}")
                    }

                    status.text = "Не открываю"

                    return
                }

                SearchOffer.Decision.NOT_A_TRIGGER -> {

                    // Не залипаем: закрываем и обрабатываем обычно.
                    SearchOffer.clear()
                }
            }
        }

        val conversationResponse = conversationManager.handleReply(phrase)

        if (conversationResponse != null) {

            when (conversationResponse) {

                is ConversationResponse.Resolved -> {
                    executeLogged(
                        phrase = phrase,
                        resolved = "Диалог (уточнение)",
                        confidence = "MEDIUM",
                        command = conversationResponse.command
                    )
                }

                is ConversationResponse.QaOverwriteAnswer -> {
                    handleQaOverwriteAnswer(conversationResponse.choice)
                }

                is ConversationResponse.ConfirmationAnswer -> {
                    handleConfirmationAnswer(conversationResponse.confirmed)
                }

                is ConversationResponse.AskAgain -> {
                    val logId = understandingLog.add(phrase, "Диалог (уточнение)", "MEDIUM")
                    status.text = "Жду уточнения"
                    speak(conversationResponse.question)
                    showNotThis(logId)
                }

                ConversationResponse.Cancelled -> {
                    val logId = understandingLog.add(phrase, "Диалог (отмена)", "HIGH")
                    status.text = "Диалог отменён"
                    speak("Хорошо, отменяю")
                    showNotThis(logId)
                }
            }

            return
        }

        // Сначала проверяем, есть ли новый факт.
        // Q/A-память: занесение и удаление голосом — раньше фактов.
        when (val qaCommand = QaEntryParser.parse(phrase)) {

            is QaEntryParser.Command.Add -> {

                val cleanQuestion = SearchOffer.cleanUp(qaCommand.question)

                when (val qaResult = qaMemory.add(
                    cleanQuestion,
                    listOf(qaCommand.answer),
                    phrase
                )) {

                    is QaMemory.QaResult.Added -> {
                        status.text = "Запомнил пару"
                        result.text = "На «${qaResult.fact.question}» отвечу: ${qaResult.fact.answers.first()}"
                        speak("Запомнил. На вопрос «${qaResult.fact.question}» отвечу: ${qaResult.fact.answers.first()}")
                    }

                    is QaMemory.QaResult.Exists -> {

                        conversationManager.startQaOverwrite(
                            qaResult.fact,
                            qaCommand.answer,
                            phrase
                        )

                        status.text = "Такая пара уже есть"
                        speak(
                            "У меня уже есть: «${qaResult.fact.answers.first()}». " +
                                "Заменить, добавить вариант или оставить?"
                        )
                    }
                }

                return
            }

            is QaEntryParser.Command.Delete -> {

                val cleanQuestion = SearchOffer.cleanUp(qaCommand.question)

                val removed = qaMemory.deleteByQuestion(cleanQuestion)

                status.text = if (removed) "Пару удалил" else "Такой пары не было"

                speak(if (removed) "Забыл, как отвечать." else "Такой пары в памяти не было.")

                return
            }

            null -> {
                // Не про Q/A — дальше.
            }
        }

        val extractedFact = MemoryFactExtractor.extract(
            phrase,
            conversationContext
        )

        if (extractedFact != null) {

            val factsToRemember =
                listOf(extractedFact) + extractedFact.additionalFacts

            factsToRemember.forEach { fact ->
                longTermMemory.remember(
                    key = fact.key,
                    label = fact.label,
                    value = fact.value,
                    source = phrase
                )
            }

            val logId = understandingLog.add(phrase, "Запоминание факта", "HIGH")

            status.text = "Сохранил в долгосрочную память"

            val rememberedDetails =
                factsToRemember.joinToString(". ") { fact ->
                    "${fact.label}: ${fact.value}"
                }

            speak("Запомнил. $rememberedDetails")

            showNotThis(logId)

            return
        }

        // Проверяем запрос к истории разговоров.
        val memoryResponse =
            MemoryQueryResolver.resolve(
                phrase,
                longTermMemory,
                conversationContext
            ) ?: getMemoryResponse(phrase)

        if (memoryResponse != null) {

            val logId = understandingLog.add(phrase, "Запрос к памяти", "HIGH")

            status.text = "Вспоминаю наш разговор"

            speak(
                memoryResponse,
                remember = false
            )

            showNotThis(logId)

            return
        }

        // Сценарий из нескольких действий: пускаем через раннер.
        val steps = ScenarioParser.parse(phrase)

        if (steps.size > 1) {

            val logId = understandingLog.add(
                phrase,
                "Сценарий (${steps.size} шага)",
                "HIGH"
            )

            currentLogId = logId

            val outcome = scenarioRunner.run(
                steps,
                askConfirmation = { step, remaining ->
                    askScenarioConfirmation(step, remaining, logId)
                },
                report = { text -> speak(text, queueAdd = true) }
            )

            val executedIds = outcome.results
                .mapNotNull { it.executorId }
                .joinToString(",")

            understandingLog.update(
                logId,
                if (outcome.paused) "ожидает подтверждения" else executedIds
            )

            if (!outcome.paused) {
                showNotThis(logId)
            }

            return
        }

        // Обычная команда: разбор с деталями для журнала понимания.
        val dispatched = CommandDispatcher.dispatchDetailed(phrase, dictionaryParser)

        // Банк реплик: если команда не распознана, но фраза есть в банке —
        // живой ответ случайным вариантом. Сначала динамический слой
        // (время/дата/заряд/память), потом статичный.
        if (dispatched.command is AssistantCommand.Unknown) {

            val slots = buildDynamicSlots()

            // «Что ты умеешь» — перечень по фактическим возможностям.
            val normalizedPhrase = com.bratai.assistant.text.Normalizer.normalize(phrase)

            if (Capabilities.isLoaded() &&
                (normalizedPhrase.contains("что ты умеешь") ||
                    normalizedPhrase.contains("что умеешь") ||
                    normalizedPhrase.contains("что ты можешь"))
            ) {

                val long = normalizedPhrase.contains("подробнее")

                val answer = if (long) {
                    Capabilities.longAnswer()
                } else {
                    Capabilities.shortAnswer(hasNotificationAccess())
                }

                val logId = understandingLog.add(phrase, "Возможности", "HIGH")

                understandingLog.update(logId, "capabilities")

                status.text = "Возможности"
                result.text = answer

                speak(answer)

                showNotThis(logId)

                return
            }

            // Q/A-память: ПОСЛЕ команд, ПЕРЕД банком и поиском.
            val qaFact = qaMemory.findByQuestion(phrase)

            if (qaFact != null) {

                val answer = qaMemory.randomAnswer(qaFact)

                val logId = understandingLog.add(phrase, "qa: ${qaFact.question}", "HIGH")

                understandingLog.update(logId, "qa")

                status.text = "Ответ из памяти"
                result.text = answer

                speak(answer, remember = false)

                showNotThis(logId)

                return
            }

            val canned = DynamicPhrases.respond(phrase, slots)
                ?: PhraseBank.respond(phrase)

            if (canned != null) {

                val logId = understandingLog.add(phrase, "Реплика", "HIGH")

                understandingLog.update(logId, "phrases")

                status.text = "Реплика"
                result.text = canned

                speak(canned)

                showNotThis(logId)

                return
            }

            // Неизвестное: вопрос на факты → предложить поиск (антиспам).
            val type = QuestionClassifier.analyze(phrase)

            val logId = understandingLog.add(phrase, "Unknown (${type.name})", "LOW")

            // База знаний FTS5 — ДО модели-ответчика и независимо от неё:
            // факты берутся из данных, а не «из головы» модели.
            if (runKnowledge(phrase, logId)) return

            // Локальная модель (профиль Full) стоит ВЫШЕ поиска: иначе любой
            // «фактический» вопрос уходит в SearchOffer и до llama не доходит.
            // Поиск — запасной путь, когда модель не ответила (Lite или таймаут).
            if (llmRouter.enabled && llmModels.isReady()) {

                status.text = "Думаю..."
                result.text = ""

                if (!llmEngine.isLoaded() && llmEngine.isLoading) {
                    mainScreen.setOrb(OrbState.MODEL_LOADING)
                    mainScreen.setModelLoading(true, llmEngine.loadProgress())
                    mainHandler.removeCallbacks(modelStateTick)
                    mainHandler.postDelayed(modelStateTick, MODEL_TICK_MS)
                } else {
                    // Модель может думать до 20 с: не держим кнопку «слушающей».
                    mainScreen.setOrb(OrbState.THINKING)
                }

                // Стриминг: модель отдаёт предложения по мере готовности и они
                // сразу уходят в TTS (queueAdd) — первый звук через секунды.
                // answerStream сам дождётся загрузки модели после простоя.
                val streamTts: TtsEngine? = when {
                    piperTts.isReady() -> piperTts
                    androidTts.isReady() -> androidTts
                    else -> null
                }

                // Копим ответ модели, чтобы после стриминга показать его в ленте.
                val streamingReply = StringBuilder()

                val streamStarted = streamTts != null &&
                    llmRouter.canAskAfterLoad(dispatched.command) &&
                    llmRouter.answerStream(
                        dispatched.command,
                        phrase,
                        streamTts,
                        onSentence = { sentence ->
                            synchronized(streamingReply) {
                                if (streamingReply.isNotEmpty()) streamingReply.append(' ')
                                streamingReply.append(sentence)
                            }
                        },
                        onFirstSentenceReady = { _ ->
                            // Лог «первое предложение» уже печатает роутер.
                            UiCall.call(this) ui@{
                                status.text = "Говорю (стриминг)"
                                mainScreen.setOrb(OrbState.SPEAKING)
                            }
                        },
                        onResult = { chars, sentences ->
                            onLog("llm: всего $chars символов, $sentences предложений")
                            if (sentences > 0) {
                                // Ответ модели в ленту: до v57 стриминг озвучивался,
                                // но в чате ничего не появлялось.
                                UiCall.call(this) ui@{
                                    if (!isDestroyed) {
                                        chatFeed.add(
                                            false,
                                            streamingReply.toString()
                                        )
                                        mainScreen.setLines(chatFeed.all())
                                    }
                                }
                            }
                            if (sentences == 0) {
                                // Модель не ответила ни одним предложением —
                                // честный фолбэк, а не тишина.
                                UiCall.call(this) ui@{
                                    status.text = "Модель не ответила"
                                    unknownFallback(phrase)
                                }
                            }
                        }
                    )

                if (streamStarted) {
                    showNotThis(logId)
                    understandingLog.update(logId, "llm-stream")
                    return
                }

                llmRouter.answerAsync(dispatched.command, phrase) { llmAnswer ->

                    // Модель отвечает через секунды: экран к тому моменту может быть мёртв.
                    UiCall.call(this) ui@{

                        if (llmAnswer != null) {

                            understandingLog.update(logId, "llm")

                            status.text = "Ответ модели"
                            result.text = llmAnswer

                            speak(llmAnswer)

                            showNotThis(logId)

                        } else if (type == QuestionClassifier.Type.FACTUAL && SearchOffer.canOffer()) {

                            // Модель промолчала — честно предлагаем поиск.
                            val clean = SearchOffer.cleanUp(phrase)

                            SearchOffer.ask(clean)

                            val offer = factualOffers.random()

                            status.text = "Предложил поиск"
                            result.text = offer

                            speak(offer)

                            showNotThis(logId)

                        } else {
                            unknownFallback(phrase)
                        }
                    }
                }

                return
            }

            if (type == QuestionClassifier.Type.FACTUAL && SearchOffer.canOffer()) {

                val clean = SearchOffer.cleanUp(phrase)

                SearchOffer.ask(clean)

                val offer = factualOffers.random()

                status.text = "Предложил поиск"
                result.text = offer

                speak(offer)

                showNotThis(logId)

                return
            }

            unknownFallback(phrase)

            // Не FACTUAL, модель молчит: честные варианты без «я услышал».
            unknownFallback(phrase)

            return
        }

        if (dispatched.command is AssistantCommand.Clarify) {
            conversationManager.startMusicClarification()
        }

        executeLogged(
            phrase,
            dispatched.resolved,
            dispatched.confidence.name,
            dispatched.command
        )
    }

    // Выполнение через реестр с записью в журнал понимания.
    private fun executeLogged(
        phrase: String,
        resolved: String,
        confidence: String,
        command: AssistantCommand
    ) {

        val logId = understandingLog.add(phrase, resolved, confidence)

        val actionResult = executorRegistry.execute(
            CommandDispatcher.toAction(command)
        )

        understandingLog.update(
            logId,
            if (actionResult.handled) actionResult.executorId else null
        )

        status.text = actionResult.status

        when {
            actionResult.spoken.isNotBlank() -> speak(actionResult.spoken)

            !actionResult.handled ->
                speak("Пока я не умею выполнять эту команду.")

            // Молчаливое действие (открыл приложение) — сфера в покой.
            else -> mainScreen.setOrb(OrbState.IDLE)
        }

        currentLogId = logId
        mainScreen.setNotThisVisible(true)
    }

    // База фактов → поиск Википедии → модель. Модель НЕ разбирает вопрос к базе.
    // Сеть (Википедия, пересказ) — только в фоновом потоке: на главном
    // Android бросает NetworkOnMainThreadException.
    // true — запрос забрали (ответ придёт в ленту), дальше идти не надо.
    private fun runKnowledge(phrase: String, logId: Long): Boolean {

        // 3. Разбор kind + основа — 0,01 с, чистый Kotlin (можно на главном).
        val parsed = QueryParser.parse(phrase)

        val base = factsBase ?: FactsBase(
            this,
            onLog = { message -> android.util.Log.w("BRAT", message) }
        ).also { factsBase = it }

        // 4. База фактов — 1 мс, но и её держим вне главного потока:
        // лишние 10 мс на UI ни к чему.
        Thread({

            val baseAnswer = try {
                base.answer(parsed)
            } catch (e: Exception) {
                onLog("facts: сбой (${e.message})")
                Answer.NotFound
            }

            if (baseAnswer is Answer.Found) {
                // Готовая фраза из базы — модель НЕ зовём.
                UiCall.call(this) ui@{
                    understandingLog.update(logId, "facts")
                    status.text = "Ответ из базы"
                    result.text = baseAnswer.text
                    speak(baseAnswer.text)
                    showNotThis(logId)
                }
                return@Thread
            }

            // До решения «отвечает модель» проверяем, можно ли её вообще спросить:
            // иначе в логе было «отвечает модель» и дальше тишина (задание 02.01.27).
            val reason = llmRouter.refuseReason()
            val modelUsable = reason.isEmpty()

            if (!modelUsable) {
                onLog("llm: canAsk=false ($reason) → поиск|отказ")
            }

            // 5. Поиск — только для фактических вопросов. Без мозга нефилософский
            // вопрос некому пересказать — идём в поиск, чтобы не молчать.
            if (!SearchGate.isFactual(phrase)) {

                if (modelUsable) {
                    onLog("wiki: не фактический вопрос — отвечает модель")
                    askModelFallback(phrase, logId)
                    return@Thread
                }

                val fallbackText = try {
                    wikiSearch.extract(parsed.entity.ifBlank { phrase })
                } catch (e: Exception) {
                    onLog("wiki: сбой (${e.message})")
                    null
                }

                UiCall.call(this) ui@{

                    chatFeed.add(false, "Мозг не загружен: $reason")

                    if (fallbackText != null) {
                        onLog("wiki: отвечаю началом статьи без модели")
                        understandingLog.update(logId, "wiki-raw")
                        status.text = "Ответ из поиска"
                        result.text = fallbackText.take(400)
                        speak(fallbackText.take(220).substringBeforeLast('.'))
                    } else {
                        status.text = "Мозг не загружен"
                        mainScreen.setOrb(OrbState.IDLE)
                        speak("Мозг не загружен: $reason")
                    }

                    mainScreen.setLines(chatFeed.all())
                }

                return@Thread
            }

            val text = try {
                wikiSearch.extract(parsed.entity.ifBlank { phrase })
            } catch (e: Exception) {
                onLog("wiki: сбой (${e.message})")
                null
            }

            if (text == null) {
                // Нет статьи или сеть не ответила — слово отдаём модели-ответчику,
                // если она вообще доступна.
                if (!modelUsable) {
                    onLog("llm: canAsk=false ($reason) → отказ")
                    UiCall.call(this) ui@{
                        chatFeed.add(false, "Мозг не загружен: $reason")
                        mainScreen.setLines(chatFeed.all())
                        status.text = "Мозг не загружен"
                        mainScreen.setOrb(OrbState.IDLE)
                        speak("Мозг не загружен: $reason")
                    }
                    return@Thread
                }
                onLog("wiki: ответа нет — отвечает модель")
                UiCall.call(this) ui@{
                    understandingLog.update(logId, "wiki-none")
                    status.text = "Думаю..."
                }
                askModelFallback(phrase, logId)
                return@Thread
            }

            // 6. Пересказ: короткий ответ как есть, без «подробнее — поиск».
            val summary = llmEngine.ask(
                wikiSearch.answerPrompt(phrase, text),
                maxTokens = LlamaEngine.MAX_TOKENS
            )

            val clean = com.bratai.assistant.llm.SystemPrompt.clean(summary)

            UiCall.call(this) ui@{

                if (clean.isBlank() || clean.contains("нет точного ответа", ignoreCase = true)) {
                    // Модель не пересказала (таймаут/зависание) — читаем начало статьи
                    // как есть: лучше факт из Википедии, чем тишина.
                    val fallback = text.take(220).substringBeforeLast('.').let {
                        if (it.length > 60) "$it." else text.take(220)
                    }

                    onLog("wiki: пересказа нет — озвучиваю начало статьи")

                    understandingLog.update(logId, "wiki-raw")
                    status.text = "Ответ из поиска"
                    result.text = text.take(400)
                    speak(fallback)
                    showNotThis(logId)

                    return@ui
                }

                understandingLog.update(logId, "wiki")
                status.text = "Ответ из поиска"
                result.text = clean
                speak(clean)
                showNotThis(logId)
            }

        }, "brat-kb").apply { isDaemon = true }.start()

        // Фразу забрали: ответ (база, поиск или модель) придёт из потока.
        return true
    }

    // Ответ модели-ответчика — общий фолбэк, когда ни база, ни поиск не справились.
    // Вызывается и из фонового потока базы: UiCall вернёт нас на главный.
    private fun askModelFallback(phrase: String, logId: Long) {

        // Метод зовётся и из потока "brat-kb": всё, что трогает экран, — через UiCall.
        UiCall.call(this) ui@{

            if (!llmRouter.enabled || !llmModels.isReady()) {
                unknownFallback(phrase)
                return@ui
            }

            if (!llmEngine.isLoaded() && llmEngine.isLoading) {
                mainScreen.setOrb(OrbState.MODEL_LOADING)
                mainScreen.setModelLoading(true, llmEngine.loadProgress())
                mainHandler.removeCallbacks(modelStateTick)
                mainHandler.postDelayed(modelStateTick, MODEL_TICK_MS)
            } else {
                mainScreen.setOrb(OrbState.THINKING)
            }

            startModelAnswer(phrase, logId)
        }
    }

    // Сам вызов модели — уже на главном потоке.
    private fun startModelAnswer(phrase: String, logId: Long) {

        val streamTts: TtsEngine? = when {
            piperTts.isReady() -> piperTts
            androidTts.isReady() -> androidTts
            else -> null
        }

        if (streamTts != null && llmRouter.canAskAfterLoad(
                AssistantCommand.Unknown(phrase)
            )
        ) {
            val streamingReply = StringBuilder()

            val started = llmRouter.answerStream(
                AssistantCommand.Unknown(phrase),
                phrase,
                streamTts,
                onSentence = { sentence ->
                    synchronized(streamingReply) {
                        if (streamingReply.isNotEmpty()) streamingReply.append(' ')
                        streamingReply.append(sentence)
                    }
                },
                onFirstSentenceReady = { _ ->
                    // Лог «первое предложение» уже печатает роутер.
                    UiCall.call(this) ui@{
                        status.text = "Говорю (стриминг)"
                        mainScreen.setOrb(OrbState.SPEAKING)
                    }
                },
                onResult = { chars, sentences ->
                    onLog("llm: всего $chars символов, $sentences предложений")
                    if (sentences > 0) {
                        val reply = streamingReply.toString()
                        UiCall.call(this) ui@{
                            chatFeed.add(false, reply)
                            mainScreen.setLines(chatFeed.all())
                        }
                    } else {
                        UiCall.call(this) ui@{
                            status.text = "Модель не ответила"
                            unknownFallback(phrase)
                        }
                    }
                }
            )

            if (started) {
                showNotThis(logId)
                return
            }
        }

        llmRouter.answerAsync(AssistantCommand.Unknown(phrase), phrase) { llmAnswer ->
            UiCall.call(this) ui@{
                if (llmAnswer != null) {
                    status.text = "Ответ модели"
                    result.text = llmAnswer
                    speak(llmAnswer)
                    showNotThis(logId)
                } else {
                    unknownFallback(phrase)
                }
            }
        }
    }

    // Кнопка «Не то» привязывается к последней записи журнала.
    private fun showNotThis(logId: Long) {
        currentLogId = logId
        mainScreen.setNotThisVisible(true)
    }

    // Проверка доступа к уведомлениям: сервис должен быть включён системно.
    private fun hasNotificationAccess(): Boolean {

        val enabled = android.provider.Settings.Secure.getString(
            contentResolver,
            "enabled_notification_listeners"
        ) ?: return false

        return enabled.contains(packageName)
    }

    // Объяснение «зачем нужен доступ к уведомлениям» при первом запуске.
    private fun maybeShowNotificationExplanation() {

        if (hasNotificationAccess()) {
            return
        }

        val preferences = getSharedPreferences("brat_settings", MODE_PRIVATE)

        if (preferences.getBoolean(KEY_NOTIFICATION_EXPLAINED, false)) {
            return
        }

        preferences.edit()
            .putBoolean(KEY_NOTIFICATION_EXPLAINED, true)
            .apply()

        showNotificationExplanation(force = false)
    }

    private fun showNotificationExplanation(force: Boolean) {

        if (!force && hasNotificationAccess()) {
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Доступ к уведомлениям")
            .setMessage(
                "BRAT нужен доступ к уведомлениям, чтобы отвечать на вопрос " +
                "«что мне пришло» и «что важного». Всё читается на телефоне, " +
                "ничего не отправляется наружу. Без доступа приложение работает как раньше."
            )
            .setPositiveButton("Дать доступ") { _, _ ->
                startActivity(
                    Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                )
            }
            .setNegativeButton("Позже", null)
            .show()
    }

    // Контакты «избранного» для важности уведомлений: имена через запятую.
    private fun loadFavoriteContacts(): List<String> {

        val raw = getSharedPreferences("brat_settings", MODE_PRIVATE)
            .getString(KEY_FAVORITE_CONTACTS, "") ?: ""

        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    // Вопрос подтверждения перед действием без отмены.
    private fun askScenarioConfirmation(
        step: ScenarioStep,
        remaining: List<ScenarioStep>,
        logId: Long
    ) {

        pendingScenario = remaining
        pendingScenarioLogId = logId

        val question = when (val action = step.action) {

            is Action.SetAlarm ->
                "Поставить будильник на %02d:%02d?".format(
                    action.hour,
                    action.minute
                )

            is Action.SetTimer ->
                "Запустить таймер?"

            else -> "Подтверждаешь?"
        }

        conversationManager.startConfirmation(question)

        status.text = "Жду подтверждения"

        speak(question)
    }

    // Ответ «да/нет» на подтверждение: продолжаем цепочку или отменяем.
    private fun handleQaOverwriteAnswer(
        choice: ConversationResponse.QaOverwriteChoice
    ) {

        val (id, answer, source) = conversationManager.qaOverwriteData() ?: run {
            status.text = "Отменил"
            return
        }

        when (choice) {

            ConversationResponse.QaOverwriteChoice.REPLACE -> {

                qaMemory.replace(id, listOf(answer), source)

                status.text = "Пару заменил"
                speak("Заменил. Теперь отвечаю: $answer")
            }

            ConversationResponse.QaOverwriteChoice.ADD_VARIANT -> {

                qaMemory.addVariant(id, answer, source)

                status.text = "Вариант добавил"
                speak("Добавил вариант.")
            }

            ConversationResponse.QaOverwriteChoice.KEEP -> {

                status.text = "Оставил как было"
                speak("Оставил как было.")
            }
        }
    }

    private fun handleConfirmationAnswer(confirmed: Boolean) {

        val remaining = pendingScenario
        val logId = pendingScenarioLogId

        pendingScenario = null
        pendingScenarioLogId = null

        if (!confirmed || remaining == null || remaining.isEmpty()) {

            status.text = "Отменил"
            speak("Хорошо, не ставлю")

            logId?.let { id -> showNotThis(id) }

            return
        }

        val outcome = scenarioRunner.run(
            remaining,
            confirmedFirst = true,
            askConfirmation = { step, stillRemaining ->
                askScenarioConfirmation(
                    step,
                    stillRemaining,
                    logId ?: -1L
                )
            },
            report = { text -> speak(text, queueAdd = true) }
        )

        logId?.let { id ->

            val executedIds = outcome.results
                .mapNotNull { it.executorId }
                .joinToString(",")

            understandingLog.update(
                id,
                if (outcome.paused) "ожидает подтверждения" else executedIds
            )

            if (!outcome.paused) {
                showNotThis(id)
            }
        }
    }

    // Диалог поправки: сохраняем в журнал и обрабатываем как обычную фразу.
    private fun showCorrectionDialog(logId: Long) {

        val input = EditText(this).apply {
            hint = "как ты хотел сказать?"
        }

        AlertDialog.Builder(this)
            .setTitle("Не то")
            .setView(input)
            .setPositiveButton("Сказать заново") { _, _ ->

                val correction = input.text.toString().trim()

                if (correction.isNotEmpty()) {

                    understandingLog.setCorrection(logId, correction)

                    // Отменяем текущий ответ, чтобы не задвоить озвучку.
                    piperTts.stop()
                    androidTts.stop()

                    conversationMemory.addUserMessage(correction)
                    result.text = "Ты сказал: $correction"

                    previousPhrase = lastPhrase
                    lastPhrase = correction

                    handlePhrase(correction)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun getMemoryResponse(phrase: String): String? {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        val memoryQuestions = listOf(
            "что мы обсуждали",
            "что обсуждали",
            "о чем мы говорили",
            "о чем мы общались",
            "о чем был разговор",
            "о чем был последний разговор",
            "что было в разговоре",
            "напомни наш разговор",
            "напомни последний разговор",
            "последний разговор"
        )

        val isMemoryQuestion = memoryQuestions.any {
            text.contains(it)
        }

        if (!isMemoryQuestion) {
            return null
        }

        val history = conversationMemory.getRecentHistory()

        // Убираем текущий вопрос из истории.
        val previousHistory =
            if (
                history.lastOrNull()?.role == ConversationRole.USER &&
                history.lastOrNull()?.text == phrase
            ) {
                history.dropLast(1)
            } else {
                history
            }

        if (previousHistory.isEmpty()) {
            return "Мы ещё ничего не обсуждали. Наша история пока пуста."
        }

        val recentEntries = previousHistory.takeLast(6)

        val rememberedMessages = recentEntries.mapNotNull { entry ->

            when (entry.role) {

                ConversationRole.USER ->
                    "Ты сказал: ${entry.text}"

                ConversationRole.ASSISTANT ->
                    "Я ответил: ${entry.text}"
            }
        }

        if (rememberedMessages.isEmpty()) {
            return "Пока мне нечего вспомнить."
        }

        return "Вот о чём мы говорили. " +
            rememberedMessages.joinToString(". ")
    }

    // Старые три режима → один тумблер. «Постоянно» → включаем сразу,
    // «на экране» → один раз спрашиваем.

    private fun startListening() {

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                requestCode
            )
            return
        }

        // Модель одна и вшита: GigaAM-v3 (offline nemo_ctc). Выбора и скачивания нет.
        if (!sherpaEngine.isAvailable()) {
            android.util.Log.w("BRAT", "stt: модели нет (" + sherpaEngine.modelPath() + ")")
            chatFeed.add(false, "Модель не загружена")
            mainScreen.setLines(chatFeed.all())
            status.text = "Модель не загружена"
            mainScreen.setOrb(OrbState.IDLE)
            return
        }

        // Загрузка — только в фоне; тап во время загрузки игнорируется (ANR недопустим).
        if (!sherpaEngine.isLoaded()) {

            if (sherpaEngine.isLoading()) return

            engineLoading = true
            status.text = "Загружаю модель (305 МБ)…"

            // Статус по времени: каждые 2 с «Загружаю модель (305 МБ)… N с».
            val startedAt = System.currentTimeMillis()
            val ticker = Thread {
                while (engineLoading) {
                    Thread.sleep(2000)
                    val seconds = (System.currentTimeMillis() - startedAt) / 1000
                    UiCall.call(this) ui@{ status.text = "Загружаю модель (305 МБ)… $seconds с" }
                }
            }.apply { isDaemon = true; start() }

            sherpaEngine.loadModelAsync { ready ->
                UiCall.call(this) ui@{
                    engineLoading = false
                    if (ready) {
                        startListening()
                    } else {
                        status.text = sherpaEngine.loadError().ifEmpty { "Модель не загрузилась" }
                        chatFeed.add(false, status.text.toString())
                        mainScreen.setLines(chatFeed.all())
                        mainScreen.setOrb(OrbState.IDLE)
                    }
                }
            }

            return
        }

        sherpaEngine.startListening(
            onPartial = { partial ->
                UiCall.call(this) ui@{ mainScreen.setLivePartial(partial) }
            },
            onFinal = { phrase -> UiCall.call(this) ui@{ onPhraseRecognized(phrase) } },
            onError = { message -> UiCall.call(this) ui@{ onErrorReceived(message) } }
        )

        listeningActive = true
        mainScreen.setOrb(OrbState.LISTENING)
    }

    private fun stopListening() {

        sherpaEngine.stop()

        listeningActive = false
        cancelPendingListen()

        // Ободок и живой текст — в покой: иначе после тапа «стоп» кнопка
        // продолжит пульсировать как «слушаю».
        mainScreen.setLivePartial(null)
        mainScreen.setOrb(OrbState.IDLE)
    }


    // Цикл «только на экране»: перезапуск распознавания с паузой.

    private fun cancelPendingListen() {
        mainHandler.removeCallbacks(speechWatchdog)
    }

    private fun vibrate() {

        @Suppress("DEPRECATION")
        val vibrator = getSystemService(VIBRATOR_SERVICE) as android.os.Vibrator

        vibrator.vibrate(
            android.os.VibrationEffect.createOneShot(
                120,
                android.os.VibrationEffect.DEFAULT_AMPLITUDE
            )
        )
    }

    // Команда с активатором: убираем «брат» и ведём как обычную фразу.
    private fun handleWakeCommand(phrase: String) {

        val command = WakeWordDetector.stripActivator(phrase) ?: return

        val spoken = if (command.isBlank()) phrase else command

        result.text = "Ты сказал: $spoken"
        status.text = "Команда распознана"
        previousPhrase = lastPhrase
        lastPhrase = spoken

        conversationMemory.addUserMessage(spoken)

        handlePhrase(spoken)

        // Непрерывный цикл живёт в службе.
    }

    // Настройка прослушивания: три состояния.



    private fun speak(
        text: String,
        remember: Boolean = true,
        queueAdd: Boolean = false
    ) {

        if (remember) {
            conversationMemory.addAssistantMessage(text)

            // Лента: ответ ассистента появляется снизу, старые уезжают в градиент.
            UiCall.call(this) ui@{
                chatFeed.add(false, text)
                mainScreen.setLines(chatFeed.all())
            }
        }

        // Голосом — не больше 120 символов (≈9 с синтеза). Полный текст остаётся
        // в пузыре на экране: раньше 293 символа давали 20 с озвучки.
        // Задание 02.01.27: без этого не видно, что именно уходит в озвучку.
        onLog("tts: текст=\"${text.take(200)}\"")

        val spokenText = SpeechLimit.cut(text)

        if (spokenText != text) {
            onLog("tts: озвучиваю ${spokenText.length} символов (полный текст ${text.length})")
        }

        val engine: TtsEngine = if (piperTts.isReady()) piperTts else androidTts

        lastSpokenPhrase = spokenText

        // Пока говорим — микрофон молчит, иначе услышим сами себя.
        if (listeningActive) {
            sherpaEngine.stop()
            cancelPendingListen()
            suspendedForSpeech = true
            listeningActive = false

            // Страховка: если TTS не начнёт/не закончит (сеть отвалилась),
            // микрофон всё равно вернётся через 10 секунд.
            mainHandler.removeCallbacks(speechWatchdog)
            mainHandler.postDelayed(speechWatchdog, 10000)
        }

        if (engine.isReady()) {
            mainScreen.setOrb(OrbState.SPEAKING)
            engine.speak(spokenText, queueAdd)
        } else if (androidTts.isReady()) {
            mainScreen.setOrb(OrbState.SPEAKING)
            androidTts.speak(spokenText, queueAdd)
        } else {
            status.text = "Голос недоступен"
            mainScreen.setOrb(OrbState.IDLE)
            resumeAfterSpeech()
        }
    }

    // Слоты для динамических реплик: только то, что доступно без сети.
    private fun buildDynamicSlots(): Map<String, String> {

        val slots = HashMap<String, String>()

        val (timeKey, timeValue) = DynamicPhrases.slotTime(
            java.time.LocalTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            )
        )

        slots[timeKey] = timeValue

        val (dateKey, dateValue) = DynamicPhrases.slotDate(
            java.text.SimpleDateFormat("d MMMM, EEEE", DynamicPhrases.ruLocale())
                .format(java.util.Date())
        )

        slots[dateKey] = dateValue

        try {
            val batteryManager = getSystemService(BATTERY_SERVICE) as android.os.BatteryManager

            val percent = batteryManager.getIntProperty(
                android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY
            )

            if (percent > 0) {
                val (batteryKey, batteryValue) = DynamicPhrases.slotBattery(percent)

                slots[batteryKey] = batteryValue
            }
        } catch (e: Exception) {
            // Заряд недоступен — слот просто не заполнен.
        }

        val (factsKey, factsValue) = DynamicPhrases.slotFacts(longTermMemory.getAll().size)

        slots[factsKey] = factsValue

        return slots
    }

    // Голос закончился — сфера в покой, прослушивание возобновляется.
    private fun onSpeechDone() {

        UiCall.call(this) ui@{
            mainHandler.removeCallbacks(speechWatchdog)
            suspendedForSpeech = false
            lastSpeechDoneAt = System.currentTimeMillis()

            mainScreen.setOrb(OrbState.IDLE)

            if (!listeningActive) {
            }

            resumeAfterSpeech()
        }
    }

    // Эхо? Фраза совпадает с фрагментом только что произнесённого ответа.
    private fun isEchoOfOwnAnswer(phrase: String): Boolean {

        val said = phrase.trim().lowercase()

        if (said.length < 4) {
            return false
        }

        if (said.contains("я услышал") || said.contains("не умею выполнять")) {
            return true
        }

        if (lastSpokenPhrase.length < 12) {
            return false
        }

        val spoken = lastSpokenPhrase.lowercase()

        return spoken.contains(said) || said.contains(spoken)
    }

    // Разбудить службу прослушивания (после эха или речи).

    private fun resumeAfterSpeech() {

        if (!suspendedForSpeech) {
            return
        }

        suspendedForSpeech = false

        // Микрофон включается с задержкой: гасим хвост речи и реверберацию.
    }

    // Честный ответ, когда ни правила, ни модель не помогли.
    private fun unknownFallback(phrase: String) {

        status.text = "Команда не распознана"
        result.text = ""

        val reply = unknownReplies.random()

        // Если реплика сама предлагает поиск — состояние должно быть живым,
        // иначе «открой» в ответ ни к чему не приведёт.
        if (reply.contains("поиск") && SearchOffer.canOffer()) {
            SearchOffer.ask(SearchOffer.cleanUp(phrase))
        }

        speak(reply)
    }

    // Профиль Lite/Full могли переключить на экране «Голос» — подхватываем на возврате.
    private fun syncLlmProfile() {

        val enabled = llmModels.isEnabled()

        llmRouter.enabled = enabled
        llmRouter.modelPath = llmModels.modelFile().absolutePath

        if (enabled && llmModels.isReady() && !llmEngine.isLoaded()) {

            val model = llmModels.modelFile()

            if (model.length() <= LlmModelManager.MAX_LOAD_BYTES) {
                llmEngine.loadAsync(model.absolutePath)
            } else {
                android.util.Log.w(
                    "BRAT",
                    "модель не грузим: ${model.name} ${model.length() / 1024 / 1024} МБ > лимита"
                )
            }
        }

        if (!enabled && llmEngine.isLoaded()) {
            llmEngine.unload()
        }

        refreshModelState()
    }

    // Кнопка показывает состояние «мозга»: грузится (кольцо) / выгружен (пунктир) / обычное.
    private fun refreshModelState() {

        if (llmEngine.isLoading) {

            mainScreen.setOrb(OrbState.MODEL_LOADING)
            mainScreen.setModelLoading(true, llmEngine.loadProgress())

            mainHandler.removeCallbacks(modelStateTick)
            mainHandler.postDelayed(modelStateTick, MODEL_TICK_MS)
            return
        }

        mainScreen.setModelLoading(false)

        if (llmModels.isEnabled() && llmModels.isReady() && !llmEngine.isLoaded()) {
            mainScreen.setOrb(OrbState.MODEL_UNLOADED)
        } else if (!listeningActive && !suspendedForSpeech) {
            mainScreen.setOrb(OrbState.IDLE)
        }
    }

    // Тик прогресса загрузки: пока грузится — обновляем кольцо и подпись.
    private val modelStateTick = object : Runnable {

        override fun run() {

            if (!llmEngine.isLoading) {
                refreshModelState()
                return
            }

            mainScreen.setModelLoading(true, llmEngine.loadProgress())

            if (llmEngine.isLoaded()) {
                refreshModelState()
                return
            }

            mainHandler.postDelayed(this, MODEL_TICK_MS)
        }
    }

    // Проверка простоя модели: раз в полминуты, тихо.
    private val llmIdleCheck = object : Runnable {

        override fun run() {

            try {
                if (llmEngine.unloadIfIdle()) {
                    // Модель выгружена: серое пунктирное кольцо «память свободна».
                    UiCall.call(this@MainActivity) ui@{ refreshModelState() }
                }
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "простой LLM: ${e.message}")
            }

            mainHandler.postDelayed(this, LLM_IDLE_CHECK_MS)
        }
    }

    // Пул runnable'ов (маркер)

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (
            requestCode == this.requestCode &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            startListening()
        } else {
            status.text = "Нужен доступ к микрофону"
        }
    }

    override fun onResume() {
        super.onResume()
        mainScreen.onResumeAnimations()
        syncLlmProfile()
    }

    override fun onPause() {
        mainScreen.onPauseAnimations()
        super.onPause()
    }


    override fun onDestroy() {
        // Страховка эха не нужна: иначе через 10 с она дёрнет View уничтоженной Activity.
        mainHandler.removeCallbacks(llmIdleCheck)
        mainHandler.removeCallbacks(speechWatchdog)
        llmEngine.shutdown()
        appIndex.stop()
        // Оба движка общие: освобождает только владелец — здесь. Экраны этого не делают.
        SpeechEngines.release()
        factsBase?.close()
        androidTts.shutdown()
        super.onDestroy()
    }
}
