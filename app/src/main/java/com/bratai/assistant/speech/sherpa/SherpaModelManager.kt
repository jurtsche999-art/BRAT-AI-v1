package com.bratai.assistant.speech.sherpa

import android.content.Context

// Заготовка менеджера STT-модели: 5 файлов, SHA-256, прогресс, SAF-импорт (PROMPT_V1_02).
// Ссылки и размеры — assets/model_urls.json.
class SherpaModelManager(context: Context) {

    // TODO(PROMPT_V1_02): скачивание encoder/decoder/joiner/tokens/bpe с проверкой SHA-256
    // TODO(PROMPT_V1_02): прогресс и докачка, отказ при несовпадении хэша

    fun isModelReady(): Boolean {
        TODO("PROMPT_V1_02")
    }
}