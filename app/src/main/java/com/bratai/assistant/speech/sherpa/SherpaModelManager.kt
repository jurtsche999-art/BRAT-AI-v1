package com.bratai.assistant.speech.sherpa

import android.content.Context
import android.net.Uri
import com.bratai.assistant.JsonCodec
import java.io.File
import java.io.FileFilter
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// Загрузка STT-модели Sherpa-ONNX (zipformer-small-ru, 5 файлов, ~95 МБ).
// Скачивание с прогрессом, проверка размера и SHA-256, импорт из папки (SAF).
class SherpaModelManager(private val context: Context) {

    data class ModelFile(
        val name: String,
        val url: String,
        val sizeBytes: Long,
        val sha256: String
    )

    companion object {

        const val DIR_NAME = "zipformer-ru"
        const val ASSET_URLS = "model_urls.json"
        const val HASH_MARKER = "sha256.txt"

        // Разбор assets/model_urls.json → список файлов STT.
        fun parseModelFiles(json: String): List<ModelFile> {

            val root = JsonCodec.parseObject(json)
            val stt = root["stt"] as? Map<*, *> ?: return emptyList()
            val files = stt["files"] as? List<*> ?: return emptyList()

            return files.mapNotNull { item ->

                val map = item as? Map<*, *> ?: return@mapNotNull null
                val url = (map["url"] as? String)?.trim().orEmpty()
                if (url.isEmpty()) return@mapNotNull null

                val size = when (val value = map["sizeBytes"]) {
                    is Long -> value
                    is Double -> value.toLong()
                    else -> 0L
                }

                ModelFile(
                    name = url.substringAfterLast('/'),
                    url = url,
                    sizeBytes = size,
                    sha256 = (map["sha256"] as? String)?.trim().orEmpty()
                )
            }
        }

        fun sha256Hex(file: File): String {

            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val buffer = ByteArray(64 * 1024)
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

        // Файл годен, если размер совпал (если задан) и хэш совпал (если задан).
        fun verifyFile(file: File, expectedSize: Long, expectedSha256: String): Boolean {

            if (!file.isFile || file.length() == 0L) return false
            if (expectedSize > 0L && file.length() != expectedSize) return false
            if (expectedSha256.isNotEmpty() && sha256Hex(file) != expectedSha256) return false
            return true
        }
    }

    fun modelDir(): File = File(File(context.filesDir, "models"), DIR_NAME)

    fun files(): List<ModelFile> {

        val json = try {
            context.assets.open(ASSET_URLS).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "model_urls.json: ${e.message ?: e.javaClass.simpleName}")
            return emptyList()
        }

        return parseModelFiles(json)
    }

    fun isModelReady(): Boolean {

        val expected = files()
        if (expected.isEmpty()) return false

        val dir = modelDir()
        val missing = expected.filter { !verifyFile(File(dir, it.name), it.sizeBytes, "") }

        return missing.isEmpty()
    }

    fun sizeText(): String {

        // Только файлы модели: недокачанный .part в размер не считаем.
        val total = modelDir().listFiles(FileFilter { file -> !file.name.endsWith(".part") })
            ?.sumOf { it.length() } ?: 0L
        return (total / 1024 / 1024).toString() + " МБ"
    }

    fun deleteModel() {

        modelDir().deleteRecursively()
    }

