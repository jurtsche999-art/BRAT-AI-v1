package com.bratai.assistant.speech.sherpa

import java.io.File

// Одна модель распознавания — GigaAM-v3, скачивается по кнопке (задание 01.01.27).
//
// Что здесь:
//   * адреса файлов и их размеры/хэши (проверка после скачивания);
//   * куда кладём: files/models/gigaam/
//   * как понимаем «модель готова»;
//   * строка состояния для экрана настроек.
//
// Никакого выбора моделей, zip-импорта и списков: одна модель, одна кнопка.
// Логика без Android — проверяется тестами на JVM.
object GigaModel {

    const val DIR = "gigaam"

    const val ONNX = "gigaam_v3_e2e_ctc_int8.onnx"
    const val TOKENS = "gigaam_v3_e2e_ctc_tokens.txt"
    const val VAD = "silero_vad.onnx"

    const val ONNX_URL =
        "https://huggingface.co/Smirnov75/GigaAM-v3-sherpa-onnx/resolve/main/gigaam_v3_e2e_ctc_int8.onnx"
    const val TOKENS_URL =
        "https://huggingface.co/Smirnov75/GigaAM-v3-sherpa-onnx/resolve/main/gigaam_v3_e2e_ctc_tokens.txt"

    // VAD — маленький файл из релиза sherpa (608 КБ), качается один раз вместе с моделью.
    const val VAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"

    const val ONNX_BYTES = 319_869_121L
    const val ONNX_SHA256 = "0aacb41f70f0f5aaac4b45dd430337b9e16b180f22c72af04db8516e7609c3c0"

    const val TOKENS_BYTES = 2_006L
    const val TOKENS_SHA256 = "f8eb9b115e2748db9c40a5897cae11dd0678cc0b40fd7e25f8c43b3bf28715e4"

    const val VAD_BYTES = 643_854L

    // Сколько ждём подъёма модели после скачивания (задание: не уложились — «не загрузилась»).
    const val LOAD_TIMEOUT_MS = 90_000L

    data class FileSpec(val name: String, val url: String, val bytes: Long, val sha256: String)

    // Что качаем. Пустой sha256 — сверяем только размер (у VAD хэш не фиксируем).
    val FILES: List<FileSpec> = listOf(
        FileSpec(ONNX, ONNX_URL, ONNX_BYTES, ONNX_SHA256),
        FileSpec(TOKENS, TOKENS_URL, TOKENS_BYTES, TOKENS_SHA256),
        FileSpec(VAD, VAD_URL, VAD_BYTES, "")
    )

    // Модель готова: главный файл нужного размера и tokens на месте.
    fun isReady(dir: File, expectedBytes: Long = ONNX_BYTES): Boolean =
        File(dir, ONNX).let { it.isFile && it.length() == expectedBytes } &&
            File(dir, TOKENS).isFile

    // Есть ли вообще скачанные байты (для статуса «скачана / нет»).
    fun hasAny(dir: File): Boolean =
        File(dir, ONNX).isFile || File(dir, TOKENS).isFile || File(dir, VAD).isFile

    // Строка статуса для настроек.
    fun status(dir: File): String = when {
        isReady(dir) -> "GigaAM-v3 скачана"
        hasAny(dir) -> "Скачана не полностью — нажми «Скачать» ещё раз"
        else -> "GigaAM-v3 не скачана"
    }

    fun onnxPath(dir: File): String = File(dir, ONNX).absolutePath

    fun tokensPath(dir: File): String = File(dir, TOKENS).absolutePath

    fun vadPath(dir: File): String = File(dir, VAD).absolutePath

    // Строка журнала при загрузке модели.
    fun logLine(dir: File): String =
        "stt: model_type=nemo → ветка=nemo, hotwords выключены; модель=" + onnxPath(dir)

    // Формат процентов для строки прогресса: «Скачиваю 42%».
    fun progressText(percent: Int): String =
        if (percent >= 0) "Скачиваю $percent%" else "Скачиваю ${-percent} МБ"
}