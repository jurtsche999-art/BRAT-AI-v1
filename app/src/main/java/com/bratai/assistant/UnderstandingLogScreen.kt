package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Экран журнала понимания: что услышал, что понял, что выполнил,
// что поправил пользователь. Никакой отправки наружу.
class UnderstandingLogScreen : Activity() {

    private lateinit var log: UnderstandingLog
    private lateinit var listLayout: LinearLayout
    private lateinit var filterButton: Button

    private var onlyCorrections = false

    private companion object {
        const val REQUEST_EXPORT = 7301
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        log = UnderstandingLog(SharedPreferencesLogStorage(this))

        window.statusBarColor = Color.rgb(15, 15, 15)
        window.navigationBarColor = Color.rgb(15, 15, 15)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(15, 15, 15))
        }

        val title = TextView(this).apply {
            text = "Журнал понимания"
            textSize = 26f
            setTextColor(Color.WHITE)
            setPadding(0, 10, 0, 4)
        }

        val clearButton = Button(this).apply {
            text = "Очистить журнал"
            textSize = 14f
            setOnClickListener { confirmClearAll() }
        }

        filterButton = Button(this).apply {
            text = "Только с поправками"
            textSize = 15f
            setOnClickListener {
                onlyCorrections = !onlyCorrections
                text = if (onlyCorrections) "Все записи" else "Только с поправками"
                rebuildList()
            }
        }

        val copyButton = Button(this).apply {
            text = "Копировать всё"
            textSize = 15f
            setOnClickListener { copyEverything() }
        }

        val topButton = Button(this).apply {
            text = "Топ непонятого"
            textSize = 15f
            setOnClickListener { showTopUnrecognized() }
        }

        val exportButton = Button(this).apply {
            text = "Выписать непонятое"
            textSize = 15f
            setOnClickListener { exportUnrecognized() }
        }

        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this).apply {
            addView(listLayout)
        }

        root.addView(title)
        root.addView(clearButton)
        root.addView(filterButton)
        root.addView(copyButton)
        root.addView(topButton)
        root.addView(exportButton)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        root.fitsSystemWindows = true

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // Журнал мог пополниться, пока экран был закрыт.
        log = UnderstandingLog(SharedPreferencesLogStorage(this))
        rebuildList()
    }

    private fun rebuildList() {

        listLayout.removeAllViews()

        val entries = if (onlyCorrections) {
            log.withCorrections()
        } else {
            log.all()
        }

        if (entries.isEmpty()) {

            listLayout.addView(
                TextView(this).apply {
                    text = "Журнал пуст"
                    textSize = 18f
                    setTextColor(Color.LTGRAY)
                    gravity = Gravity.CENTER
                    setPadding(0, 60, 0, 60)
                }
            )

            return
        }

        entries.forEach { entry ->

            listLayout.addView(buildRow(entry))

            listLayout.addView(
                TextView(this).apply {
                    setBackgroundColor(Color.rgb(40, 40, 40))
                    height = 1
                }
            )
        }
    }

    private fun buildRow(entry: UnderstandingEntry): LinearLayout {

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 20, 16, 20)
            setBackgroundColor(Color.rgb(24, 24, 24))
        }

        row.addView(
            TextView(this).apply {
                text = entry.phrase
                textSize = 15f
                setTextColor(Color.WHITE)
            }
        )

        row.addView(
            TextView(this).apply {
                text = entry.resolved + " · " + entry.confidence
                textSize = 13f
                setTextColor(Color.rgb(150, 150, 150))
                setPadding(0, 4, 0, 0)
            }
        )

        val details = buildString {
            append("выполнил: ")
            append(entry.executed ?: "ничего")
            if (entry.correction != null) {
                append("\nпоправка: ")
                append(entry.correction)
            }
            append("\n")
            append(SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(entry.timestamp)))
        }

        row.addView(
            TextView(this).apply {
                text = details
                textSize = 12f
                setTextColor(Color.GRAY)
                setPadding(0, 4, 0, 0)
            }
        )

        if (entry.correction != null) {

            row.addView(
                Button(this).apply {
                    text = "В Q/A"
                    textSize = 12f
                    setOnClickListener { repairWithCorrection(entry) }
                }
            )
        }

        val deleteButton = Button(this).apply {
            text = "✕ удалить"
            textSize = 12f
            setOnClickListener { confirmDelete(entry) }
        }

        row.addView(deleteButton)

        return row
    }

    private fun confirmDelete(entry: com.bratai.assistant.UnderstandingEntry) {

        AlertDialog.Builder(this)
            .setTitle("Удалить запись?")
            .setMessage(entry.phrase)
            .setPositiveButton("Удалить") { _, _ ->
                log.delete(entry.id)
                log = UnderstandingLog(SharedPreferencesLogStorage(this))
                rebuildList()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmClearAll() {

        AlertDialog.Builder(this)
            .setTitle("Очистить журнал?")
            .setMessage("Будут удалены все фразы, включая поправки.")
            .setPositiveButton("Очистить") { _, _ ->
                log.clear()
                rebuildList()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // Выгрузка в .txt через SAF: сначала показываем сводку, потом файл.
    private fun exportUnrecognized() {

        val entries = log.all()

        val summary = UnderstandingInsights.exportSummary(entries)

        AlertDialog.Builder(this)
            .setTitle("Выписать непонятое")
            .setMessage(summary + "\n\nЧувствительные фразы (пароли, коды, адреса) будут заменены на <скрыто>.")
            .setPositiveButton("Выбрать файл") { _, _ -> pickExportFile() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun pickExportFile() {

        val intent = android.content.Intent(
            android.content.Intent.ACTION_CREATE_DOCUMENT
        ).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TITLE, "brat_непонятое.txt")
        }

        startActivityForResult(intent, REQUEST_EXPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK) return

        val uri = data?.data ?: return

        try {

            val text = UnderstandingInsights.exportAsDictionaryTable(log.all())

            contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
            }

            AlertDialog.Builder(this)
                .setTitle("Готово")
                .setMessage("Файл записан. Формат годится для словаря.")
                .setPositiveButton("Ок", null)
                .show()
        } catch (e: Exception) {
            AlertDialog.Builder(this)
                .setTitle("Не записалось")
                .setMessage(e.message ?: "неизвестная ошибка")
                .setPositiveButton("Ок", null)
                .show()
        }
    }

    private fun showTopUnrecognized() {

        val entries = log.all()

        val top = UnderstandingInsights.topUnrecognized(entries, limit = 20)

        if (top.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Топ непонятого")
                .setMessage("Непонятого пока нет.")
                .setPositiveButton("Ок", null)
                .show()
            return
        }

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 10, 28, 10)
        }

        top.forEach { group ->

            list.addView(
                TextView(this).apply {
                    text = "${group.phrase} — ${group.count} раз"
                    textSize = 15f
                    setTextColor(Color.WHITE)
                    setPadding(0, 6, 0, 2)
                }
            )

            list.addView(
                Button(this).apply {
                    text = "В Q/A"
                    textSize = 12f
                    setOnClickListener {

                        showAddToQa(group.phrase, null)
                    }
                }
            )
        }

        val scroll = ScrollView(this).apply { addView(list) }

        AlertDialog.Builder(this)
            .setTitle("Топ непонятого")
            .setView(scroll)
            .setPositiveButton("Копировать отчёт") { _, _ ->

                val clipboard =
                    getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager

                clipboard.setPrimaryClip(
                    android.content.ClipData.newPlainText(
                        "Топ непонятого",
                        UnderstandingInsights.reportText(entries)
                    )
                )
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    // Занести фразу в Q/A-память: вопрос = фраза, ответ вводит человек.
    private fun showAddToQa(question: String, suggested: String?) {

        val qa = com.bratai.assistant.memory.QaMemory(SharedPreferencesQaStorage(this))

        val input = EditText(this).apply {
            hint = "Что отвечать на «$question»"
            setText(suggested ?: "")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        AlertDialog.Builder(this)
            .setTitle("В Q/A: $question")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->

                val answer = input.text.toString().trim()

                if (answer.isNotEmpty()) {
                    qa.add(question, listOf(answer), "из журнала")
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // Из записи с поправкой: сразу занести правильную пару.
    private fun repairWithCorrection(entry: UnderstandingEntry) {

        val wanted = entry.correction ?: return

        showAddToQa(entry.phrase, wanted)
    }

    private fun copyEverything() {

        val text = log.all().joinToString("\n") { entry ->
            listOfNotNull(
                SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(entry.timestamp)),
                entry.phrase,
                entry.resolved + " (" + entry.confidence + ")",
                entry.executed?.let { "executed=" + it },
                entry.correction?.let { "correction=" + it }
            ).joinToString(" | ")
        }

        val clipboard =
            getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        clipboard.setPrimaryClip(
            ClipData.newPlainText("BRAT журнал", text)
        )

        Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
    }
}
