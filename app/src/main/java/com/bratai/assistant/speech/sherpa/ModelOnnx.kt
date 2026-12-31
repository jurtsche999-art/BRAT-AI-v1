package com.bratai.assistant.speech.sherpa

import java.io.File

// Проверка метаданных ONNX до загрузки в sherpa.
//
// Зачем: sherpa на неподходящей модели делает exit(255) — процесс умирает
// молча (GigaAM без vocab_size через nemo_ctc). Один такой случай уже был,
// поэтому метаданные читаем сами и отказываемся мягко.
object ModelOnnx {

    // Есть ли ключ в metadata_props ONNX. Читаем начало файла: строковое поле
    // «vocab_size» встречается в метаданных protobuf.
    fun metadataHas(file: File, key: String): Boolean {

        return try {
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                val read = input.read(buffer)
                if (read <= 0) return false

                val text = String(buffer, 0, read, Charsets.ISO_8859_1)
                text.contains(key)
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "onnx metadata: ${e.message}")
            false
        }
    }
}
