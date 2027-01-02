package com.bratai.assistant.ui

// Состояния главного экрана и чистая логика (тесты на JVM без Android).
// Редизайн 26.12.26: пилюля и сфера ушли, состояние живёт в ободке кнопки,
// строки диалога — на градиентном оверлее.

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR,

    // Модель выгружена из памяти (простой): серое пунктирное кольцо.
    MODEL_UNLOADED,

    // Модель грузится: кольцо заполняется по кругу.
    MODEL_LOADING
}

// Цвет ободка по состоянию — палитра C «Холодный туман».
object RingPalette {

    const val IDLE = 0xFFA3B0BD.toInt()
    const val LISTENING = 0xFF2E6F8E.toInt()
    const val THINKING = 0xFF4B6CA8.toInt()
    const val SPEAKING = 0xFF2C8C8C.toInt()
    const val ERROR = 0xFFB45B57.toInt()

    // Голубая подсветка из-под кнопки в «слушаю»: #7FB8DA, альфа 0.35 в центре.
    const val LISTENING_GLOW = 0xFF7FB8DA.toInt()
    const val LISTENING_GLOW_ALPHA = 0.35f

    // Пунктир «модель выгружена» — тот же нейтральный серый.
    const val UNLOADED = IDLE

    fun color(state: OrbState): Int {
        return when (state) {
            OrbState.IDLE -> IDLE
            OrbState.LISTENING -> LISTENING
            OrbState.THINKING -> THINKING
            OrbState.SPEAKING -> SPEAKING
            OrbState.ERROR -> ERROR
            OrbState.MODEL_UNLOADED -> UNLOADED
            OrbState.MODEL_LOADING -> LISTENING
        }
    }

    // Кольцо вообще не рисуем в «слушаю» — там подсветка снизу, не ореол.
    fun ringVisible(state: OrbState): Boolean = state != OrbState.LISTENING

    fun dashed(state: OrbState): Boolean = state == OrbState.MODEL_UNLOADED
}

// Пузыри ленты: «ты» справа и темнее, «брат» слева и светлее.
// Альфа подложки пузыря: 0,98 — на ярких обоях текст иначе не читается
// (задание 02.01.27: пузырь был полупрозрачный и «наезжал» на иконки).
object BubblePalette {
    const val USER = 0xFFD3DDE7.toInt()      // холодный серо-голубой, темнее
    const val ASSISTANT = 0xFFF2F5F8.toInt() // светлый, почти белый
    const val TEXT = 0xFF1A2129.toInt()
}

// Палитра C главного экрана: фон оверлея и текст.
object OverlayPalette {

    const val BG = 0xFFF0F3F6.toInt()
    const val TEXT = 0xFF1A2129.toInt()
    const val TEXT_SECONDARY = 0xFF58636F.toInt()
}

// Альфа градиентного оверлея. yNorm: 0 у нижней кромки, 1 у верхней.
// 0..0.33 — плотно (1.0); 0.33..0.50 — затухание 1.0 → 0.0; выше 0.50 — прозрачно.
object OverlayAlpha {

    // Плотность подложки пузыря (было 0,92 — мало на ярких обоях).
    const val BUBBLE_ALPHA = 0.98f

    // Тень под пузырём, dp: отделяет его от иконок рабочего стола.
    const val BUBBLE_SHADOW_DP = 3f

    // Растворение начинается выше — с 45 % высоты (было 50), чтобы нижние
    // строки оставались полными, а не полупрозрачными.
    const val FADE_START = 0.33f
    const val FADE_END = 0.45f

    fun alpha(yNorm: Float): Float {
        val value = (FADE_END - yNorm) / (FADE_END - FADE_START)
        return value.coerceIn(0f, 1f)
    }

    // Рисовать ли строку на высоте yNorm: выше 50% — не рисуем вообще.
    fun visible(yNorm: Float): Boolean {
        return yNorm < FADE_END
    }

    // Затухание ТЕКСТА у верхней кромки: полная яркость до 55 % высоты,
    // к 80 % — вдвое слабее (задание 02.01.27: подложка плотная, растворяется
    // только текст и только наверху).
    const val TEXT_FADE_START = 0.55f
    const val TEXT_FADE_END = 0.80f

    fun textAlpha(yNorm: Float): Float {
        if (yNorm <= TEXT_FADE_START) return 1f
        val k = (yNorm - TEXT_FADE_START) / (TEXT_FADE_END - TEXT_FADE_START)
        return (1f - k * 0.5f).coerceIn(0.4f, 1f)
    }
}

// Префикс строки ленты.
object ChatPrefix {

    const val USER = "ты"
    const val BOT = "брат"

    fun forLine(fromUser: Boolean): String {
        return if (fromUser) USER else BOT
    }
}

// Куда ведут шестерёнка и ярлыки настроек — проверяется тестом.
object MainRoutes {

    const val MEMORY = "MemoryScreen"
    const val JOURNAL = "UnderstandingLogScreen"
    const val EVENTS = "NotificationsScreen"
    const val CHECK = "UnderstandingCheckScreen"
    const val SETTINGS = "SettingsScreen"

    fun target(tile: String): String {

        return when (tile) {

            "memory" -> MEMORY
            "journal" -> JOURNAL
            "events" -> EVENTS
            "check" -> CHECK
            "settings" -> SETTINGS

            else -> SETTINGS
        }
    }
}

// Перенос строки ленты по словам без обрезки: ellipsize резал ответ «…»,
// хотя в озвучке текст целый. measure — ширина строки (в приложении Paint).
object ChatLineWrapper {

    fun wrap(text: String, maxWidth: Float, measure: (String) -> Float): List<String> {

        val rows = ArrayList<String>()

        if (text.isEmpty()) {
            rows.add("")
            return rows
        }

        var current = ""
        var widthLimit = maxWidth

        for (word in text.split(' ')) {

            if (word.isEmpty()) continue

            val candidate = if (current.isEmpty()) word else "$current $word"

            if (measure(candidate) <= widthLimit) {
                current = candidate
                continue
            }

            if (current.isNotEmpty()) {
                rows.add(current)
                current = ""
                widthLimit = maxWidth
            }

            // Слово длиннее строки — режем по символам (адрес/URL без пробелов).
            if (measure(word) > widthLimit) {

                var chunk = ""

                for (char in word) {
                    val next = chunk + char
                    if (measure(next) > widthLimit && chunk.isNotEmpty()) {
                        rows.add(chunk)
                        chunk = char.toString()
                    } else {
                        chunk = next
                    }
                }

                current = chunk
            } else {
                current = word
            }
        }

        if (current.isNotEmpty()) rows.add(current)

        if (rows.isEmpty()) rows.add("")

        return rows
    }
}
