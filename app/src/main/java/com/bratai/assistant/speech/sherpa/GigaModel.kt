package com.bratai.assistant.speech.sherpa

import java.io.File

// Одна модель распознавания — GigaAM-v3, скачивается по кнопке (задание 01.01.27).
//
// ВАЖНО про файл: исходный gigaam_v3_e2e_ctc_int8.onnx из HF (sha256 0aacb41f…)
// выгружен из PyTorch со всеми неиспользуемыми импортами opset-доменов
// (ai.onnx.ml = 5, com.microsoft.*, org.pytorch.aten). onnxruntime внутри sherpa
// такой модели не прощает: Ort::Exception → SIGABRT в нативном коде
// (tombstone_06, 01.01.27 22:19). Починка по просьбе владельца — перепаковать
// ModelProto, убрав лишние записи opset_import (ai.onnx.ml → 4). Сам граф,
// веса и метаданные не меняются; файл становится 319 868 980 Б.
//
// Поэтому качаем ИСПРАВЛЕННЫЙ файл из релиза репозитория, а не сырой из HF.
// Логика без Android — проверяется тестами на JVM.
object GigaModel {

    const val DIR = "gigaam"

    const val ONNX = "gigaam_v3_e2e_ctc_int8.onnx"
    const val TOKENS = "gigaam_v3_e2e_ctc_tokens.txt"
    const val VAD = "silero_vad.onnx"

    // Исправленный файл (opset-домены вычищены), релиз проекта.
    const val ONNX_URL =
        "https://github.com/jurtsche999-art/BRAT-AI-v1/releases/download/asr-gigaam-v3/gigaam_v3_e2e_ctc_int8.onnx"

    const val TOKENS_URL =
        "https://huggingface.co/Smirnov75/GigaAM-v3-sherpa-onnx/resolve/main/gigaam_v3_e2e_ctc_tokens.txt"

    const val VAD_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx"

    // Размер и хэш исправленного файла.
    const val ONNX_BYTES = 319_868_980L
    const val ONNX_SHA256 = "89f49b3185838b033f358ec8ea73e2690bf2db593a02777b93dc8f5490e700b7"

    // Файл из HF — для справки: он в sherpa не грузится (opset ai.onnx.ml = 5).
    const val ONNX_RAW_SHA256 = "0aacb41f70f0f5aaac4b45dd430337b9e16b180f22c72af04db8516e7609c3c0"

    const val TOKENS_BYTES = 2_006L
    const val TOKENS_SHA256 = "f8eb9b115e2748db9c40a5897cae11dd0678cc0b40fd7e25f8c43b3bf28715e4"

    const val VAD_BYTES = 643_854L

    // Сколько ждём подъёма модели (задание: не уложились — «не загрузилась»).
    const val LOAD_TIMEOUT_MS = 90_000L

    data class FileSpec(val name: String, val url: String, val bytes: Long, val sha256: String)

    val FILES: List<FileSpec> = listOf(
        FileSpec(ONNX, ONNX_URL, ONNX_BYTES, ONNX_SHA256),
        FileSpec(TOKENS, TOKENS_URL, TOKENS_BYTES, TOKENS_SHA256),
        FileSpec(VAD, VAD_URL, VAD_BYTES, "")
    )

    // Модель готова: главный файл нужного размера и tokens на месте.
    fun isReady(dir: File, expectedBytes: Long = ONNX_BYTES): Boolean =
        File(dir, ONNX).let { it.isFile && it.length() == expectedBytes } &&
            File(dir, TOKENS).isFile

    fun hasAny(dir: File): Boolean =
        File(dir, ONNX).isFile || File(dir, TOKENS).isFile || File(dir, VAD).isFile

    // Статус для настроек. Отдельно ловим «старый сырой файл с HF»: он на месте,
    // но sherpa его не примет — человек должен увидеть причину, а не вылет.
    fun status(dir: File): String {

        val onnx = File(dir, ONNX)

        return when {
            isReady(dir) -> "GigaAM-v3 скачана"
            onnx.isFile && onnx.length() == 319_869_121L -> "Скачана старая версия файла — нажми «Скачать» ещё раз"
            hasAny(dir) -> "Скачана не полностью — нажми «Скачать» ещё раз"
            else -> "GigaAM-v3 не скачана"
        }
    }

    fun onnxPath(dir: File): String = File(dir, ONNX).absolutePath

    fun tokensPath(dir: File): String = File(dir, TOKENS).absolutePath

    fun vadPath(dir: File): String = File(dir, VAD).absolutePath

    fun logLine(dir: File): String =
        "stt: model_type=nemo → ветка=nemo, hotwords выключены; модель=" + onnxPath(dir)

    fun progressText(percent: Int): String =
        if (percent >= 0) "Скачиваю $percent%" else "Скачиваю ${-percent} МБ"
}