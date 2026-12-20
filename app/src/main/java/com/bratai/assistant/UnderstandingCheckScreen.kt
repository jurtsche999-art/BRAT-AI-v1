package com.bratai.assistant

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.ui.theme.Theme

// Экран «Проверка понимания»: 30 эталонных фраз. Тап по фразе →
// локальное распознавание (двухпроходное) → показ результата и прохода.
// Каждый результат пишется в журнал понимания с пометкой прохода.
class UnderstandingCheckScreen : Activity() {

    private lateinit var statusView: TextView

    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Theme.BG
        window.navigationBarColor = Theme.BG

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
            setBackgroundColor(Theme.BG)
        }

        root.addView(
            TextView(this).apply {
                text = "Проверка понимания"
                textSize = 24f
                setTextColor(Theme.TEXT)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(0, dp(6), 0, dp(6))
            }
        )

        root.addView(
            TextView(this).apply {
                text = "Тапни фразу и произнеси её. Покажу, что услышал и каким проходом."
                textSize = 13f
                setTextColor(Theme.TEXT_SECONDARY)
                setPadding(0, 0, 0, dp(12))
            }
        )

        statusView = TextView(this).apply {
            textSize = 14f
            setTextColor(Theme.TEXT_SEGMENT_ACTIVE)
            setPadding(0, 0, 0, dp(10))
        }

        root.addView(statusView)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        REFERENCE_PHRASES.forEachIndexed { index, phrase ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))

                val background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Theme.white(12))
                }

                this.background = background
                isClickable = true

                setOnClickListener { checkPhrase(phrase, index + 1) }
            }

            row.addView(
                TextView(this).apply {
                    text = "${index + 1}."
                    textSize = 13f
                    setTextColor(Theme.TEXT_MUTED)
                }
            )

            row.addView(
                TextView(this).apply {
                    text = phrase
                    textSize = 15f
                    setTextColor(Theme.TEXT)
                    setPadding(dp(10), 0, 0, 0)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )

            row.tag = "row_$index"

            list.addView(row)

            list.addView(
                android.view.View(this).apply { setPadding(0, dp(6), 0, 0) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
            )
        }

        val scroll = ScrollView(this).apply {
            addView(list)
        }

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(ScrollView(this).apply { addView(root) })
    }

    // Движок распознавания подключается в PROMPT_V1_02.
    private fun checkPhrase(phrase: String, number: Int) {
        statusView.text = "$number. Движок распознавания подключается в PROMPT_V1_02"
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }


    override fun onDestroy() {
        super.onDestroy()
    }

    private val REFERENCE_PHRASES = listOf(
        "который час",
        "сколько время",
        "какое сегодня число",
        "какой сегодня день",
        "поставь будильник на семь",
        "разбуди в семь",
        "напомни через час про зарядку",
        "включи музыку",
        "выключи музыку",
        "пауза",
        "следующий",
        "громче",
        "тише",
        "открой ютуб",
        "открыть телеграм",
        "запусти спотифай",
        "что мне пришло",
        "что пишут в телеграме",
        "что важного",
        "запомни, что мой автомобиль Volvo",
        "у меня собака Бобик",
        "какая у меня собака",
        "что ты обо мне помнишь",
        "сколько зарядки",
        "что у тебя с памятью",
        "я устал",
        "спасибо",
        "привет",
        "как дела",
        "стоп"
    )

}