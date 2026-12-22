package com.bratai.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.speech.RecognitionMode
import com.bratai.assistant.llm.LlmModelManager
import com.bratai.assistant.speech.sherpa.PiperTtsEngine
import com.bratai.assistant.speech.sherpa.SherpaModelManager
import com.bratai.assistant.speech.sherpa.SherpaRecognizerEngine
import com.bratai.assistant.speech.sherpa.SpeechEngines
import com.bratai.assistant.speech.sherpa.VoiceRepository
import com.bratai.assistant.ui.components.AccentButton
import com.bratai.assistant.ui.components.RowIcon
import com.bratai.assistant.ui.components.SegmentedControl
import com.bratai.assistant.ui.theme.Theme

// Экран «Голос и распознавание»: режимы распознавания и голоса,
// модель офлайн (скачать/удалить) и проверка офлайна.
class SpeechScreen : Activity() {

    private lateinit var modelManager: SherpaModelManager

    private var sherpaEngine: SherpaRecognizerEngine? = null

    private lateinit var statusView: TextView
    private lateinit var modelButton: AccentButton
    private lateinit var modelSubtitle: TextView
    private lateinit var recognitionSegment: SegmentedControl
    private lateinit var voiceSegment: SegmentedControl

    private lateinit var voiceRepository: VoiceRepository

    private lateinit var voiceSubtitle: TextView

    private lateinit var piperTts: PiperTtsEngine

    private lateinit var voiceCard: LinearLayout

    // Строки «скачать» для голосов, которых ещё нет (Ирина, Руслан, Денис).
    private lateinit var pendingVoices: LinearLayout

    private lateinit var llmModels: LlmModelManager

    private lateinit var llmSubtitle: TextView

    private lateinit var llmButton: AccentButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        modelManager = SherpaModelManager(this)
        llmModels = LlmModelManager(this)
        voiceRepository = VoiceRepository(this)
        // Общий на приложение голос: свой экземпляр здесь никогда не освобождался
        // и каждая «Прослушать» поднимала ещё одну модель VITS в памяти.
        piperTts = SpeechEngines.piper(this)

