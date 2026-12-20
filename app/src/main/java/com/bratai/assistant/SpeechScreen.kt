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
import com.bratai.assistant.speech.sherpa.SherpaModelManager
import com.bratai.assistant.speech.sherpa.SherpaRecognizerEngine
import com.bratai.assistant.speech.VoiceMode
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        modelManager = SherpaModelManager(this)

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

        voiceSegment = SegmentedControl(this, listOf("Системный", "Локальный")).apply {
            select(currentVoiceMode().ordinal, notify = false)
            onSelected = { index ->

                val mode = VoiceMode.entries[index]

                getSharedPreferences("brat_settings", MODE_PRIVATE)
                    .edit()
                    .putInt("voice_mode", VoiceMode.toNumber(mode))
                    .apply()

                statusView.text = "Голос: " + if (index == 0) "системный" else "локальный"
            }
        }

        root.addView(voiceSegment)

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
        voiceSegment.select(currentVoiceMode().ordinal, notify = false)
    }

    private fun currentRecognitionMode(): RecognitionMode {
        return RecognitionMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("recognition_mode", RecognitionMode.DEFAULT)
        )
    }

    private fun currentVoiceMode(): VoiceMode {
        return VoiceMode.fromNumber(
            getSharedPreferences("brat_settings", MODE_PRIVATE)
                .getInt("voice_mode", VoiceMode.DEFAULT)
        )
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

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            statusView.text = "Сначала дай доступ к микрофону"
            return
        }

        statusView.text = "Скачиваю..."

        modelManager.download(
            onProgress = { percent ->
                runOnUiThread {
                    statusView.text = if (percent >= 0) {
                        "Скачиваю: $percent%"
                    } else {
                        "Скачиваю: ${-percent} МБ"
                    }
                }
            },
            onDone = { ok, message ->
                runOnUiThread {
                    statusView.text = message
                    refreshModelRow()
                }
            }
        )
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

        val engine = sherpaEngine ?: SherpaRecognizerEngine(this).also {
            it.loadModel()
            sherpaEngine = it
        }

        if (!engine.isAvailable()) {
            statusView.text = "Модель не открылась"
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
        sherpaEngine?.releaseModel()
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
        private const val MODEL_PAGE =
            "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-small-ru-vosk-2025-08-16"
    }
}
