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
import com.bratai.assistant.speech.VoiceMode
import com.bratai.assistant.ui.components.AccentButton
import com.bratai.assistant.ui.components.RowIcon
import com.bratai.assistant.ui.components.SegmentedControl
import com.bratai.assistant.ui.theme.Theme

// Экран «Голос и распознавание»: режимы распознавания и голоса,
// модель офлайн (скачать/удалить) и проверка офлайна.
class SpeechScreen : Activity() {

    private lateinit var statusView: TextView
    private lateinit var modelButton: AccentButton
    private lateinit var modelSubtitle: TextView
    private lateinit var recognitionSegment: SegmentedControl
    private lateinit var voiceSegment: SegmentedControl

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
                text = "STT-модель (Sherpa-ONNX)"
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
                text = "STT-модель (Sherpa-ONNX, ~95 МБ) подключается в PROMPT_V1_02.\n" +
                    "До этого офлайн-распознавание недоступно, работают онлайн-режимы."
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

        root.addView(sectionLabel("Только команды", topMargin = 18))

        val commandsCard = card()
        val commandsRow = row()

        commandsRow.addView(RowIcon(this, R.drawable.ic_clock), rowIconParams())

        commandsRow.addView(
            TextView(this).apply {
                text = "Только команды (быстро)"
                textSize = 15f
                setTextColor(Theme.TEXT)
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14f) }
        )

        val commandsToggle = AccentButton(this, if (commandsOnly()) "Вкл" else "Выкл").apply {
            onTap = {

                val prefs = getSharedPreferences("brat_settings", MODE_PRIVATE)

                val next = !commandsOnly()

                prefs.edit().putBoolean("stt_commands_only", next).apply()

                setLabel(if (next) "Вкл" else "Выкл")

                statusView.text = if (next) {
                    "Второй проход отключён: свободные фразы не распознаются"
                } else {
                    "Второй проход включён"
                }
            }
        }

        commandsRow.addView(commandsToggle)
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

    private fun commandsOnly(): Boolean {
        return getSharedPreferences("brat_settings", MODE_PRIVATE)
            .getBoolean("stt_commands_only", false)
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
        modelSubtitle.text = "STT-модель: подключается в PROMPT_V1_02"
        modelButton.setLabel("Недоступно")
    }

    private fun onModelButton() {
        statusView.text = "STT-модель (Sherpa-ONNX) подключается в PROMPT_V1_02"
    }

    // Одна фраза через локальный движок, без сети.
    private fun onCheckOffline() {
        statusView.text = "STT-модель подключается в PROMPT_V1_02"
    }

    private fun pickModelFile() {
        statusView.text = "Импорт STT-модели подключается в PROMPT_V1_02"
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun copyModelLink() {
        statusView.text = "Ссылки на модели появятся в PROMPT_V1_02"
    }

    override fun onDestroy() {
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
        const val REQUEST_PICK_MODEL = 7101
    }
}
