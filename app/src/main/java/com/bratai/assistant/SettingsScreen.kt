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
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.llm.LlmModelManager
import com.bratai.assistant.speech.sherpa.GigaDownloader
import com.bratai.assistant.speech.sherpa.GigaModel
import com.bratai.assistant.speech.sherpa.PiperTtsEngine
import com.bratai.assistant.speech.sherpa.SherpaRecognizerEngine
import com.bratai.assistant.speech.sherpa.SpeechEngines
import com.bratai.assistant.speech.sherpa.VoiceRepository
import com.bratai.assistant.ui.components.AccentButton
import com.bratai.assistant.ui.components.RowIcon
import com.bratai.assistant.ui.components.SegmentedControl
import com.bratai.assistant.ui.theme.Theme

// Второй экран — настройки (редизайн 26.12.26):
// палитра C «Холодный туман», как на главном; разделы свёрнуты и раскрываются
// по тапу на заголовок (аккордеон), обычный ScrollView, без библиотек.
class SettingsScreen : Activity() {

    // Раздел аккордеона: заголовок с шевроном + сворачиваемое содержимое.
    private class Section(
        val root: LinearLayout,
        val header: LinearLayout,
        val chevron: TextView,
        val body: LinearLayout,
        var expanded: Boolean
    )

    private val sections = ArrayList<Section>()


    private var sherpaEngine: SherpaRecognizerEngine? = null

    // Один флаг скачивания: повторное нажатие не запускает второе.
    private var downloading = false

    private lateinit var statusView: TextView
    private lateinit var modelSubtitle: TextView

    // Единственная кнопка работы с моделью: «Скачать» / «Удалить».
    private lateinit var modelButton: AccentButton

    private lateinit var voiceSegment: SegmentedControl

    private lateinit var voiceRepository: VoiceRepository

    private lateinit var voiceSubtitle: TextView

    private lateinit var piperTts: PiperTtsEngine

    private lateinit var voiceCard: LinearLayout

    private lateinit var llmModels: LlmModelManager

    private lateinit var llmSubtitle: TextView

    private lateinit var llmButton: AccentButton

    // Кнопка «Включить мозг» / «Выключить мозг» — вместо прежнего «Профиль».
    private lateinit var brainToggleButton: AccentButton

    private lateinit var aboutText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        llmModels = LlmModelManager(this)
        voiceRepository = VoiceRepository(this)
        piperTts = SpeechEngines.piper(this)

