package com.bratai.assistant.speech.sherpa

import android.content.Context

// Заготовка репозитория голосов: список, выбранный, докачка (PROMPT_V1_03).
// dmitri лежит в APK, остальные — выбор и докачка.
class VoiceRepository(context: Context) {

    // TODO(PROMPT_V1_03): список голосов (dmitri / irina / natasha / ruslan / denis)
    // TODO(PROMPT_V1_03): выбор и докачка выбранного голоса с проверкой SHA-256

    fun available(): List<String> {
        TODO("PROMPT_V1_03")
    }
}