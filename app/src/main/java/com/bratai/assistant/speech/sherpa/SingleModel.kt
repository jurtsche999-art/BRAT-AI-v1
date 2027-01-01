package com.bratai.assistant.speech.sherpa

import java.io.File

// Выбор распознавателя под одиночный ONNX (t-one / GigaAM / сторонние).
//
// Проверено на настоящих моделях и исходниках sherpa-onnx (31.12.26):
//
//   t-one (sherpa-onnx-streaming-t-one-russian): metadata model_type=t-one,
//     sample_rate=8000, frame_length_ms=300, state_dim=219729, opset ai.onnx 17.
//     Это ONLINE-модель: online-t-one-ctc-model.cc читает эти три ключа и держит
//     fp16-состояние [1, state_dim]. Через offline nemo_ctc она НЕ грузится:
//     offline-nemo-enc-dec-ctc-model.cc:Init требует vocab_size и
//     subsampling_factor → SHERPA_ONNX_EXIT(-1).
//
//   GigaAM (sherpa-onnx-nemo-ctc-giga-am-v2): metadata vocab_size,
//     subsampling_factor, normalize_type=per_feature, is_giga_am=1 → OFFLINE
//     nemo_ctc, всё нужное у sherpa есть.
//
//   Сторонняя конвертация t-one из PyTorch: metadata есть, но opset импортов
//     ai.onnx.ml = 5 → onnxruntime sherpa убивает процесс прямо в нативном коде
//     (никакой catch не поможет). Такая модель отбраковывается ДО вызова sherpa.
//
// Порядок проверок — в decide(): opset, затем метаданные.
// Логика без Android — проверяется тестами на JVM.
object SingleModel {

    enum class Kind { TONE_ONLINE, NEMO_OFFLINE, UNSUPPORTED }

    // Ветка по одному model_type из метаданных (задание 01.01.27): human читаемый лог.
    enum class Branch(val log: String) { ZIPFORMER("zipformer"), TONE("tone"), NEMO("nemo"), REFUSED("отказ") }

    fun branchOf(kind: Kind): Branch = when (kind) {
        Kind.TONE_ONLINE -> Branch.TONE
        Kind.NEMO_OFFLINE -> Branch.NEMO
        Kind.UNSUPPORTED -> Branch.REFUSED
    }

    // Строка для журнала: «stt: model_type=<значение> → ветка=<...>».
    fun branchLine(modelType: String, kind: Kind): String {
        val shown = modelType.ifBlank { "нет" }
        return "stt: model_type=$shown → ветка=" + branchOf(kind).log +
            when (kind) {
                Kind.TONE_ONLINE, Kind.NEMO_OFFLINE -> ", hotwords выключены"
                Kind.UNSUPPORTED -> ", sherpa не вызываем"
            }
    }

    data class Decision(
        val kind: Kind,
        val reason: String = ""
    ) {
        val supported: Boolean get() = kind != Kind.UNSUPPORTED
    }

    const val TONE_LEFT_PADDING_MS = 300
    const val TONE_RIGHT_PADDING_MS = 600

    // Одиночный .onnx в папке (не zipformer).
    fun singleOnnx(dir: File): File? = ModelZip.singleOnnx(dir)

    // Решение по ключам метаданных (без файла: для тестов).
    fun decide(keys: Set<String>): Decision = when {
        ModelOnnx.canOnlineToneCtc(keys) -> Decision(Kind.TONE_ONLINE)
        ModelOnnx.canOfflineNemoCtc(keys) -> Decision(Kind.NEMO_OFFLINE)
        else -> Decision(Kind.UNSUPPORTED, whyUnsupported(keys))
    }

    // Решение по самому файлу: сначала opset (иначе нативная смерть).
    fun decide(model: File): Decision {

        val opsetError = ModelOnnx.badOpsetReason(ModelOnnx.opsets(model))
        if (opsetError.isNotEmpty()) return Decision(Kind.UNSUPPORTED, opsetError)

        return decide(ModelOnnx.keys(model))
    }

    // tokens*.txt рядом с моделью (t-one_tokens.txt, gigaam_*_tokens.txt).
    fun tokensFile(dir: File): File? =
        dir.listFiles { f ->
            f.isFile && f.name.lowercase().contains("tokens") &&
                f.name.lowercase().endsWith(".txt")
        }?.sortedBy { it.name.length }?.firstOrNull()

    // Почему модель не подошла — текст для лога и экрана.
    fun whyUnsupported(keys: Set<String>): String {

        if (keys.isEmpty()) {
            return "нет метаданных: ни t-one (frame_length_ms/state_dim/sample_rate), " +
                "ни gigaam (vocab_size/subsampling_factor) — sherpa убьёт процесс"
        }

        val missing = ArrayList<String>()
        if (!keys.contains(ModelOnnx.KEY_FRAME_LENGTH_MS)) missing.add(ModelOnnx.KEY_FRAME_LENGTH_MS)
        if (!keys.contains(ModelOnnx.KEY_VOCAB_SIZE)) missing.add(ModelOnnx.KEY_VOCAB_SIZE)

        return "нет ключей: " + missing.joinToString(", ") +
            " (в модели есть: " + keys.sorted().joinToString(", ") + ")"
    }

    // Подкачка для t-one: кадр 300 мс, слева 300 мс нулей, справа 600 мс
    // (пример sherpa: StreamingDecodeFileToneCtc.java).
    fun toneRightPadding(sampleRate: Int): FloatArray =
        FloatArray(sampleRate * TONE_RIGHT_PADDING_MS / 1000)

    fun toneLeftPadding(sampleRate: Int): FloatArray =
        FloatArray(sampleRate * TONE_LEFT_PADDING_MS / 1000)
}