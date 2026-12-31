package com.bratai.assistant.speech.sherpa

import com.bratai.assistant.JsonCodec

// Альтернативные модели распознавания (t-one, gigaam) — для сравнения с zipformer.
//
// Зачем: сравнение требует держать несколько моделей одновременно и переключаться
// одной кнопкой. Список лежит в assets/models_extra.json с SHA-256: модель
// скачивается в files/models/<dir>/, активная выбирается в настройках,
// откат на zipformer — тот же выбор в списке.
//
// Чистая логика разбора JSON — проверяется тестами на JVM.
object ExtraModels {

    const val ASSET = "models_extra.json"

    data class Entry(
        val key: String,
        val name: String,
        val dir: String,
        val files: List<SherpaModelManager.ModelFile>
    )

    // Подпись для списка: «t-one (144 МБ, streaming)».
    fun title(entry: Entry): String {

        val mb = entry.files.sumOf { it.sizeBytes } / 1024 / 1024
        val kind = when (entry.key) {
            "tone" -> "streaming"
            "gigaam" -> "offline"
            else -> "своя"
        }
        return "${entry.key} ($mb МБ, $kind)"
    }

    fun parse(json: String): List<Entry> {

        val root = JsonCodec.parseObject(json)
        val result = ArrayList<Entry>()

        for ((key, raw) in root) {

            val map = raw as? Map<*, *> ?: continue
            val name = (map["name"] as? String)?.trim().orEmpty()
            val dir = (map["dir"] as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: key

            val files = (map["files"] as? List<*>)?.mapNotNull { item ->

                val file = item as? Map<*, *> ?: return@mapNotNull null
                val url = (file["url"] as? String)?.trim().orEmpty()
                if (url.isEmpty()) return@mapNotNull null

                val size = when (val value = file["sizeBytes"]) {
                    is Long -> value
                    is Double -> value.toLong()
                    else -> 0L
                }

                SherpaModelManager.ModelFile(
                    name = url.substringAfterLast('/'),
                    url = url,
                    sizeBytes = size,
                    sha256 = (file["sha256"] as? String)?.trim().orEmpty()
                )
            } ?: emptyList()

            if (files.isNotEmpty()) result.add(Entry(key, name, dir, files))
        }

        return result
    }
}