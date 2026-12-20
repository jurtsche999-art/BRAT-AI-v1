package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.memory.QaFact
import com.bratai.assistant.memory.QaMemory
import com.bratai.assistant.ui.theme.Theme

// Экран «Диалоги»: пары «вопрос → ответ». Правка, добавление варианта,
// удаление с подтверждением. Пустое состояние — с подсказкой.
class QaScreen : Activity() {

    private lateinit var qaMemory: QaMemory

    private lateinit var listContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Theme.BG
        window.navigationBarColor = Theme.BG

        qaMemory = QaMemory(SharedPreferencesQaStorage(this))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
            setBackgroundColor(Theme.BG)
        }

        root.addView(
            TextView(this).apply {
                text = "Диалоги"
                textSize = 24f
                setTextColor(Theme.TEXT)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(0, dp(6), 0, dp(4))
            }
        )

        root.addView(
            TextView(this).apply {
                text = "Пара: на какой вопрос — что отвечать. Голосом: «запомни на вопрос … — …»"
                textSize = 13f
                setTextColor(Theme.TEXT_SECONDARY)
                setPadding(0, 0, 0, dp(10))
            }
        )

        root.addView(
            android.widget.Button(this).apply {
                text = "Добавить пару"
                setOnClickListener { showAddDialog() }
            }
        )

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }

        root.addView(
            ScrollView(this).apply {
                addView(listContainer)
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        rebuild()
    }

    private fun rebuild() {

        listContainer.removeAllViews()

        val facts = qaMemory.all()

        if (facts.isEmpty()) {

            listContainer.addView(
                TextView(this).apply {
                    text = "Пока пусто. Добавь пару: как на вопрос отвечать.\n" +
                        "Например: «кто ты» → «я Артём, твой цифровой брат»."
                    textSize = 14f
                    setTextColor(Theme.TEXT_SECONDARY)
                    setPadding(0, dp(24), 0, 0)
                    gravity = Gravity.CENTER
                }
            )

            return
        }

        facts.forEach { fact ->

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))

                val background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Theme.white(12))
                }

                this.background = background

                val extra = if (fact.answers.size > 1) {
                    " (+${fact.answers.size - 1} варианта)"
                } else {
                    ""
                }

                addView(
                    TextView(this@QaScreen).apply {
                        text = "В: ${fact.question}"
                        textSize = 15f
                        setTextColor(Theme.TEXT)
                    }
                )

                addView(
                    TextView(this@QaScreen).apply {
                        text = "О: ${fact.answers.first()}$extra"
                        textSize = 14f
                        setTextColor(Theme.TEXT_SECONDARY)
                        setPadding(0, dp(4), 0, 0)
                    }
                )

                val buttons = LinearLayout(this@QaScreen).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, 0)
                }

                buttons.addView(
                    android.widget.Button(this@QaScreen).apply {
                        text = "Править"
                        textSize = 12f
                        setOnClickListener { showEditDialog(fact) }
                    }
                )

                buttons.addView(
                    android.widget.Button(this@QaScreen).apply {
                        text = "Удалить"
                        textSize = 12f
                        setOnClickListener { confirmDelete(fact) }
                    }
                )

                addView(buttons)
            }

            listContainer.addView(card)

            listContainer.addView(
                android.view.View(this).apply { setPadding(0, dp(6), 0, 0) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
            )
        }
    }

    private fun showAddDialog() {

        val question = EditText(this).apply {
            hint = "На какой вопрос отвечать"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        val answer = EditText(this).apply {
            hint = "Что отвечать"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }

        container.addView(question)
        container.addView(answer)

        AlertDialog.Builder(this)
            .setTitle("Новая пара")
            .setView(container)
            .setPositiveButton("Сохранить") { _, _ ->

                val q = question.text.toString().trim()
                val a = answer.text.toString().trim()

                if (q.isNotEmpty() && a.isNotEmpty()) {
                    qaMemory.add(q, listOf(a), "вручную с экрана")
                    rebuild()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showEditDialog(fact: QaFact) {

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
        }

        val question = EditText(this).apply {
            hint = "Вопрос"
            setText(fact.question)
            setTextColor(Color.WHITE)
        }

        container.addView(question)

        val answerFields = mutableListOf<EditText>()

        val answersBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun refreshFields() {

            answersBlock.removeAllViews()

            answerFields.clear()

            repeat(3) { index ->

                val field = EditText(this@QaScreen).apply {
                    hint = "Вариант ответа ${index + 1}"
                    setText(fact.answers.getOrNull(index) ?: "")
                    setTextColor(Color.WHITE)
                }

                answerFields.add(field)
                answersBlock.addView(field)
            }

            answersBlock.addView(
                android.widget.Button(this@QaScreen).apply {
                    text = "Ещё вариант"
                    textSize = 12f
                    setOnClickListener { refreshFields() }
                }
            )
        }

        refreshFields()

        container.addView(answersBlock)

        AlertDialog.Builder(this)
            .setTitle("Правка пары")
            .setView(container)
            .setPositiveButton("Сохранить") { _, _ ->

                val answers = answerFields.map { it.text.toString().trim() }
                    .filter { it.isNotEmpty() }
                    .take(3)

                if (answers.isNotEmpty()) {
                    qaMemory.replace(fact.id, answers, "правка с экрана")
                }

                rebuild()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmDelete(fact: QaFact) {

        AlertDialog.Builder(this)
            .setTitle("Удалить пару?")
            .setMessage("«${fact.question}» → «${fact.answers.first()}»")
            .setPositiveButton("Удалить") { _, _ ->
                qaMemory.delete(fact.id)
                rebuild()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}