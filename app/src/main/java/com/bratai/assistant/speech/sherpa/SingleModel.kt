package com.bratai.assistant.speech.sherpa

import java.io.File

// Выбор распознавателя под одиночный ONNX (t-one / GigaAM / сторонние).
//
// Проверено по исходникам sherpa-onnx 1.13.8 и на настоящих моделях (31.12.26):
//
//   t-one (sherpa-onnx-streaming-t-one-russian) — metadata: model_type=t-one,
//     sample_rate, frame_length_ms, state_dim. Это ONLINE-модель:
//     online-t-one-ctc-model.cc требует frame_length_ms/state_dim/sample_rate и
//     fp16-состояние [1, state_dim]. Через offline nemo_ctc она НЕ грузится:
//     offline-nemo-enc-dec-ctc-model.cc:Init требует vocab_size и
//     subsampling_factor → SHERPA_ONNX_EXIT(-1), в логах это «exited cleanly (255)».
//
//   GigaAM (sherpa-onnx-nemo-ctc-giga-am-v2 / 2024) — metadata: vocab_size,
//     subsampling_factor, normalize_type=per_feature, is_giga_am=1 → OFFLINE
//     nemo_ctc, всё нужное у sherpa есть. При is_giga_am=1 sherpa сама меняет
//     параметры фичей (low_freq 0, high_freq 8000, hann, без DC offset).
//
// Поэтому тип выбирается по ключам метаданных, а не по имени файла:
//   есть frame_length_ms + state_dim + sample_rate → T-one (online)
//   есть vocab_size + subsampling_factor          → nemo_ctc (offline)
//   ничего нет                                    → отказ без вызова sherpa
//
// Логика без Android — проверяется тестами на JVM.
object SingleModel {

    enum class Kind { TONE_ONLINE, NEMO_OFFLINE, UNSUPPORTED }

    data class Decision(
        val kind: Kind,
        val reason: String = ""
    ) {
        val supported: Boolean get() = kind != Kind.UNSUPPORTED
    }

    // Одиночный .onnx в папке (не zipformer).
    fun singleOnnx(dir: File): File? = ModelZip.singleOnnx(dir)

    // Решение по ключам метаданных.
    fun decide(keys: Set<String>): Decision = when {
        ModelOnnx.canOnlineToneCtc(keys) -> Decision(Kind.TONE_ONLINE)
        ModelOnnx.canOfflineNemoCtc(keys) -> Decision(Kind.NEMO_OFFLINE)
        else -> Decision(Kind.UNSUPPORTED, ModelOnnx.rejectReason(keys))
    }

    fun decide(dir: File, model: File): Decision = decide(ModelOnnx.keys(model))

    // tokens*.txt рядом с моделью (владелец кладёт t-one_tokens.txt, gigaam_*_tokens.txt).
    fun tokensFile(dir: File): File? =
        dir.listFiles { f -> f.isFile && f.name.lowercase().contains("tokens") && f.name.endsWith(".txt") }
            ?.sortedBy { it.name.length }
            ?.firstOrNull()

    // Подкачка для t-one: sherpa ждёт кадр 300 мс, слева 300 мс нулей,
    // справа 600 мс (пример sherpa: StreamingDecodeFileToneCtc.java).
    const val TONE_LEFT_PADDING_MS = 300
    const val TONE_RIGHT_PADDING_MS = 600

    // Сколько семплов долить при закрытии фразы для t-one.
    fun toneRightPadding(sampleRate: Int): FloatArray =
        FloatArray(sampleRate * TONE_RIGHT_PADDING_MS / 1000)

    fun toneLeftPadding(sampleRate: Int): FloatArray =
        FloatArray(sampleRate * TONE_LEFT_PADDING_MS / 1000)
}