    // Скачивание всех файлов. onProgress — проценты 0..100 (или -1 при неизвестном размере).
    fun download(onProgress: (Int) -> Unit, onDone: (Boolean, String) -> Unit) {

        val expected = files()

        if (expected.isEmpty()) {
            onDone(false, "Не нашёл список файлов модели")
            return
        }

        val dir = modelDir()
        if (!dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку модели")
            return
        }

        // Хвосты прошлых неудачных загрузок (процесс убили посреди записи):
        // до 90 МБ на диске, в готовность модели не входят, но место занимают.
        dir.listFiles(FileFilter { file -> file.name.endsWith(".part") })?.forEach { it.delete() }

        val totalBytes = expected.sumOf { it.sizeBytes }
        var doneBytes = 0L
        val hashes = LinkedHashMap<String, String>()

        for (file in expected) {

            val target = File(dir, file.name)

            if (verifyFile(target, file.sizeBytes, "")) {
                doneBytes += target.length()
                onProgress(if (totalBytes > 0) ((doneBytes * 100) / totalBytes).toInt() else -1)
                continue
            }

            val temp = File(dir, file.name + ".part")

            try {
                val connection = (URL(file.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                }

                connection.connect()

                if (connection.responseCode !in 200..299) {
                    connection.disconnect()
                    onDone(false, "Сервер ответил ${connection.responseCode} на ${file.name}")
                    return
                }

                connection.inputStream.use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var written = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            if (totalBytes > 0) {
                                onProgress(((doneBytes + written) * 100 / totalBytes).toInt())
                            } else {
                                onProgress(-(written / 1024 / 1024).toInt())
                            }
                        }
                    }
                }

                connection.disconnect()

            } catch (e: Exception) {
                android.util.Log.w("BRAT", "скачивание ${file.name}: ${e.message ?: e.javaClass.simpleName}")
                temp.delete()
                onDone(false, "Не скачалось: ${file.name} (${e.message ?: e.javaClass.simpleName})")
                return
            }

            if (!temp.renameTo(target)) {
                temp.delete()
                onDone(false, "Не смог сохранить ${file.name}")
                return
            }

            if (!verifyFile(target, file.sizeBytes, file.sha256)) {
                target.delete()
                onDone(false, "Файл ${file.name} не прошёл проверку — скачался битым")
                return
            }

            hashes[file.name] = sha256Hex(target)
            doneBytes += target.length()
        }

        saveHashes(hashes)
        onDone(true, "Модель готова: " + sizeText())
    }

    // Импорт из папки, выбранной через SAF: ищем те же 5 файлов по именам.
    fun importFromTree(treeUri: Uri, onDone: (Boolean, String) -> Unit) {

        val expected = files()
        if (expected.isEmpty()) {
            onDone(false, "Не нашёл список файлов модели")
            return
        }

        val dir = modelDir()
        if (!dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку модели")
            return
        }

        val documentId = android.provider.DocumentsContract.getTreeDocumentId(treeUri)
        val hashes = LinkedHashMap<String, String>()

        for (file in expected) {

            val childUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                documentId + "/" + file.name
            )

            val target = File(dir, file.name)
            // Пишем во временный и переименовываем: недочитанный файл не остаётся
            // под именем модели (иначе «модель есть, но не запускается»).
            val temp = File(dir, file.name + ".part")

            try {
                context.contentResolver.openInputStream(childUri)?.use { input ->
                    FileOutputStream(temp).use { output -> input.copyTo(output) }
                } ?: run {
                    onDone(false, "В папке нет файла ${file.name}")
                    return
                }
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "импорт ${file.name}: ${e.message ?: e.javaClass.simpleName}")
                temp.delete()
                onDone(false, "Не смог прочитать ${file.name}")
                return
            }

            if (!temp.renameTo(target)) {
                temp.delete()
                onDone(false, "Не смог сохранить ${file.name}")
                return
            }

            if (!verifyFile(target, file.sizeBytes, file.sha256)) {
                target.delete()
                onDone(false, "Файл ${file.name} не подошёл по размеру")
                return
            }

            hashes[file.name] = sha256Hex(target)
        }

        saveHashes(hashes)
        onDone(true, "Модель установлена из файлов: " + sizeText())
    }

    private fun saveHashes(hashes: Map<String, String>) {

        try {
            val marker = File(modelDir(), HASH_MARKER)
            marker.writeText(hashes.entries.joinToString("\n") { "${it.key} ${it.value}" } + "\n")
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "не записал sha256: ${e.message ?: e.javaClass.simpleName}")
        }
    }
}