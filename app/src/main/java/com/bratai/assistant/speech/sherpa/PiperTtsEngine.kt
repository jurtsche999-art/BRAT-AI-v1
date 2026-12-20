package com.bratai.assistant.speech.sherpa

import android.content.Context

// Заготовка голоса Piper через Sherpa-ONNX OfflineTts (PROMPT_V1_03).
// Логики нет: контракт совпадает со speech/TtsEngine, реализация — в 03.
class PiperTtsEngine(context: Context) : com.bratai.assistant.speech.TtsEngine {

    // TODO(PROMPT_V1_03): OfflineTts + VitsModelConfig(ru_RU-dmitri-medium.onnx, dataDir = espeak-ng-data)
    // TODO(PROMPT_V1_03): очередь реплик и stop() с обрывом текущей генерации

    override fun speak(text: String, queueAdd: Boolean) {
        TODO("PROMPT_V1_03")
    }

    override fun stop() {
        TODO("PROMPT_V1_03")
    }

    override fun isReady(): Boolean {
        TODO("PROMPT_V1_03")
    }
}