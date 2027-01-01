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
import com.bratai.assistant.speech.sherpa.ExtraModels
import com.bratai.assistant.speech.sherpa.ModelStatus
import com.bratai.assistant.speech.sherpa.PiperTtsEngine
import com.bratai.assistant.speech.sherpa.SherpaModelManager
import com.bratai.assistant.speech.sherpa.SherpaRecognizerEngine
import com.bratai.assistant.speech.sherpa.SingleModel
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

    private lateinit var modelManager: SherpaModelManager

    private var sherpaEngine: SherpaRecognizerEngine? = null

    private lateinit var statusView: TextView
    private lateinit var modelButton: AccentButton
    private lateinit var modelSubtitle: TextView

    private var compareBox: LinearLayout? = null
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

    // Кнопка «Включить мозг» / «Выключить мозг» — вместо прежнего «Профиль».
    private lateinit var brainToggleButton: AccentButton

    private lateinit var aboutText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        modelManager = SherpaModelManager(this)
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

        voiceSegment = SegmentedControl(this, emptyList()).apply {
            onSelected = { index -> onVoiceSelected(index) }
        }

        voicesRow.addView(voiceSegment)

        voicesRow.addView(
            AccentButton(this, "Скачать").apply { onTap = { onVoiceDownload() } }
        )

        body.addView(voicesRow)

        // Строки скачивания для голосов, которых нет.
        pendingVoices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(pendingVoices)

        body.addView(
            hint(
                "Голос — Piper VITS, работает офлайн. Дмитрий идёт в комплекте, " +
                    "Ирина, Руслан и Денис докачиваются отдельно (по ~63 МБ)."
            )
        )
    }

    // --- 2. Модель распознавания ---

    private fun buildModelSection(body: LinearLayout) {

        val modelRow = row()

        modelSubtitle = TextView(this).apply {
            textSize = 13f
            setTextColor(Theme.TEXT_SECONDARY)
        }

        modelRow.addView(
            modelSubtitle,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        modelButton = AccentButton(this, "Скачать").apply { onTap = { onModelButton() } }

        modelRow.addView(modelButton)

        body.addView(modelRow)

        val importRow = row()

        importRow.addView(
            TextView(this).apply {
                text = "Установить из файла"
                textSize = 14f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        importRow.addView(
            AccentButton(this, "Выбрать").apply { onTap = { pickModelFile() } }
        )

        body.addView(importRow)

        // Переключение между установленными моделями (APK-модель и свои из zip).
        val switchRow = row()

        switchRow.addView(
            TextView(this).apply {
                text = "Своя модель"
                textSize = 14f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )

        switchRow.addView(
            AccentButton(this, "Переключиться").apply { onTap = { onSwitchModel() } }
        )

        body.addView(switchRow)

        body.addView(
            hint(
                "«Скачать» — zipformer-small-ru (~95 МБ) с сервера. «Выбрать» — один zip: " +
                    "encoder/decoder/joiner + tokens.txt, или один .onnx + tokens.txt " +
                    "(t-one, gigaam) — формат определяется по содержимому."
            )
        )

        buildCompareSection(body)
    }

    // Состояние моделей распознавания — одна таблица, без «включено/не включено» гаданий.
    //
    // Раньше строки были невнятные: «tone (137 МБ, streaming) ✓» без объяснения,
    // что именно скачано и что из выбранного не работает. Теперь для каждой модели:
    // что это, сколько на диске, готова ли и одна кнопка действия.
    private fun buildCompareSection(body: LinearLayout) {

        compareBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(compareBox)

        refreshCompareSection()
    }

    private fun refreshCompareSection() {

        val box = compareBox ?: return
        box.removeAllViews()

        box.addView(
            TextView(this).apply {
                text = "Модели распознавания: что скачано и что включено"
                textSize = 14f
                setTextColor(Theme.TEXT)
                setPadding(0, dp(10f), 0, dp(4f))
            }
        )

        val items = ModelStatus.items(modelManager)

        for (item in items) {

            box.addView(
                TextView(this).apply {
                    // Для сломанной модели пишем причину: opset, нет tokens, недокачка.
                    val reason = if (item.ready == ModelStatus.Ready.BROKEN) {
                        val model = java.io.File(modelManager.baseDir(), item.dir + "/model.onnx")
                        if (model.isFile) SingleModel.decide(model).reason else "нет файлов модели"
                    } else ""
                    text = ModelStatus.line(item, reason)
                    textSize = 13f
                    setTextColor(
                        when (item.ready) {
                            ModelStatus.Ready.READY -> Theme.TEXT
                            ModelStatus.Ready.MISSING -> Theme.TEXT_SECONDARY
                            ModelStatus.Ready.BROKEN -> ERROR_COLOR
                        }
                    )
                }
            )

            val row = row()

            row.addView(
                TextView(this).apply {
                    text = "${item.dir} · ${item.kind} · ${item.sizeMb} МБ"
                    textSize = 12.5f
                    setTextColor(Theme.TEXT_SECONDARY)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            val label = ModelStatus.action(item)

            row.addView(
                AccentButton(this, label).apply {
                    // «Включена» — не кнопка: активную модель показываем серым.
                    if (item.active && item.ready == ModelStatus.Ready.READY) {
                        alpha = 0.5f
                        isClickable = false
                    } else {
                        onTap = { onModelAction(item) }
                    }
                }
            )

            box.addView(row)
        }

        box.addView(
            AccentButton(this, "← Вернуться на zipformer").apply {
                onTap = { selectModel(SherpaModelManager.DIR_NAME) }
            }
        )

        box.addView(
            hint(
                "Переключение — одним тапом, модели лежат рядом и не удаляются. " +
                    "Модели без файлов серые: сначала «Скачать». " +
                    "В журнале после каждой фразы — «stt: время распознавания» для сравнения."
            )
        )
    }

    // Действие по строке модели: скачать / скачать заново / включить.
    private fun onModelAction(item: ModelStatus.Item) {

        if (item.ready != ModelStatus.Ready.READY) {
            downloadDir(item)
            return
        }

        if (!item.active) selectModel(item.dir)
    }

    // Скачивание модели по её папке: zipformer — из model_urls.json, остальные —
    // из models_extra.json, неизвестные — скачивание «своей» папки не поддерживаем.
    private fun downloadDir(item: ModelStatus.Item) {

        if (item.dir == SherpaModelManager.DIR_NAME) {
            onModelButton()
            return
        }

        val extra = modelManager.extraModels().firstOrNull { it.dir == item.dir }

        if (extra == null) {
            statusView.text = "Папку «${item.dir}» не знаю — выбери её через «Выбрать» (zip)"
            return
        }

        downloadExtraModel(extra)
    }

    // Переключение активной модели и перезапуск движка.
    //
    // Правило: активной и «готовой» модель становится ТОЛЬКО если её файлы прошли
    // проверку (размер + SHA-256 из списка, для одиночного onnx ещё opset и
    // метаданные). Иначе выбор не сохраняем — иначе приложение запоминало пустую
    // папку и на кнопке разговора писалось «нет файлов модели».
    private fun selectModel(dir: String) {

        val expected = if (dir == SherpaModelManager.DIR_NAME) {
            modelManager.files(SherpaModelManager.DIR_NAME)
        } else {
            modelManager.extraModels().firstOrNull { it.dir == dir }?.files.orEmpty()
        }

        val modelFile = java.io.File(modelManager.modelDir(), "model.onnx")

        if (dir != SherpaModelManager.DIR_NAME && expected.isEmpty() && !modelFile.isFile) {
            statusView.text = "Модель «$dir» ещё не скачана — сначала «Скачать»"
            return
        }

        modelManager.selectDir(dir)

        val engine = SpeechEngines.recognizer(this)
        sherpaEngine = engine
        engine.releaseModel()

        statusView.text = "Модель: $dir"

        if (modelFile.isFile) {
            val decision = SingleModel.decide(modelFile)
            if (!decision.supported) {
                statusView.text = "Модель: $dir — не подойдёт: ${decision.reason}"
                android.util.Log.w("BRAT", "stt: выбран ${dir}, ${decision.reason}")
                refreshModelRow()
                return
            }
        }

        engine.loadModelAsync { ready ->
            runOnUiThread {
                statusView.text = when {
                    ready -> "Модель: $dir — готова"
                    !modelManager.isModelReady() -> "Модель: $dir — файлы не проверены (скачай заново)"
                    else -> "Модель: $dir — не поднялась, смотри лог"
                }
            }
        }

        refreshModelRow()
        refreshAbout()
    }

    // Скачивание t-one / gigaam из assets/models_extra.json.
    private fun downloadExtraModel(entry: ExtraModels.Entry) {

        statusView.text = "Скачиваю ${entry.key}: 0%"

        modelManager.downloadExtra(
            entry.key,
            onProgress = { percent ->
                runOnUiThread {
                    val text = if (percent >= 0) "${entry.key}: $percent%" else "${entry.key}: ${-percent} МБ"
                    statusView.text = text
                    modelSubtitle.text = text + " · модель распознавания"
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    refreshModelRow()
                    refreshAbout()
                    refreshCompareSection()
                    if (!ok) {
                        statusView.text = message
                    } else if (modelManager.isExtraReady(entry.key)) {
                        selectModel(entry.dir)
                    } else {
                        statusView.text = "$message, но файлы не прошли проверку — смотри журнал"
                    }
                }
            }
        )
    }

    // Список установленных моделей: APK-модель + zip-модели.
    private fun onSwitchModel() {

        val dirs = modelManager.installedDirs()

        if (dirs.isEmpty()) {
            statusView.text = "Установленных моделей нет"
            return
        }

        val active = modelManager.activeDirName()

        val names = dirs.map { dir -> if (dir == active) "$dir ✓" else dir }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Модель распознавания")
            .setItems(names) { _, index ->
                val dir = dirs.getOrNull(index) ?: return@setItems
                selectModel(dir)
            }
            .setNegativeButton("Отмена", null)
            .show()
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

        val selected = voiceRepository.selectedVoice()?.id ?: VoiceRepository.DEFAULT_VOICE
        val index = voices.indexOfFirst { it.id == selected }.coerceAtLeast(0)

        voiceSegment.setItems(voices.map { it.title })
        voiceSegment.select(index, notify = false)

        val voice = voices[index]

        voiceSubtitle.text = voice.title + " · " + voiceRepository.sizeText(voice) +
            if (voiceRepository.isInstalled(voice)) " · на месте" else " · нужно скачать"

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
                    .apply { marginStart = dp(12f) }
            )

            pendingRow.addView(
                AccentButton(this, "Скачать").apply { onTap = { onVoiceDownload(item) } }
            )

            pendingRow.setPadding(0, dp(4f), 0, 0)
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

        Thread({
            voiceRepository.download(
                voice = voice,
                onProgress = { percent ->
                    runOnUiThread {
                        val text = voice.title + " · " +
                            (if (percent >= 0) "качаю $percent%" else "качаю ${-percent} МБ")
                        statusView.text = text
                        voiceSubtitle.text = text
                    }
                },
                onDone = { ok, message ->
                    runOnUiThread {
                        statusView.text = message
                        if (ok) {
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
                statusView.text = "Модель: " + file.name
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

        if (modelManager.isModelReady()) {
            modelSubtitle.text = "Скачана: " + modelManager.sizeText()
            modelButton.setLabel("Удалить")
        } else {
            modelSubtitle.text = "~95 МБ · не скачана"
            modelButton.setLabel("Скачать")
        }

        refreshCompareSection()
    }

    private fun refreshAbout() {

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (e: Exception) {
            "?"
        }

        val stt = if (modelManager.isModelReady()) {
            "модель на месте (" + modelManager.sizeText() + ")"
        } else {
            "модель не скачана"
        }

        val voice = voiceRepository.selectedVoice()?.title ?: "Дмитрий"

        aboutText.text = "Версия: $version (БРАТ AI)\n" +
            "Распознавание: $stt\n" +
            "Голос: $voice\n" +
            "Всё хранится и работает на телефоне. Наружу — ничего."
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
                    refreshAbout()
                }
                .setNegativeButton("Отмена", null)
                .show()

            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
        }

        statusView.text = "Скачиваю: 0%"
        modelSubtitle.text = "Скачиваю: 0% · модель распознавания"

        Thread({
            modelManager.download(
                onProgress = { percent ->
                    runOnUiThread {
                        val text = if (percent >= 0) "Скачиваю: $percent%" else "Скачиваю: ${-percent} МБ"
                        statusView.text = text
                        modelSubtitle.text = text + " · модель распознавания"
                    }
                },
                onDone = { ok, message ->
                    runOnUiThread {
                        statusView.text = message
                        refreshModelRow()
                        refreshAbout()
                        if (!ok) modelSubtitle.text = message
                    }
                }
            )
        }, "brat-model-dl").start()
    }

    private fun onCheckOffline() {

        if (!modelManager.isModelReady()) {
            statusView.text = "Сначала скачай модель"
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
    private fun pickModelFile() {

        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            // Некоторые файловые менеджеры отдают zip как octet-stream.
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/zip", "application/x-zip-compressed", "application/octet-stream"
            ))
        }

        startActivityForResult(
            Intent.createChooser(intent, "Выбери zip с моделью"),
            REQUEST_PICK_MODEL
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == REQUEST_PICK_LLM && resultCode == RESULT_OK && data?.data != null) {

            statusView.text = "Копирую модель: 0%"

            Thread({
                llmModels.importFromUri(
                    data.data!!,
                    onProgress = { progress ->
                        runOnUiThread {
                            statusView.text = if (progress <= 100) {
                                "Копирую модель: $progress%"
                            } else {
                                "Копирую модель: $progress МБ"
                            }
                        }
                    }
                ) { ok, message ->
                    runOnUiThread {
                        statusView.text = message
                        refreshLlmRow()
                        refreshAbout()
                    }
                }
            }, "brat-llm-import").start()

            return
        }

        if (requestCode != REQUEST_PICK_MODEL || resultCode != RESULT_OK || data?.data == null) {
            return
        }

        val uri = data.data!!

        statusView.text = "Устанавливаю модель из zip..."

        modelManager.installFromZip(uri) { ok, message ->
            runOnUiThread {
                statusView.text = message
                refreshModelRow()
                refreshAbout()

                if (ok) {
                    // Поднимаем новую модель сразу в ФОНЕ: onnx-сессия создаётся
                    // 1–3 с, и на главном потоке экран замирал («не поднялась» без причины).
                    sherpaEngine?.releaseModel()

                    sherpaEngine?.loadModelAsync { ready ->
                        runOnUiThread {
                            statusView.text = if (ready) {
                                message + " — готова к работе"
                            } else {
                                message + " — не поднялась, смотри лог"
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        sherpaEngine?.stop()
        sherpaEngine = null
        super.onDestroy()
    }

    // Красный для «файлы не прошли проверку».
    private val ERROR_COLOR = 0xFFB3261E.toInt()

    private companion object {
        private const val REQUEST_PICK_MODEL = 7101
        private const val REQUEST_PICK_LLM = 7102
    }
}