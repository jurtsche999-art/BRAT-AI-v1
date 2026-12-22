package com.bratai.assistant.llm

import com.bratai.assistant.JsonCodec
import java.io.File

// Адрес модели по умолчанию и имя её файла — чистая логика (тестируется на JVM).
// Отдельно от LlmModelManager: тот завязан на Context и файловую систему Android.
object LlmLocator {

    data class Locator(val url: String, val sizeBytes: Long, val sha256: String) {

        val defaultFile: File get() = File(url.substringAfterLast('/'))
    }

    fun parse(json: String): Locator? {

        val root = JsonCodec.parseObject(json)
        val llm = root["llm"] as? Map<*, *> ?: return null

        val url = (llm["url"] as? String)?.trim().orEmpty()
        if (url.isEmpty()) return null

        val size = when (val value = llm["sizeBytes"]) {
            is Long -> value
            is Double -> value.toLong()
            is Int -> value.toLong()
            else -> 0L
        }

        val name = url.substringAfterLast('/')

        // Файл модели обязан быть .gguf — иначе кнопка «Скачать» тянула бы что попало.
        if (!name.endsWith(".gguf", ignoreCase = true)) return null

        return Locator(url, size, (llm["sha256"] as? String)?.trim().orEmpty())
    }
}