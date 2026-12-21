package com.bratai.assistant.llm

import android.content.Context
import com.bratai.assistant.JsonCodec
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// Модель «мозга» (Qwen2.5-1.5B, Q2_K, ~752 МБ): в APK не лежит, качается по кнопке.
// Файл — в filesDir/models/, SHA-256 проверяется после загрузки.
class LlmModelManager(private val context: Context) {

    companion object {

        const val ASSET_URLS = "model_urls.json"
        const val FILE_NAME = "qwen2.5-1.5b-instruct-q2_k.gguf"
        const val KEY_ENABLED = "llm_enabled"

        data class ModelInfo(val url: String, val sizeBytes: Long, val sha256: String)

        // Разбор раздела llm из assets/model_urls.json — чистая часть.
        fun parseModelInfo(json: String): ModelInfo? {

            val root = JsonCodec.parseObject(json)
            val llm = root["llm"] as? Map<*, *> ?: return null

            val url = (llm["url"] as? String)?.trim().orEmpty()
            if (url.isEmpty()) return null

            val size = when (val value = llm["sizeBytes"]) {
                is Long -> value
                is Double -> value.toLong()
                else -> 0L
            }

            return ModelInfo(url, size, (llm["sha256"] as? String)?.trim().orEmpty())
        }

        fun sha256Hex(file: File): String {

            val digest = MessageDigest.getInstance("SHA-256")

            file.inputStream().use { stream ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }

            return digest.digest().joinToString("") { byte ->
                (byte.toInt() and 0xFF).toString(16).padStart(2, '0')
            }
        }
    }

    fun modelFile(): File = File(File(context.filesDir, "models"), FILE_NAME)

    fun info(): ModelInfo? {

        val json = try {
            context.assets.open(ASSET_URLS).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "model_urls.json: ${e.message ?: e.javaClass.simpleName}")
            return null
        }

        return parseModelInfo(json)
    }

    fun isReady(): Boolean {

        val file = modelFile()
        val expected = info()

        if (!file.isFile || file.length() == 0L) return false
        if (expected != null && expected.sizeBytes > 0 && file.length() != expected.sizeBytes) return false

        return true
    }

    fun sizeText(): String = (modelFile().length() / 1024 / 1024).toString() + " МБ"

    fun delete() {
        modelFile().delete()
    }

    // Профиль: Lite (без LLM, по умолчанию) или Full (с LLM).
    fun isEnabled(): Boolean =
        context.getSharedPreferences("brat_settings", Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun setEnabled(value: Boolean) {
        context.getSharedPreferences("brat_settings", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, value)
            .apply()
    }

    fun download(onProgress: (Int) -> Unit, onDone: (Boolean, String) -> Unit) {

        val expected = info()

        if (expected == null) {
            onDone(false, "Не нашёл адрес модели")
            return
        }

        val target = modelFile()
        val dir = target.parentFile

        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку модели")
            return
        }

        val temp = File(target.absolutePath + ".part")

        try {

            val connection = (URL(expected.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = true
            }

            connection.connect()

            if (connection.responseCode !in 200..299) {
                val code = connection.responseCode
                connection.disconnect()
                onDone(false, "Сервер ответил $code")
                return
            }

            val total = if (expected.sizeBytes > 0) expected.sizeBytes else connection.contentLengthLong

            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var written = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            onProgress(((written * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }

            connection.disconnect()

        } catch (e: Exception) {
            android.util.Log.w("BRAT", "скачивание модели: ${e.message ?: e.javaClass.simpleName}")
            temp.delete()
            onDone(false, "Не скачалось: ${e.message ?: e.javaClass.simpleName}")
            return
        }

        if (expected.sizeBytes > 0 && temp.length() != expected.sizeBytes) {
            val actual = temp.length()
            temp.delete()
            onDone(false, "Файл неполный: $actual из ${expected.sizeBytes} байт")
            return
        }

        if (expected.sha256.isNotEmpty() && sha256Hex(temp) != expected.sha256) {
            temp.delete()
            onDone(false, "SHA-256 не совпал — файл битый")
            return
        }

        if (!temp.renameTo(target)) {
            temp.delete()
            onDone(false, "Не смог сохранить модель")
            return
        }

        onDone(true, "Мозг готов: " + sizeText())
    }
}