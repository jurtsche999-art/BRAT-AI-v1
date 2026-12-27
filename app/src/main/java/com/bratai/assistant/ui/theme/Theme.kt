package com.bratai.assistant.ui.theme

import android.graphics.Color

// Тема приложения — палитра C «Холодный туман» (утверждена владельцем).
// Раньше здесь была тёмная золотая схема; все экраны (настройки, память,
// журнал, события) берут цвета отсюда, поэтому смена палитры одна на всех.
object Theme {

    // Фон экранов.
    const val BG = 0xFFF0F3F6.toInt()

    // Панели и карточки — темнее фона на полтона.
    const val PANEL = 0xFFE6EBF0.toInt()
    const val CARD = 0xFFFBFCFD.toInt()
    const val LINE = 0xFFD6DEE6.toInt()

    // Текст.
    const val TEXT = 0xFF1A2129.toInt()
    const val TEXT_SECONDARY = 0xFF58636F.toInt()
    const val TEXT_MUTED = 0xFF8A96A3.toInt()
    const val TEXT_TILE = 0xFF1A2129.toInt()
    const val TEXT_ON_ACCENT = 0xFFFFFFFF.toInt()
    const val TEXT_SEGMENT_ACTIVE = 0xFF1A2129.toInt()

    // Акценты — те же, что кольцо кнопки на главном.
    const val ACCENT = 0xFF2E6F8E.toInt()
    const val ACCENT_DEEP = 0xFF255A73.toInt()
    const val SUCCESS = 0xFF2C8C8C.toInt()
    const val ERROR = 0xFFB45B57.toInt()

    fun accent(alpha: Int): Int = applyAlpha(ACCENT, alpha)

    fun deep(alpha: Int): Int = applyAlpha(ACCENT_DEEP, alpha)

    fun white(alpha: Int): Int = applyAlpha(Color.WHITE, alpha)

    fun black(alpha: Int): Int = applyAlpha(Color.BLACK, alpha)

    fun cool(alpha: Int): Int = applyAlpha(ACCENT, alpha)

    fun warm(alpha: Int): Int = applyAlpha(0xFFD6DEE6.toInt(), alpha)

    // alpha 0..255
    private fun applyAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)
    }
}
