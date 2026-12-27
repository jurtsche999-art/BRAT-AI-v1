package com.bratai.assistant

import android.content.Context

// Лента диалога главного экрана: последние реплики без пузырей.
// In-memory на 50 записей, в SharedPreferences — только последняя пара,
// чтобы после перезапуска приложение не начинало с пустого экрана.
class ChatFeed(
    private val store: Store,
    private val capacity: Int = 200
) {

    // Реальное хранилище вынесено в интерфейс: логика тестируется на JVM
    // с in-memory реализацией, Android подставляет SharedPreferences.
    interface Store {
        fun load(): List<String>
        fun save(lines: List<String>)
    }

    data class Line(val fromUser: Boolean, val text: String)

    private val items = ArrayList<Line>()

    init {
        store.load().forEach { raw -> decode(raw)?.let { items.add(it) } }
    }

    fun add(fromUser: Boolean, text: String) {

        // Лента рисует одну строку на реплику — многострочные сразу в одну.
        val trimmed = text.trim().replace('\n', ' ')

        if (trimmed.isEmpty()) return

        items.add(Line(fromUser, trimmed))

        while (items.size > capacity) {
            items.removeAt(0)
        }

        // Персистим только последнюю пару — больше лента и не показывает.
        store.save(items.takeLast(2).map { encode(it) })
    }

    // Последние count реплик, старые — в начале списка.
    // Экран рисует окно сам (прокрутка), поэтому отдаём весь буфер.
    fun all(): List<Line> = items.toList()

    fun lines(count: Int = 3): List<Line> = window(count, offset = 0)

    // Окно ленты со смещением от конца: offset 0 — самые новые реплики.
    // Прокрутка чата вверх/вниз листает именно это смещение.
    fun window(count: Int, offset: Int = 0): List<Line> {

        if (items.isEmpty()) return emptyList()

        // Смещение не выводит за пределы: минимум остаётся одна реплика (первая).
        val maxEnd = items.size
        val end = (maxEnd - offset.coerceAtLeast(0)).coerceIn(1, maxEnd)
        val start = (end - count).coerceAtLeast(0)

        return items.subList(start, end).toList()
    }

    // Сколько реплик всего — экран не листает дальше.
    fun size(): Int = items.size

    fun isEmpty(): Boolean = items.isEmpty()

    fun clear() {
        items.clear()
        store.save(emptyList())
    }

    private fun encode(line: Line): String {
        val flag = if (line.fromUser) 'u' else 'b'
        return flag.toString() + SEPARATOR + line.text
    }

    private fun decode(raw: String): Line? {

        if (raw.length < 2) return null

        val flag = raw[0]
        if (flag != 'u' && flag != 'b') return null
        if (raw[1] != SEPARATOR) return null

        val text = raw.substring(2).trim()
        if (text.isEmpty()) return null

        return Line(flag == 'u', text)
    }

    private companion object {
        const val SEPARATOR = '|'
    }

    // Хранилище на SharedPreferences для приложения.
    class PrefsStore(context: Context) : Store {

        private val prefs = context.getSharedPreferences("brat_chat_feed", Context.MODE_PRIVATE)

        override fun load(): List<String> {
            val raw = prefs.getString(KEY, null) ?: return emptyList()
            return if (raw.isEmpty()) emptyList() else raw.split(LINE_SPLIT)
        }

        override fun save(lines: List<String>) {
            if (lines.isEmpty()) {
                prefs.edit().remove(KEY).apply()
            } else {
                prefs.edit().putString(KEY, lines.joinToString(LINE_SPLIT)).apply()
            }
        }

        private companion object {
            const val KEY = "lines"
            const val LINE_SPLIT = "\n"
        }
    }
}
