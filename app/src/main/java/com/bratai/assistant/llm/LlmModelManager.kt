package com.bratai.assistant.llm

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// Модель «мозга»: в APK не лежит, качается по кнопке или ставится своей GGUF.
// Файлы — в filesDir/models/, выбранная модель запоминается по имени файла.
class LlmModelManager(private val context: Context) {

    companion object {

        // Адрес модели по умолчанию. Раньше жил в assets/model_urls.json, но тот файл
        // убран вместе с моделями распознавания (задание 01.01.27) — и кнопка
        // «Скачать мозг» перестала находить адрес («Не нашёл адрес модели»).
        const val DEFAULT_FILE_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"

        const val DEFAULT_URL =
            "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"

        // Ниже этого размера GGUF не считается моделью (50 МБ).
        const val MIN_READY_BYTES = 50L * 1024 * 1024

        // 3800 МБ: телефон 12 ГБ ОЗУ, свободно ~4,5 ГБ — Qwen2.5-7B Q3_K_M
        // (3631 МБ) должен влезть (задание 02.01.27). Перед загрузкой всё равно
        // проверяем свободную память: нужно размер модели + 700 МБ запаса.
        const val MAX_LOAD_BYTES = 3800L * 1024 * 1024

        // Запас памяти поверх размера модели: llama.cpp + контекст + KV-кэш.
        const val MEMORY_RESERVE_BYTES = 700L * 1024 * 1024
        const val KEY_ENABLED = "llm_enabled"
        const val KEY_MODEL_FILE = "llm_model_file"

        data class ModelInfo(val url: String, val sizeBytes: Long, val sha256: String)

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

    fun defaultName(): String = DEFAULT_FILE_NAME

    fun select(file: File) {
        settings.edit().putString(KEY_MODEL_FILE, file.name).apply()
    }

    fun info(): ModelInfo = ModelInfo(DEFAULT_URL, 0L, "")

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

    // Причина, по которой мозг сейчас нельзя спрашивать ("" — можно).
    // Задание 02.01.27: при отказе в ленту должно уходить объяснение, а не тишина.
    fun notReadyReason(): String {

        if (!isEnabled()) return "мозг выключен"

        val file = modelFile()

        if (!file.isFile) return "модель не выбрана"
        if (!isReady()) return "модель недокачана или битая"
        if (file.length() > MAX_LOAD_BYTES) {
            return "модель ${file.length() / 1024 / 1024} МБ больше лимита " +
                "${MAX_LOAD_BYTES / 1024 / 1024} МБ"
        }

        val free = freeMemoryBytes()

        if (free > 0 && file.length() + MEMORY_RESERVE_BYTES > free) {
            return "не хватает памяти: свободно ${free / 1024 / 1024} МБ, " +
                "нужно ${(file.length() + MEMORY_RESERVE_BYTES) / 1024 / 1024} МБ"
        }

        return ""
    }

    // Свободная память устройства (0 — не смог узнать, тогда не мешаем).
    fun freeMemoryBytes(): Long {

        return try {
            val info = android.app.ActivityManager.MemoryInfo()
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            manager.getMemoryInfo(info)
            info.availMem
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "память: ${e.message ?: e.javaClass.simpleName}")
            0L
        }
    }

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

        android.util.Log.w(
            "BRAT", "мозг скачан: ${temp.length()} байт (${temp.length() / 1024 / 1024} МБ), " +
                "минимум для готовности ${MIN_READY_BYTES / 1024 / 1024} МБ"
        )

        if (temp.length() < MIN_READY_BYTES) {
            temp.delete()
            onDone(false, "Файл слишком мал: ${temp.length()} байт")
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