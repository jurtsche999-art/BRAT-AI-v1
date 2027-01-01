package com.bratai.assistant

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.check.UnderstandingCheck
import com.bratai.assistant.query.QuestionClassifier
import com.bratai.assistant.speech.sherpa.SherpaModelManager
import com.bratai.assistant.speech.sherpa.SherpaRecognizerEngine
import com.bratai.assistant.speech.sherpa.SpeechEngines
import com.bratai.assistant.ui.components.AccentButton
import com.bratai.assistant.ui.UiCall
import com.bratai.assistant.ui.theme.Theme

// Экран «Проверка понимания»: 30 эталонных фраз. Тап по фразе → Sherpa слушает →
// показываю «услышано», «понято» (какое действие) и время ответа.
// Итог: сколько услышано верно, сколько понято верно, ложные запуски, среднее время.
class UnderstandingCheckScreen : Activity() {

    private lateinit var modelManager: SherpaModelManager

    private lateinit var sherpaEngine: SherpaRecognizerEngine

    private lateinit var statusView: TextView

    private lateinit var summaryView: TextView

    private lateinit var dictionaryParser: DictionaryParser

    private var qaQuestions: List<String> = emptyList()

    private val session = UnderstandingCheck.Session()

    private val rowViews = HashMap<Int, TextView>()

    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Theme.BG
        window.navigationBarColor = Theme.BG

        modelManager = SherpaModelManager(this)
        // Общий движок приложения: своя onnx-сессия здесь не поднимается.
        sherpaEngine = SpeechEngines.recognizer(this)

        loadDictionary()
        loadClassifierWords()
        loadQaQuestions()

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
                text = "Тапни фразу и произнеси её. Покажу, что услышал Sherpa и что понял, " +
                    "и сколько это заняло."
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