        window.statusBarColor = Color.rgb(10, 11, 13)
        window.navigationBarColor = Color.rgb(10, 11, 13)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(16f), dp(20f), dp(20f))
            setBackgroundColor(Theme.BG)
        }

        val title = TextView(this).apply {
            text = "Голос и распознавание"
            textSize = 24f
            setTextColor(Theme.TEXT)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(6f), 0, dp(14f))
        }

        root.addView(title)

        root.addView(sectionLabel("Распознавание"))

        recognitionSegment = SegmentedControl(this, listOf("Авто", "Облако", "Офлайн")).apply {
            select(currentRecognitionMode().ordinal, notify = false)
            onSelected = { index ->

                val mode = RecognitionMode.entries[index]

                getSharedPreferences("brat_settings", MODE_PRIVATE)
                    .edit()
                    .putInt("recognition_mode", RecognitionMode.toNumber(mode))
                    .apply()

                statusView.text = "Распознавание: " + listOf("авто", "облако", "офлайн")[index]
            }
        }

        root.addView(recognitionSegment)

        root.addView(sectionLabel("Голос", topMargin = 18))

        voiceCard = card()
        val voiceRow = row()

        voiceRow.addView(RowIcon(this, R.drawable.ic_speaker), rowIconParams())

        voiceSubtitle = TextView(this).apply {
            textSize = 14f
            setTextColor(Theme.TEXT)
        }

        voiceRow.addView(
            voiceSubtitle,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        voiceRow.addView(
            AccentButton(this, "Прослушать").apply {
                onTap = { onPreviewVoice() }
            }
        )

        voiceCard.addView(voiceRow)

        val voicesRow = row()

        voiceSegment = SegmentedControl(this, emptyList()).apply {
            onSelected = { index -> onVoiceSelected(index) }
        }

        voicesRow.addView(voiceSegment)

        voicesRow.addView(
            AccentButton(this, "Скачать").apply {
                onTap = { onVoiceDownload() }
            }
        )

        voiceCard.addView(voicesRow)

        // Отдельная строка на каждый неготовый голос: иконка скачивания + кнопка.
        // Раньше была одна кнопка «Скачать» на выбранный голос, а «Ирина/Руслан/Денис»
        // помечались только точкой в названии — скачивать было неочевидно.
        pendingVoices = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        voiceCard.addView(pendingVoices)

        root.addView(voiceCard)

        root.addView(sectionLabel("Модель офлайн", topMargin = 18))

        val modelCard = card()
        val modelRow = row()

        modelRow.addView(RowIcon(this, R.drawable.ic_download), rowIconParams())

        modelSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
        }

        modelSubtitle.setPadding(0, dp(2f), 0, 0)

        val modelTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        modelTexts.addView(
            TextView(this).apply {
                text = "Модель распознавания (Sherpa-ONNX)"
                textSize = 15f
                setTextColor(Theme.TEXT)
            }
        )
        modelTexts.addView(modelSubtitle)

        modelRow.addView(
            modelTexts,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        modelButton = AccentButton(this, "Скачать").apply {
            onTap = { onModelButton() }
        }

        modelRow.addView(modelButton)
        modelCard.addView(modelRow)

        // Второй путь: установка из файла, скачанного на компьютере.
        val importRow = row()

        importRow.addView(RowIcon(this, R.drawable.ic_journal), rowIconParams())

        importRow.addView(
            TextView(this).apply {
                text = "Установить из файла (zip)"
                textSize = 15f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        importRow.addView(
            AccentButton(this, "Выбрать").apply {
                onTap = { pickModelFile() }
            }
        )

        modelCard.addView(importRow)

        root.addView(modelCard)

        // Подсказка: какая модель нужна и где взять.
        root.addView(
            TextView(this).apply {
                text = "Нужна модель: zipformer-small-ru, 5 файлов, ~95 МБ.\n" +
                    "Кнопка «Скачать» тянет их напрямую; «Установить из папки» берёт файлы с телефона."
                textSize = 12.5f
                setTextColor(Theme.TEXT_SECONDARY)
                setPadding(0, dp(10f), 0, 0)
            }
        )

        root.addView(
            AccentButton(this, "Скопировать прямую ссылку").apply {
                onTap = { copyModelLink() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8f) }
        )

        root.addView(sectionLabel("Распознавание", topMargin = 18))

        val commandsCard = card()
        val commandsRow = row()

        commandsRow.addView(RowIcon(this, R.drawable.ic_clock), rowIconParams())

        commandsRow.addView(
            TextView(this).apply {
                text = "Распознавание: потоковое"
                textSize = 15f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        commandsCard.addView(commandsRow)
        root.addView(commandsCard)

        root.addView(sectionLabel("Мозг (профиль Full)", topMargin = 18))

        val llmCard = card()
        val llmRow = row()

        llmRow.addView(RowIcon(this, R.drawable.ic_shield), rowIconParams())

        llmSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT)
        }

        llmRow.addView(
            llmSubtitle,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        llmCard.addView(llmRow)

        val llmButtons = row()

        llmButton = AccentButton(this, "Скачать мозг").apply {
            onTap = { if (llmModels.isReady()) onLlmDelete() else onLlmDownload() }
        }

        llmButtons.addView(llmButton)

        llmButtons.addView(
            AccentButton(this, "Профиль").apply {
                onTap = { onLlmToggleProfile() }
            }
        )

        llmCard.addView(llmButtons)

        val llmOther = row()

        // Своя модель: любая GGUF с телефона (GGUF-файл через системный выбор).
        llmOther.addView(
            AccentButton(this, "Своя GGUF").apply {
                onTap = { pickLlmFile() }
            }
        )

        // Переключение между уже скачанными моделями в папке.
        llmOther.addView(
            AccentButton(this, "Выбрать из скачанных").apply {
                onTap = { onLlmPickInstalled() }
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(8f) }
        )

        llmCard.addView(llmOther)

        root.addView(llmCard)

        root.addView(
            TextView(this).apply {
                text = "Профиль Lite — только правила и словарь (по умолчанию). " +
                    "Full — плюс локальная модель Qwen2.5-1.5B Q4_K_M (~1,1 ГБ), она отвечает, " +
                    "когда правила не поняли фразу. Можно поставить свою GGUF кнопкой «Своя GGUF» " +
                    "и переключаться между скачанными моделями."
                textSize = 12.5f
                setTextColor(Theme.TEXT_SECONDARY)
                setPadding(0, dp(8f), 0, 0)
            }
        )

        root.addView(sectionLabel("Проверка", topMargin = 18))

        val checkCard = card()
        val checkRow = row()

        checkRow.addView(RowIcon(this, R.drawable.ic_speaker), rowIconParams())

        checkRow.addView(
            TextView(this).apply {
                text = "Проверить офлайн"
                textSize = 15f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        checkRow.addView(
            AccentButton(this, "Проверить").apply {
                onTap = { onCheckOffline() }
            }
        )

        checkRow.addView(
            AccentButton(this, "30 фраз").apply {
                onTap = {

                    startActivity(
                        android.content.Intent(
                            this@SpeechScreen,
                            UnderstandingCheckScreen::class.java
                        )
                    )
                }
            }
        )

        checkCard.addView(checkRow)
        root.addView(checkCard)

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(0, dp(14f), 0, 0)
        }

        root.addView(statusView)

        val scroll = ScrollView(this).apply {
            addView(root)
            isFillViewport = true
        }

scroll.fitsSystemWindows = true

        setContentView(scroll)

        refreshModelRow()
    }

    override fun onResume() {
        super.onResume()
        refreshModelRow()
        recognitionSegment.select(currentRecognitionMode().ordinal, notify = false)
        refreshVoices()
        refreshLlmRow()
    }

    private fun currentRecognitionMode(): RecognitionMode {
        return RecognitionMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("recognition_mode", RecognitionMode.DEFAULT)
        )
    }

    // --- Голоса Piper ---

    private fun refreshVoices() {

        val voices = voiceRepository.voices()
        if (voices.isEmpty()) {
            voiceSubtitle.text = "Голоса не найдены"
            return
        }

        val titles = voices.map { voice -> voice.title }

        val selected = voiceRepository.selectedVoice()?.id ?: VoiceRepository.DEFAULT_VOICE
        val index = voices.indexOfFirst { it.id == selected }.coerceAtLeast(0)

        voiceSegment.setItems(titles)
        voiceSegment.select(index, notify = false)

        val voice = voices[index]
        val installed = voiceRepository.isInstalled(voice)

        voiceSubtitle.text = voice.title + " · " + voiceRepository.sizeText(voice) +
            if (installed) " · на месте" else " · нужно скачать"

        // Строки скачивания для голосов, которых нет. Пересобираем каждый раз:
        // после загрузки строка этого голоса должна исчезнуть.
        pendingVoices.removeAllViews()

        for (item in voices) {

            if (voiceRepository.isInstalled(item)) continue

            val pendingRow = row()

            pendingRow.addView(RowIcon(this, R.drawable.ic_download), rowIconParams())

            pendingRow.addView(
                TextView(this).apply {
                    text = item.title + " · " + voiceRepository.sizeText(item)
                    textSize = 14f
                    setTextColor(Theme.TEXT)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(14f) }
            )

            pendingRow.addView(
                AccentButton(this, "Скачать").apply {
                    onTap = { onVoiceDownload(item) }
                }
            )

            pendingRow.setPadding(0, dp(6f), 0, 0)
            pendingVoices.addView(pendingRow)
        }
    }

    private fun onVoiceSelected(index: Int) {

        val voices = voiceRepository.voices()
        val voice = voices.getOrNull(index) ?: return

        if (!voiceRepository.isInstalled(voice)) {
            statusView.text = "Голос «" + voice.title + "» ещё не скачан — нажми «Скачать»"
            refreshVoices()
            return
        }

        voiceRepository.select(voice.id)
        piperTts.switchVoice()
        piperTts.warmUp()
        statusView.text = "Голос: " + voice.title
        refreshVoices()
    }

    private fun onVoiceDownload() {
        onVoiceDownload(voiceRepository.selectedVoice() ?: return)
    }

    private fun onVoiceDownload(voice: VoiceRepository.PiperVoice) {

        if (voiceRepository.isInstalled(voice)) {
            statusView.text = "Голос «" + voice.title + "» уже на месте"
            return
        }

        statusView.text = "Скачиваю голос " + voice.title + "..."
        voiceSubtitle.text = voice.title + " · скачиваю 0%"

        // Сеть — только в фоне: на главном потоке HttpURLConnection падает
        // с NetworkOnMainThreadException (в логе было «скачивание ...: null»).
        Thread({
        voiceRepository.download(
            voice = voice,
            onProgress = { percent ->
                runOnUiThread {
                    val text = voice.title + " · " + (if (percent >= 0) "качаю $percent%" else "качаю ${-percent} МБ")
                    statusView.text = text
                    voiceSubtitle.text = text
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    statusView.text = message
                    if (ok) {
                        // Скачанный голос выбираем сразу — иначе качал Ирину, а остался Дмитрий.
                        voiceRepository.select(voice.id)
                        piperTts.switchVoice()
                        piperTts.warmUp()
                    } else {
                        voiceSubtitle.text = voice.title + " · " + message
                    }
                    refreshVoices()
                }
            }
        )
        }, "brat-voice-dl").start()
    }

    private fun onPreviewVoice() {

        val voice = voiceRepository.selectedVoice()

        if (voice == null || !voiceRepository.isInstalled(voice)) {
            statusView.text = "Сначала скачай голос"
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            statusView.text = "Нужен доступ к микрофону"
            return
        }

        val piper = piperTts

        statusView.text = "Проверяю голос..."

        Thread({
            val ready = piper.prepare()
            runOnUiThread {
                if (!ready) {
                    statusView.text = "Голос не поднялся"
                    return@runOnUiThread
                }

                val phrase = "Это " + voice.title.substringBefore(' ') + ". Слышно хорошо?"
                statusView.text = "Говорю: " + phrase
                piper.speak(phrase, queueAdd = false)
            }
        }, "brat-voice-preview").start()
    }

    // --- Мозг (LLM) ---

    private fun refreshLlmRow() {

        val enabled = llmModels.isEnabled()
        val ready = llmModels.isReady()

        llmSubtitle.text = when {
            enabled && ready -> "Профиль Full · мозг на месте (" + llmModels.sizeText() + ")"
            enabled && !ready -> "Профиль Full · мозг не скачан (~1,1 ГБ, Q4_K_M)"
            ready -> "Профиль Lite · мозг скачан, но выключен"
            else -> "Профиль Lite · без модели"
        }

        llmButton.setLabel(if (ready) "Удалить мозг" else "Скачать мозг")

        if (ready) {
            llmSubtitle.text = llmSubtitle.text.toString() + " · " + llmModels.modelFile().name
        }
    }

    // Системный выбор файла: любая GGUF-модель с телефона.
    private fun pickLlmFile() {

        val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        startActivityForResult(
            android.content.Intent.createChooser(intent, "Выбери GGUF-модель"),
            REQUEST_PICK_LLM
        )
    }

    // Выбор между уже скачанными моделями.
    private fun onLlmPickInstalled() {

        val files = llmModels.installedFiles()

        if (files.isEmpty()) {
            statusView.text = "Скачанных моделей нет — нажми «Скачать мозг» или «Своя GGUF»"
            return
        }

        val names = files.map { it.name + " (" + it.length() / 1024 / 1024 + " МБ)" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Модель «мозга»")
            .setItems(names) { _, index ->
                val file = files.getOrNull(index) ?: return@setItems
                llmModels.select(file)
                statusView.text = "Модель: " + file.name
                refreshLlmRow()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun onLlmToggleProfile() {

        if (!llmModels.isReady()) {
            statusView.text = "Сначала скачай мозг (1,1 ГБ)"
            refreshLlmRow()
            return
        }

        llmModels.setEnabled(!llmModels.isEnabled())

        statusView.text = if (llmModels.isEnabled()) {
            "Профиль Full: модель поднимется при первом непонятном вопросе"
        } else {
            "Профиль Lite: модель выключена, память свободна"
        }

        refreshLlmRow()
    }

    private fun onLlmDownload() {

        if (llmModels.isReady()) {
            statusView.text = "Мозг уже скачан: " + llmModels.sizeText()
            refreshLlmRow()
            return
        }

        statusView.text = "Скачиваю мозг (1,1 ГБ, Q4_K_M)..."

        // Сеть — только в фоне.
        Thread({
        llmModels.download(
            onProgress = { percent ->
                runOnUiThread { statusView.text = "Мозг: $percent%" }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    statusView.text = message
                    refreshLlmRow()
                }
            }
        )
        }, "brat-llm-dl").start()
    }

    private fun onLlmDelete() {

        if (!llmModels.isReady()) {
            statusView.text = "Мозга нет"
            return
        }

        llmModels.setEnabled(false)
        llmModels.delete()
        statusView.text = "Мозг удалён, профиль Lite"
        refreshLlmRow()
    }

    private fun refreshModelRow() {

        if (modelManager.isModelReady()) {
            modelSubtitle.text = "Скачана: " + modelManager.sizeText()
            modelButton.setLabel("Удалить")
        } else {
            modelSubtitle.text = "~95 МБ · не скачана"
            modelButton.setLabel("Скачать")
        }
    }

    private fun onModelButton() {

        if (modelManager.isModelReady()) {

            AlertDialog.Builder(this)
                .setTitle("Удалить модель?")
                .setMessage("Распознавание перестанет работать, пока не скачаешь заново.")
                .setPositiveButton("Удалить") { _, _ ->

                    sherpaEngine?.releaseModel()
                    sherpaEngine = null
                    modelManager.deleteModel()
                    statusView.text = "Модель удалена"
                    refreshModelRow()
                }
                .setNegativeButton("Отмена", null)
                .show()

            return
        }

        // Микрофон для скачивания не нужен: раньше без него кнопка молча уходила
        // в невидимую строку статуса — «нажимаю, ничего не происходит».
        // Разрешение просим параллельно, оно понадобится для распознавания.
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
        }

        statusView.text = "Скачиваю: 0%"
        modelSubtitle.text = "Скачиваю: 0% · модель распознавания"

        // Сеть — только в фоне (на главном потоке NetworkOnMainThreadException).
        // Прогресс пишем ещё и в подпись строки модели: строка статуса ниже подписи,
        // её не видно без прокрутки, поэтому казалось, что кнопка не работает.
        Thread({
        modelManager.download(
            onProgress = { percent ->
                runOnUiThread {
                    val text = if (percent >= 0) {
                        "Скачиваю: $percent%"
                    } else {
                        "Скачиваю: ${-percent} МБ"
                    }
                    statusView.text = text
                    modelSubtitle.text = text + " · модель распознавания"
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    statusView.text = message
                    refreshModelRow()
                    if (!ok) {
                        // Ошибку видно прямо в строке модели, без прокрутки.
                        modelSubtitle.text = message
                    }
                }
            }
        )
        }, "brat-model-dl").start()
    }

    // Одна фраза через Sherpa, без сети.
    private fun onCheckOffline() {

        if (!modelManager.isModelReady()) {
            statusView.text = "Сначала скачай модель"
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            statusView.text = "Нужен доступ к микрофону"
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                101
            )
            return
        }

        // Движок общий с MainActivity: сначала гасим его сеанс, иначе второй
        // startListening молча откажет, пока первый держит микрофон.
        val engine = SpeechEngines.recognizer(this)
        sherpaEngine = engine
        engine.stop()

        if (!engine.isLoaded() && !engine.loadModel()) {
            statusView.text = if (engine.isAvailable()) "Модель не открылась" else "Сначала скачай модель"
            return
        }

        statusView.text = "Скажи что-нибудь (интернет не нужен)"

        engine.startListening(
            onPartial = { partial ->
                runOnUiThread {
                    statusView.text = "Слышу: $partial"
                }
            },
            onFinal = { phrase ->
                runOnUiThread {
                    statusView.text = "Sherpa распознал: $phrase"
                }
            },
            onError = { message ->
                runOnUiThread {
                    statusView.text = "Проверка: $message"
                }
            }
        )
    }

    // SAF: пользователь выбирает папку с 5 файлами модели.
    private fun pickModelFile() {

        val intent = android.content.Intent(
            android.content.Intent.ACTION_OPEN_DOCUMENT_TREE
        )

        startActivityForResult(
            android.content.Intent.createChooser(intent, "Выбери папку с файлами модели"),
            REQUEST_PICK_MODEL
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_PICK_LLM && resultCode == RESULT_OK && data?.data != null) {

            statusView.text = "Копирую модель..."

            // Копирование 1 ГБ — только в фоне.
            Thread({
                llmModels.importFromUri(data.data!!) { ok, message ->
                    runOnUiThread {
                        statusView.text = message
                        refreshLlmRow()
                    }
                }
            }, "brat-llm-import").start()

            return
        }

        if (requestCode != REQUEST_PICK_MODEL || resultCode != RESULT_OK || data?.data == null) {
            return
        }

        statusView.text = "Копирую файлы модели..."

        modelManager.importFromTree(data.data!!) { ok, message ->
            runOnUiThread {
                statusView.text = message
                refreshModelRow()
            }
        }
    }

    private fun copyModelLink() {

        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager

        clipboard.setPrimaryClip(
            android.content.ClipData.newPlainText(
                "Модель для BRAT",
                MODEL_PAGE
            )
        )

        statusView.text = "Ссылка скопирована — открой на компьютере"
    }

    override fun onDestroy() {
        // Движок общий: освобождает владелец (MainActivity.onDestroy). Здесь только
        // закрываем свой сеанс микрофона, если проверка не была остановлена кнопкой.
        sherpaEngine?.stop()
        sherpaEngine = null
        super.onDestroy()
    }

    // Общие элементы разметки.

    private fun sectionLabel(text: String, topMargin: Int = 8): TextView {

        return TextView(this).apply {
            this.text = text
            textSize = 13f
            setTextColor(Theme.TEXT_MUTED)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(0, dp(topMargin.toFloat()), 0, dp(8f))
        }
    }

    private fun card(): LinearLayout {

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            val background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18f).toFloat()
                setColor(Theme.white(14))
                setStroke(dp(1f), Theme.white(26))
            }

            background?.let { this.background = it }

            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
        }
    }

    private fun row(): LinearLayout {

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
    }

    private fun rowIconParams(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(dp(26f), dp(26f))
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private companion object {
        private const val REQUEST_PICK_MODEL = 7101

        private const val REQUEST_PICK_LLM = 7102
        private const val MODEL_PAGE =
            "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-small-ru-vosk-2025-08-16"
    }
}