        window.statusBarColor = Theme.BG
        window.navigationBarColor = Theme.BG
        window.decorView.systemUiVisibility =
            window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(18f), dp(16f), dp(28f))
            setBackgroundColor(Theme.BG)
        }

        // Шапка: «Назад» слева, заголовок по центру — как второй экран, а не модалка.
        root.addView(header())

        // 1. Голос.
        val voiceBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildVoiceSection(voiceBody)
        root.addView(section("Голос", R.drawable.ic_speaker, voiceBody, expanded = true))

        // 2. Модель распознавания.
        val modelBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildModelSection(modelBody)
        root.addView(section("Модель распознавания", R.drawable.ic_download, modelBody, expanded = false))

        // 3. Мозг.
        val llmBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildLlmSection(llmBody)
        root.addView(section("Мозг", R.drawable.ic_shield, llmBody, expanded = false))

        // 4. Диагностика.
        val diagBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildDiagnosticsSection(diagBody)
        root.addView(section("Диагностика", R.drawable.ic_journal, diagBody, expanded = false))

        // 5. О приложении.
        val aboutBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        buildAboutSection(aboutBody)
        root.addView(section("О приложении", R.drawable.ic_clock, aboutBody, expanded = false))

        statusView = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(dp(6f), dp(16f), 0, 0)
        }

        root.addView(statusView)

        val scroll = ScrollView(this).apply {
            addView(root)
            isFillViewport = true
            setBackgroundColor(Theme.BG)
        }

        scroll.fitsSystemWindows = true

        setContentView(scroll)

        refreshModelRow()
        refreshVoices()
        refreshLlmRow()
        refreshAbout()
    }

    override fun onResume() {
        super.onResume()
        refreshModelRow()
        refreshVoices()
        refreshLlmRow()
        refreshAbout()
    }

    // --- Разметка: аккордеон ---

    private fun header(): View {

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), 0, dp(2f), dp(14f))
        }

        val back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            setTextColor(Theme.TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(8f), 0, dp(12f), dp(4f))
            isClickable = true
            setOnClickListener { finish() }
        }

        bar.addView(back)

        bar.addView(
            TextView(this).apply {
                text = "Настройки"
                textSize = 21f
                setTextColor(Theme.TEXT)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(4f) }
        )

        return bar
    }

    // Заголовок-категория: иконка, название, шеврон; тело — ВНУТРИ той же карточки.
    // Раньше тело было отдельной вьюхой под карточкой — на устройстве оно не появлялось
    // (тап менял только шеврон), поэтому карточка одна и видимость переключается внутри неё.
    private fun section(title: String, iconRes: Int, body: LinearLayout, expanded: Boolean): View {

        val cardRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), dp(14f), dp(12f), dp(14f))
            isClickable = true
        }

        cardRow.addView(RowIcon(this, iconRes), rowIconParams())

        cardRow.addView(
            TextView(this).apply {
                text = title
                textSize = 15.5f
                setTextColor(Theme.TEXT)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12f) }
        )

        val chevron = TextView(this).apply {
            text = if (expanded) "▲" else "▼"
            textSize = 20f
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(dp(10f), 0, dp(4f), 0)
        }

        cardRow.addView(chevron)

        body.setPadding(dp(14f), dp(2f), dp(14f), dp(12f))
        body.visibility = if (expanded) View.VISIBLE else View.GONE

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))

            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14f).toFloat()
                setColor(Theme.CARD)
                setStroke(dp(1f), Theme.LINE)
            }
        }

        card.addView(cardRow)
        card.addView(body)

        val section = Section(card, cardRow, chevron, body, expanded)

        // Тап по заголовку — раскрыть/свернуть.
        cardRow.setOnClickListener { toggle(section) }

        sections.add(section)

        return card
    }

    private fun toggle(section: Section) {

        section.expanded = !section.expanded

        section.body.visibility = if (section.expanded) View.VISIBLE else View.GONE
        section.chevron.text = if (section.expanded) "▲" else "▼"
        section.body.requestLayout()
        section.root.requestLayout()
    }

    // --- 1. Голос ---

    private fun buildVoiceSection(body: LinearLayout) {

        val voiceRow = row()

        voiceSubtitle = TextView(this).apply {
            textSize = 14f
            setTextColor(Theme.TEXT)
        }

        voiceRow.addView(
            voiceSubtitle,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        voiceRow.addView(
            AccentButton(this, "Прослушать").apply { onTap = { onPreviewVoice() } }
        )

        body.addView(voiceRow)

        val voicesRow = row()

        voiceSegment = SegmentedControl(this, emptyList())

        voicesRow.addView(voiceSegment)

        body.addView(voicesRow)

        body.addView(
            AccentButton(this, "Прослушать").apply { onTap = { piperTts.speak("Проверка голоса") } }
        )

        body.addView(
            hint("Голос — Piper VITS с Дмитрием, работает офлайн. Других голосов в сборке нет.")
        )
    }

    // --- 2. Модель ---
    //
    // Задание 01.01.27: одна модель — GigaAM-v3, скачивается по кнопке.
    // В разделе ровно две вещи: статус и одна кнопка (Скачать / Удалить).
    // Никаких zip, выбора, списков и сравнения моделей.
    private fun buildModelSection(body: LinearLayout) {

        val row = row()

        modelSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
        }

        row.addView(
            modelSubtitle,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        modelButton = AccentButton(this, "Скачать").apply { onTap = { onModelButton() } }

        row.addView(modelButton)
        body.addView(row)

        body.addView(
            hint(
                "GigaAM-v3 (int8, ~305 МБ): распознаёт офлайн, hotwords не нужны. " +
                    "Скачивается один раз, файлы проверяются по размеру и хэшу."
            )
        )
    }

    // --- 3. Мозг ---

    private fun buildLlmSection(body: LinearLayout) {

        llmSubtitle = TextView(this).apply {
            textSize = 13.5f
            setTextColor(Theme.TEXT)
        }

        body.addView(llmSubtitle)

        val llmButtons = row()

        llmButton = AccentButton(this, "Скачать мозг").apply {
            onTap = { if (llmModels.isReady()) onLlmDelete() else onLlmDownload() }
        }

        llmButtons.addView(llmButton)

        // Вместо безликого «Профиль»: кнопка прямо говорит, что произойдёт.
        brainToggleButton = AccentButton(this, "Включить мозг").apply {
            onTap = { onLlmToggleBrain() }
        }

        llmButtons.addView(
            brainToggleButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
        )

        body.addView(llmButtons)

        val llmOther = row()

        llmOther.addView(
            AccentButton(this, "Своя GGUF").apply { onTap = { pickLlmFile() } }
        )

        llmOther.addView(
            AccentButton(this, "Выбрать из скачанных").apply { onTap = { onLlmPickInstalled() } },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8f) }
        )

        body.addView(llmOther)

        body.addView(
            hint(
                "Выключен — только правила и словарь, память свободна. " +
                    "Включён — плюс локальная модель (~1,1 ГБ), она отвечает, когда правила " +
                    "не поняли фразу. Модель выгружается через минуту простоя."
            )
        )
    }

    // --- 4. Диагностика ---

    private fun buildDiagnosticsSection(body: LinearLayout) {

        body.addView(navRow("Журнал понимания") {
            startActivity(Intent(this, UnderstandingLogScreen::class.java))
        })

        body.addView(navRow("Проверка 30 фраз") {
            startActivity(Intent(this, UnderstandingCheckScreen::class.java))
        })

        body.addView(navRow("События") {
            startActivity(Intent(this, NotificationsScreen::class.java))
        })

        body.addView(navRow("Память") {
            startActivity(Intent(this, MemoryScreen::class.java))
        })

        val checkRow = row()

        checkRow.addView(
            TextView(this).apply {
                text = "Проверить офлайн"
                textSize = 14f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        checkRow.addView(
            AccentButton(this, "Проверить").apply { onTap = { onCheckOffline() } }
        )

        body.addView(checkRow)

        body.addView(hint("Журнал, события и проверка работают без интернета."))
    }

    // --- 5. О приложении ---

    private fun buildAboutSection(body: LinearLayout) {

        aboutText = TextView(this).apply {
            textSize = 13.5f
            setTextColor(Theme.TEXT_SECONDARY)
            setLineSpacing(dp(3f).toFloat(), 1f)
        }

        body.addView(aboutText)
    }

    // --- Вспомогательные элементы в стиле палитры C ---

    private fun navRow(label: String, action: () -> Unit): LinearLayout {

        return LinearLayout(this).apply {

            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(11f), dp(4f), dp(11f))
            isClickable = true

            addView(
                TextView(this@SettingsScreen).apply {
                    text = label
                    textSize = 14.5f
                    setTextColor(Theme.TEXT)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            addView(
                TextView(this@SettingsScreen).apply {
                    text = "›"
                    textSize = 18f
                    setTextColor(Theme.TEXT_MUTED)
                }
            )

            setOnClickListener { action() }
        }
    }

    private fun hint(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 12.5f
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(dp(4f), dp(10f), dp(4f), dp(2f))
            setLineSpacing(dp(2f).toFloat(), 1f)
        }
    }

    private fun row(): LinearLayout {

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }
    }

    private fun rowIconParams(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(dp(22f), dp(22f))
    }

    private fun dp(value: Float): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    // --- Голоса Piper ---

    private fun refreshVoices() {

        val voices = voiceRepository.voices()
        if (voices.isEmpty()) {
            voiceSubtitle.text = "Голоса не найдены"
            return
        }

        // Один голос — Дмитрий, он вшит. Скачивания голосов нет (задание 01.01.27).
        if (voices.none { voiceRepository.isInstalled(it) }) {
            voiceSubtitle.text = "Голос не найден в сборке"
            return
        }

        val selected = voiceRepository.selectedVoice()?.id ?: VoiceRepository.DEFAULT_VOICE
        val index = voices.indexOfFirst { it.id == selected }.coerceAtLeast(0)

        voiceSegment.setItems(voices.map { it.title })
        voiceSegment.select(index, notify = false)

        val voice = voices[index]

        voiceSubtitle.text = voice.title + " · " + voiceRepository.sizeText(voice) + " · на месте"
    }


    private fun onPreviewVoice() {

        val voice = voiceRepository.selectedVoice()

        if (voice == null || !voiceRepository.isInstalled(voice)) {
            statusView.text = "Сначала скачай голос"
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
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
            enabled && ready -> "Включён · " + llmModels.sizeText() + " · " + llmModels.modelFile().name
            enabled && !ready -> "Включён, но модели нет — скачай или выбери файл"
            ready -> "Выключен · модель на месте (" + llmModels.sizeText() + ")"
            else -> "Выключен · модель не скачана"
        }

        llmButton.setLabel(if (ready) "Удалить мозг" else "Скачать мозг")

        // Кнопка говорит, что произойдёт по нажатию.
        brainToggleButton.setLabel(if (enabled) "Выключить мозг" else "Включить мозг")
    }

    private fun onLlmToggleBrain() {

        if (!llmModels.isEnabled() && !llmModels.isReady()) {
            statusView.text = "Сначала скачай мозг или выбери GGUF"
            refreshLlmRow()
            return
        }

        llmModels.setEnabled(!llmModels.isEnabled())

        statusView.text = if (llmModels.isEnabled()) {
            "Мозг включён: ответит, когда правила не поняли фразу"
        } else {
            "Мозг выключен: только правила и словарь, память свободна"
        }

        refreshLlmRow()
    }

    private fun pickLlmFile() {

        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        startActivityForResult(Intent.createChooser(intent, "Выбери GGUF-модель"), REQUEST_PICK_LLM)
    }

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
                // Выбрал модель — значит хочет ею пользоваться: включаем сразу,
                // иначе «не включается» и непонятно почему (жалоба 01.01.27).
                llmModels.setEnabled(true)
                statusView.text = "Модель: " + file.name + " · включена"
                refreshLlmRow()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun onLlmDownload() {

        if (llmModels.isReady()) {
            statusView.text = "Мозг уже скачан: " + llmModels.sizeText()
            refreshLlmRow()
            return
        }

        statusView.text = "Скачиваю мозг (1,1 ГБ, Q4_K_M)..."

        Thread({
            llmModels.download(
                onProgress = { percent -> runOnUiThread { statusView.text = "Мозг: $percent%" } },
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

    // --- Модель распознавания ---

    private fun refreshModelRow() {

        val engine = sherpaEngine ?: SpeechEngines.recognizer(this)
        val dir = engine.modelFolder()

        modelSubtitle.text = when {
            engine.isLoading() -> "Загружаю модель…"
            downloading -> "Скачиваю GigaAM-v3…"
            engine.isLoaded() -> GigaModel.status(dir) + " · загружена"
            else -> GigaModel.status(dir)
        }

        if (engine.isLoaderBusy()) modelButton.setLabel("Жди…")
        else modelButton.setLabel(if (GigaModel.isReady(dir)) "Удалить" else "Скачать")
    }

    // Кнопка «Скачать» / «Удалить» — единственное действие с моделью.
    private fun onModelButton() {

        val engine = sherpaEngine ?: SpeechEngines.recognizer(this)
        sherpaEngine = engine

        val dir = engine.modelFolder()

        if (GigaModel.isReady(dir)) {

            AlertDialog.Builder(this)
                .setTitle("Удалить модель?")
                .setMessage("Распознавание не будет работать, пока не скачаешь заново.")
                .setPositiveButton("Удалить") { _, _ ->
                    engine.releaseModel()
                    dir.deleteRecursively()
                    statusView.text = "Модель удалена"
                    refreshModelRow()
                    refreshAbout()
                }
                .setNegativeButton("Отмена", null)
                .show()

            return
        }

        if (downloading) {
            statusView.text = "Уже скачиваю"
            return
        }

        downloading = true
        refreshModelRow()

        GigaDownloader(dir).download(
            onProgress = { percent ->
                runOnUiThread {
                    val text = GigaModel.progressText(percent)
                    statusView.text = text
                    modelSubtitle.text = text
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    downloading = false
                    statusView.text = message
                    refreshModelRow()
                    refreshAbout()
                    if (ok) {
                        // После скачивания — загрузка модели в фоне (статус «Загружаю модель…»).
                        engine.loadModelAsync { ready ->
                            runOnUiThread {
                                refreshModelRow()
                                statusView.text = if (ready) {
                                    "Модель готова"
                                } else {
                                    engine.loadError().ifEmpty { "Модель не загрузилась" }
                                }
                            }
                        }
                    }
                }
            }
        )
    }


    private fun refreshAbout() {

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (e: Exception) {
            "?"
        }

        val engine = sherpaEngine ?: SpeechEngines.recognizer(this)
        val stt = when {
            engine.isLoaded() -> "GigaAM-v3, готова"
            GigaModel.isReady(engine.modelFolder()) -> "GigaAM-v3 скачана, не загружена"
            else -> "GigaAM-v3 не скачана"
        }

        val voice = voiceRepository.selectedVoice()?.title ?: "Дмитрий"

        aboutText.text = "Версия: $version (БРАТ AI)\n" +
            "Распознавание: $stt\n" +
            "Голос: $voice\n" +
            "Всё хранится и работает на телефоне. Наружу — ничего."
    }

    private fun onCheckOffline() {

        if (!(sherpaEngine ?: SpeechEngines.recognizer(this)).isAvailable()) {
            statusView.text = "Модель не загружена"
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            statusView.text = "Нужен доступ к микрофону"
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
            return
        }

        val engine = SpeechEngines.recognizer(this)
        sherpaEngine = engine
        engine.stop()

        // Загрузка модели только в фоне: на UI-потоке это ANR при 137 МБ.
        if (!engine.isLoaded()) {
            statusView.text = "Загружаю модель…"
            engine.loadModelAsync { ready ->
                runOnUiThread {
                    if (ready) onCheckOffline() else statusView.text =
                        if (engine.isAvailable()) "Модель не открылась" else "Сначала скачай модель"
                }
            }
            return
        }

        statusView.text = "Скажи что-нибудь (интернет не нужен)"

        engine.startListening(
            onPartial = { partial -> runOnUiThread { statusView.text = "Слышу: $partial" } },
            onFinal = { phrase -> runOnUiThread { statusView.text = "Sherpa распознал: $phrase" } },
            onError = { message -> runOnUiThread { statusView.text = "Проверка: $message" } }
        )
    }

    // Один .zip: формат (zipformer / t-one / gigaam) определяется по содержимому.
    // Результат выбора своей GGUF. Раньше этого метода не было вовсе: файл
    // выбирался, а приложение молча ничего не делало (задание 01.01.27,
    // жалоба «своя gguf не выбирается»).
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode != REQUEST_PICK_LLM) return
        if (resultCode != android.app.Activity.RESULT_OK || data?.data == null) return

        val uri = data.data!!
        statusView.text = "Своя модель: читаю файл…"

        Thread({
            llmModels.importFromUri(
                uri,
                onProgress = { percent ->
                    runOnUiThread {
                        statusView.text = if (percent >= 0) {
                            "Своя модель: $percent%"
                        } else {
                            "Своя модель: ${percent} МБ"
                        }
                    }
                },
                onDone = { ok, message ->
                    runOnUiThread {
                        statusView.text = message
                        refreshLlmRow()
                        refreshAbout()
                        if (ok) {
                            // Своя модель выбрана — включаем мозг сразу.
                            llmModels.setEnabled(true)
                            statusView.text = message + " · включена"
                            refreshLlmRow()
                        }
                    }
                }
            )
        }, "brat-llm-import").start()
    }

    override fun onDestroy() {
        sherpaEngine?.stop()
        sherpaEngine = null
        super.onDestroy()
    }

    private companion object {
        private const val REQUEST_PICK_LLM = 7102
    }
}