        root.addView(
            AccentButton(this, "Сводка").apply {
                onTap = { showSummary() }
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        )

        summaryView = TextView(this).apply {
            textSize = 13.5f
            setTextColor(Theme.TEXT)
            setPadding(0, 0, 0, dp(10))
        }

        root.addView(summaryView)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        UnderstandingCheck.PHRASES.forEachIndexed { index, reference ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))

                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(Theme.white(12))
                }

                isClickable = true

                setOnClickListener { checkPhrase(index) }
            }

            row.addView(
                TextView(this).apply {
                    text = "${index + 1}."
                    textSize = 13f
                    setTextColor(Theme.TEXT_MUTED)
                }
            )

            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }

            texts.addView(
                TextView(this).apply {
                    text = reference.phrase
                    textSize = 15f
                    setTextColor(Theme.TEXT)
                }
            )

            val result = TextView(this).apply {
                text = "ждёт: " + reference.expectation
                textSize = 12f
                setTextColor(Theme.TEXT_SECONDARY)
                setPadding(0, dp(2), 0, 0)
            }

            texts.addView(result)
            rowViews[index] = result

            row.addView(
                texts,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = dp(10) }
            )

            list.addView(row)

            list.addView(
                android.view.View(this).apply { setPadding(0, dp(6), 0, 0) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
            )
        }

        root.addView(
            ScrollView(this).apply { addView(list) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        setContentView(ScrollView(this).apply { addView(root) })

        showSummary()
    }

    // --- ассеты ---

    private fun loadDictionary() {

        dictionaryParser = try {

            val raw = assets.open("commands.json").bufferedReader().use { it.readText() }

            DictionaryParser(
                JsonCodec.parseArray(raw).mapNotNull { element ->
                    (element as? Map<*, *>)?.let { obj ->
                        val phrases = (obj["phrases"] as? List<*>)?.filterIsInstance<String>()
                        val action = obj["action"] as? String
                        val section = obj["section"] as? String ?: ""

                        if (phrases.isNullOrEmpty() || action == null) {
                            null
                        } else {
                            DictionaryParser.Entry(section, phrases, action)
                        }
                    }
                }
            )
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "словарь для проверки: ${e.message}")
            DictionaryParser(emptyList())
        }
    }

    private fun loadClassifierWords() {

        try {
            val raw = assets.open("classifier_words.json").bufferedReader().use { it.readText() }
            val obj = JsonCodec.parseObject(raw)

            QuestionClassifier.commandVerbs =
                (obj["command_verbs"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            QuestionClassifier.commandNouns =
                (obj["command_nouns"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            QuestionClassifier.questionWords =
                (obj["question_words"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "слова классификатора: ${e.message}")
        }
    }

    private fun loadQaQuestions() {

        qaQuestions = try {
            val raw = assets.open("qa_seed.json").bufferedReader().use { it.readText() }
            JsonCodec.parseArray(raw).mapNotNull { it["question"] as? String }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "затравка Q/A: ${e.message}")
            emptyList()
        }
    }

    // --- проверка одной фразы ---

    private fun checkPhrase(index: Int) {

        val reference = UnderstandingCheck.PHRASES.getOrNull(index) ?: return

        if (busy) {
            statusView.text = "Дождись окончания проверки"
            return
        }

        if (!modelManager.isModelReady()) {
            statusView.text = "Сначала скачай модель на экране «Голос»"
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            statusView.text = "Нужен доступ к микрофону"
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 201)
            return
        }

        // Загрузка модели только в фоне (на UI-потоке это ANR при 137 МБ).
        if (!sherpaEngine.isLoaded()) {
            statusView.text = "Загружаю модель…"
            sherpaEngine.loadModelAsync { ready ->
                UiCall.call(this) ui@{
                    if (ready) checkPhrase(index) else statusView.text = "Модель не открылась"
                }
            }
            return
        }

        // Движок общий: чужой сеанс (главный экран) гасим, иначе второй
        // startListening молча откажет, пока микрофон занят.
        sherpaEngine.stop()

        busy = true

        statusView.text = "${index + 1}. Слушаю: \"${reference.phrase}\""

        sherpaEngine.startListening(
            onPartial = { partial ->
                UiCall.call(this) ui@{
                    statusView.text = "${index + 1}. Слышу: $partial"
                }
            },
            onFinal = { recognized ->
                UiCall.call(this) ui@{ finishCheck(reference, index, recognized) }
            },
            onError = { message ->
                UiCall.call(this) ui@{
                    busy = false
                    statusView.text = "${index + 1}. $message"
                }
            }
        )
    }

    private fun finishCheck(
        reference: UnderstandingCheck.Reference,
        index: Int,
        recognized: String
    ) {

        busy = false

        // Время от конца фразы (распознавание завершено) до готового ответа.
        val startedAt = System.currentTimeMillis()

        val understanding = UnderstandingCheck.understand(
            recognized,
            dictionaryParser,
            qaQuestions
        )

        val latency = System.currentTimeMillis() - startedAt

        val result = session.add(reference, index + 1, recognized, understanding, latency)

        val mark = when {
            result.heardCorrect && result.understoodCorrect -> "ок"
            result.falseStart -> "ложный запуск"
            !result.heardCorrect -> "услышано неверно"
            else -> "не понято"
        }

        statusView.text = "${index + 1}. Услышал: \"$recognized\" · понял: ${understanding.text} " +
            "(${understanding.kind}) · $latency мс · $mark"

        rowViews[index]?.text =
            "услышано: $recognized · понято: ${understanding.text} · $latency мс · $mark"

        rowViews[index]?.setTextColor(if (result.heardCorrect && result.understoodCorrect) Theme.TEXT else Theme.TEXT_SECONDARY)

        saveToJournal(reference, index + 1, recognized, understanding, latency)

        showSummary()
    }

    // Журнал понимания: пометка «проверка v1», чтобы отличать от обычных фраз.
    private fun saveToJournal(
        reference: UnderstandingCheck.Reference,
        number: Int,
        recognized: String,
        understanding: UnderstandingCheck.Understanding,
        latency: Long
    ) {

        try {

            val log = UnderstandingLog(SharedPreferencesLogStorage(this))

            val id = log.add(
                "проверка v1[$number]: ${reference.phrase}",
                recognized,
                "проверка v1"
            )

            log.update(id, understanding.kind + " · " + latency + " мс")

        } catch (e: Exception) {
            android.util.Log.w("BRAT", "журнал проверки: ${e.message}")
        }
    }

    private fun showSummary() {
        summaryView.text = session.summary().text()
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    override fun onDestroy() {
        // Движок общий: освобождает владелец (MainActivity.onDestroy), здесь только стоп.
        sherpaEngine.stop()
        super.onDestroy()
    }
}