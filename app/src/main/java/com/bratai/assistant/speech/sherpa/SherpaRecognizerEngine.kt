package com.bratai.assistant.speech.sherpa

import android.content.Context

// Заготовка движка распознавания на Sherpa-ONNX (PROMPT_V1_02).
// Логики нет: kontrakt совпадает со speech/SpeechEngine, реализация — в 02.
class SherpaRecognizerEngine(context: Context) : com.bratai.assistant.speech.SpeechEngine {

    // TODO(PROMPT_V1_02): OnlineRecognizer + OnlineModelConfig(transducer = zipformer-small-ru)
    // TODO(PROMPT_V1_02): потоковое чтение AudioRecord 16 кГц, endpoint detection
    // TODO(PROMPT_V1_02): hotwords из HotwordsProvider

    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        TODO("PROMPT_V1_02")
    }

    override fun stop() {
        TODO("PROMPT_V1_02")
    }

    override fun isAvailable(): Boolean {
        TODO("PROMPT_V1_02")
    }
}