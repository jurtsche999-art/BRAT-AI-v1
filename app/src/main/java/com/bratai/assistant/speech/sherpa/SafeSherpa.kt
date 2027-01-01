package com.bratai.assistant.speech.sherpa

import java.io.File

// Safesherpa: распознаватель, который не умирает от горячих слов.
//
// Что было (tombstones tombstone_30/31/00, 01.01.27 12:11): поток brat-sherpa-stt →
// OnlineRecognizer.getResult → std::out_of_range: unordered_map::at: key not found.
// Так sherpa 1.12.13 реагирует на hotwords, которые не удалось разложить в BPE:
// EncodeHotwords ловит OOV, но граф ContextGraph всё равно строится на частичных
// данных, и поиск токена по карте падает в нативном коде — Kotlin-catch не спасает.
//
// Решение без угадывания: распознаватель поднимается в ДВУХ вариантах —
//   основной  — с hotwords (boost узнаваемости команд),
//   запасной  — тот же zipformer БЕЗ hotwords (пустой файл), он падать не может.
// Сессия-«зонд» создаётся при загрузке модели и прогоняется на тишине: если натив
// падает, процесс просто перезапустится, а выбор варианта сохранится в настройках.
// Поэтому второй запуск уже не падает: используется запасной распознаватель.
//
// Логика выбора — чистая (без Android), проверяется тестами на JVM.
object SafeSherpa {

    const val KEY_VARIANT = "stt_variant"
    const val VARIANT_HOTWORDS = "hotwords"
    const val VARIANT_PLAIN = "plain"

    // Тишина для прогона сессии: 1,5 с нулей при 16 кГц.
    fun silence(sampleRate: Int = 16000, seconds: Float = 1.5f): FloatArray =
        FloatArray((sampleRate * seconds).toInt())

    // Какой вариант использовать при загрузке.
    fun variant(saved: String?): String =
        if (saved == VARIANT_PLAIN) VARIANT_PLAIN else VARIANT_HOTWORDS

    // Файл hotwords для варианта: основной — настоящий, запасной — пустой.
    fun hotwordsFor(variant: String, real: File, empty: File): File =
        if (variant == VARIANT_PLAIN) empty else real

    // Модель сюда не годится, если у папки нет tokens (дальше sherpa всё равно упадёт).
    fun tokensMissing(dir: File): Boolean =
        dir.listFiles()?.none {
            it.isFile && it.name.lowercase().contains("tokens") &&
                it.name.lowercase().endsWith(".txt")
        } ?: true
}