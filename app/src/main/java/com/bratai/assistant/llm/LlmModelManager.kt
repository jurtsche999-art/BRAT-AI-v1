package com.bratai.assistant.llm

import android.content.Context
import android.net.Uri
import com.bratai.assistant.JsonCodec
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// Модель «мозга»: в APK не лежит, качается по кнопке или ставится своей GGUF.
// Файлы — в filesDir/models/, выбранная модель запоминается по имени файла.
class LlmModelManager(private val context: Context) {

    companion object {

        const val ASSET_URLS = "model_urls.json"
        const val DEFAULT_FILE_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"

        // Ниже этого размера GGUF не считается моделью (50 МБ).
        const val MIN_READY_BYTES = 50L * 1024 * 1024

        // Выше — на телефоне модель не поднимется: llama.cpp падает по памяти.
        // 2500 МБ пускает Qwen3-4B Q4 (2381 МБ) при 5 ГБ свободных, t-lite 7B Q3
        // (3494 МБ) остаётся за лимитом — она всё равно отвечает дольше таймаута.
        const val MAX_LOAD_BYTES = 2500L * 1024 * 1024
        const val KEY_ENABLED = "llm_enabled"
        const val KEY_MODEL_FILE = "llm_model_file"

        data class ModelInfo(val url: String, val sizeBytes: Long, val sha256: String)

        // Разбор раздела llm из assets/model_urls.json — чистая часть.
        fun parseModelInfo(json: String): ModelInfo? {

            val locator = LlmLocator.parse(json) ?: return null

            return ModelInfo(locator.url, locator.sizeBytes, locator.sha256)
        }

        // Имя файла по умолчанию берём из адреса модели (URL → .../имя.gguf).
        fun defaultFileName(json: String): String =
            LlmLocator.parse(json)?.defaultFile?.name ?: DEFAULT_FILE_NAME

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

    private val settings get() = context.getSharedPreferences("brat_settings", Context.MODE_PRIVATE)

    fun modelsDir(): File = File(context.filesDir, "models")

    // Все .gguf в папке модели — чтобы можно было переключаться без скачивания.
    fun installedFiles(): List<File> =
        modelsDir().listFiles { file -> file.isFile && file.name.endsWith(".gguf", ignoreCase = true) }
            ?.sortedBy { it.name } ?: emptyList()

    // Выбранная модель (по умолчанию — та, которую предлагает приложение).
    fun modelFile(): File {

        val dir = modelsDir()
        val saved = settings.getString(KEY_MODEL_FILE, null)?.takeIf { it.isNotBlank() }

        if (saved != null) {
            val file = File(dir, saved)
            if (file.isFile) return file
        }

        return File(dir, defaultName())
    }

    fun defaultName(): String = try {
        defaultFileName(context.assets.open(ASSET_URLS).bufferedReader().use { it.readText() })
    } catch (e: Exception) {
        DEFAULT_FILE_NAME
    }

    fun select(file: File) {
        settings.edit().putString(KEY_MODEL_FILE, file.name).apply()
    }

    fun info(): ModelInfo? {

        val json = try {
            context.assets.open(ASSET_URLS).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "model_urls.json: ${e.message ?: e.javaClass.simpleName}")
            return null
        }

        return parseModelInfo(json)
    }

    // Файл меньше MIN_READY_BYTES — недокачанная копия или мусор: модель
    // «включена», но llama падает на каждом вопросе (тихая поломка).
    fun isReady(): Boolean {

        val file = modelFile()

        val ready = file.isFile && file.length() >= MIN_READY_BYTES

        if (file.isFile && !ready) {
            android.util.Log.w(
                "BRAT",
                "модель не готова: ${file.absolutePath} (${file.length() / 1024 / 1024} МБ)"
            )
        }

        return ready
    }

    fun sizeText(): String = (modelFile().length() / 1024 / 1024).toString() + " МБ"

    fun delete() {
        modelFile().delete()
    }

    // Профиль: Lite (без LLM, по умолчанию) или Full (с LLM).
    fun isEnabled(): Boolean = settings.getBoolean(KEY_ENABLED, false)

    fun setEnabled(value: Boolean) {
        settings.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    // Скачивание модели по умолчанию (Q4_K_M). Своя модель ставится из файла.
    fun download(onProgress: (Int) -> Unit, onDone: (Boolean, String) -> Unit) {

        val expected = info()

        if (expected == null) {
            onDone(false, "Не нашёл адрес модели")
            return
        }

        val target = File(modelsDir(), defaultName())
        val dir = target.parentFile

        if (dir != null && !dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку модели")
            return
        }

        val temp = File(target.absolutePath + ".part")

        try {

            val connection = (URL(expected.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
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

        select(target)
        onDone(true, "Мозг готов: " + sizeText())
    }

    // Своя GGUF через системный выбор файла: копируем в папку модели и выбираем.
    // onProgress — проценты от размера источника (копирование гигабайта идёт минутами,
    // без процентов экран выглядит как «зависло»).
    fun importFromUri(
        uri: Uri,
        onProgress: (Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {

        val dir = modelsDir()
        if (!dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку модели")
            return
        }

        // Имя файла из URI (DocumentsContract кладёт его последним сегментом).
        val name = (uri.lastPathSegment ?: "model.gguf").substringAfterLast('/').ifBlank { "model.gguf" }
        val safeName = if (name.endsWith(".gguf", ignoreCase = true)) name else "$name.gguf"

        val target = File(dir, safeName)
        val temp = File(dir, safeName + ".part")

        // Размер источника: DocumentsContract отдаёт через queryDocuments;
        // если не смог — прогресс по «вычитанным МБ».
        val total = querySize(uri)

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    var written = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            onProgress(((written * 100) / total).toInt().coerceIn(0, 100))
                        } else {
                            onProgress(((written / 1024 / 1024).toInt()))
                        }
                    }
                }
            } ?: run {
                onDone(false, "Не смог прочитать файл")
                return
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "импорт модели: ${e.message ?: e.javaClass.simpleName}")
            temp.delete()
            onDone(false, "Не смог прочитать файл: ${e.message ?: e.javaClass.simpleName}")
            return
        }

        if (temp.length() < 1024 * 1024) {
            temp.delete()
            onDone(false, "Файл слишком мал — это не GGUF-модель")
            return
        }

        if (!temp.renameTo(target)) {
            temp.delete()
            onDone(false, "Не смог сохранить модель")
            return
        }

        select(target)
        onDone(true, "Своя модель: " + target.name + " (" + sizeText() + ")")
    }

    // Размер документа из SAF: колонкаOpenableSize; 0 — не узнали.
    private fun querySize(uri: Uri): Long {

        return try {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.SIZE),
                null, null, null
            )?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                    cursor.getLong(index)
                } else {
                    0L
                }
            } ?: 0L
        } catch (e: Exception) {
            0L
        }
    }
}