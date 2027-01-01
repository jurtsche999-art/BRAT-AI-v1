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
        const val KEY_ACTIVE_DIR = "stt_active_dir"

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

    // Выбранная папка модели: своя из zip или стандартная zipformer-ru.
    private val settings get() = context.getSharedPreferences("brat_settings", Context.MODE_PRIVATE)



    fun baseDir(): File = File(context.filesDir, "models")

    fun activeDirName(): String = settings.getString(KEY_ACTIVE_DIR, null)?.takeIf { it.isNotBlank() } ?: DIR_NAME

    // Откат на стандартную модель: если своя не поднялась, приложение должно
    // продолжать работать, а не молчать.
    fun resetToBuiltIn() {
        settings.edit().remove(KEY_ACTIVE_DIR).apply()
    }

    fun modelDir(): File = File(baseDir(), activeDirName())

    // Переключение на другую установленную модель (папка внутри models/).
    fun selectDir(name: String) {
        settings.edit().putString(KEY_ACTIVE_DIR, name).apply()
    }

    // Все установленные папки с моделью — для списка «Переключиться».
    fun installedDirs(): List<String> =
        baseDir().listFiles { f -> f.isDirectory && isModelDir(f) }
            ?.map { it.name }?.sorted() ?: emptyList()

    // Совместима ли папка: zipformer (три onnx + tokens) или одиночный onnx + tokens.
    //
    // Одиночный onnx проверяем ещё и по метаданным/opset: папка с моделью, которую
    // sherpa не примет (например, ai.onnx.ml = 5 из конвертации PyTorch), раньше
    // проходила эту проверку и падала уже в НАТИВНОМ коде — процесс умирал молча.
    fun isModelDir(dir: File): Boolean {

        val files = dir.listFiles()?.filter { it.isFile } ?: return false
        val names = files.map { it.name }

        // Недокачанный файл — папка не готова.
        if (names.any { it.endsWith(".part") }) return false

        val tokens = names.any {
            it.lowercase().contains("tokens") && it.lowercase().endsWith(".txt")
        }
        if (!tokens) return false

        val onnx = files.filter { it.name.endsWith(".onnx", ignoreCase = true) }

        if (onnx.size == 1) {
            val decision = SingleModel.decide(onnx.first())
            if (!decision.supported) {
                android.util.Log.w("BRAT", "папка ${dir.name} не годится: ${decision.reason}")
                return false
            }
            return true
        }

        return names.any { it.equals("encoder.onnx", true) } &&
            names.any { it.equals("decoder.onnx", true) } &&
            names.any { it.equals("joiner.onnx", true) }
    }

    // Установка модели из одного .zip: формат определяется по содержимому.
    // onDone: true/false + текст для экрана.
    fun installFromZip(uri: Uri, onDone: (Boolean, String) -> Unit) {

        Thread({

            val temp = File(context.cacheDir, "stt_zip_tmp")

            val result = try {

                temp.deleteRecursively()
                temp.mkdirs()

                // 1. Список файлов внутри архива (без распаковки).
                val names = context.contentResolver.openInputStream(uri)?.use { input ->
                    listZipNames(java.util.zip.ZipInputStream(input))
                } ?: emptyList()

                android.util.Log.w("BRAT", "zip: файлов внутри ${names.size}: ${names.take(6)}")

                if (names.isEmpty()) {
                    onDone(false, "Архив повреждён")
                    return@Thread
                }

                val plan = ModelZip.plan(uri.lastPathSegment ?: "model", names)

                android.util.Log.w(
                    "BRAT", "zip: формат=${plan.format} папка=${plan.folderName} " +
                        "файлы=${plan.fileNames} ошибка=${plan.error}"
                )

                if (!plan.ok) {
                    onDone(false, plan.error ?: "Формат не понял")
                    return@Thread
                }

                // 2. Распаковка только нужных файлов.
                context.contentResolver.openInputStream(uri)?.use { input ->
                    ModelZip.extract(
                        java.util.zip.ZipInputStream(input), temp, plan.fileNames
                    )
                } ?: run {
                    onDone(false, "Не смог прочитать архив")
                    return@Thread
                }

                // 3. Проверка до переноса в постоянную папку.
                val missing = plan.fileNames.filter { name ->
                    !File(temp, name).isFile
                }

                if (missing.isNotEmpty()) {
                    onDone(false, "В архиве нет: " + missing.joinToString(", "))
                    return@Thread
                }

                // 4. Перенос в files/models/<имя>/
                val target = File(baseDir(), plan.folderName)
                target.deleteRecursively()
                target.mkdirs()

                temp.listFiles()?.forEach { file ->
                    file.copyTo(File(target, file.name), overwrite = true)
                }

                if (!isModelDir(target)) {
                    target.deleteRecursively()
                    onDone(false, "Модель не подошла: нет всех файлов модели")
                    return@Thread
                }

                selectDir(plan.folderName)

                android.util.Log.w(
                    "BRAT", "zip: установлено в ${target.absolutePath}, файлов ${target.listFiles()?.size}, " +
                        "isModelDir=${isModelDir(target)}"
                )

                val kindText = when (plan.format) {
                    ModelZip.Format.ZIPFORMER -> "zipformer"
                    ModelZip.Format.SINGLE_ONNX -> "t-one/gigaam"
                    else -> "модель"
                }

                onDone(true, "Модель $kindText установлена: ${plan.folderName}")

            } catch (e: IllegalStateException) {
                onDone(false, e.message ?: "Архив повреждён")
            } catch (e: Exception) {
                onDone(false, "Не смог установить: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                temp.deleteRecursively()
            }

        }, "brat-stt-zip").start()
    }

    // Имена файлов внутри zip, рекурсивно (папки не сохраняем — только базовые имена).
    private fun listZipNames(stream: java.util.zip.ZipInputStream): List<String> {

        val names = ArrayList<String>()

        try {
            while (true) {
                val entry = stream.nextEntry ?: break
                if (!entry.isDirectory) names.add(entry.name)
            }
        } catch (e: Exception) {
            // Битый архив: вернём то, что уже прочитали (оборвётся на проверке формата).
            return emptyList()
        }

        return names
    }

    fun files(): List<ModelFile> = files(DIR_NAME)

    // Файлы конкретной модели из assets/model_urls.json (zipformer по умолчанию).
    fun files(dirName: String): List<ModelFile> {

        val json = try {
            context.assets.open(ASSET_URLS).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "model_urls.json: ${e.message ?: e.javaClass.simpleName}")
            return emptyList()
        }

        return parseModelFiles(json)
    }

    // Альтернативные модели (t-one, gigaam) из assets/models_extra.json.
    fun extraModels(): List<ExtraModels.Entry> {

        val json = try {
            context.assets.open(ExtraModels.ASSET).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "models_extra.json: ${e.message ?: e.javaClass.simpleName}")
            return emptyList()
        }

        return ExtraModels.parse(json)
    }

    fun extraModel(key: String): ExtraModels.Entry? =
        extraModels().firstOrNull { it.key == key || it.dir == key }

    // Скачивание альтернативной модели по ключу из models_extra.json.
    fun downloadExtra(key: String, onProgress: (Int) -> Unit, onDone: (Boolean, String) -> Unit) {

        val entry = extraModel(key)

        if (entry == null) {
            onDone(false, "Нет такой модели в списке")
            return
        }

        downloadFiles(entry.dir, entry.files, onProgress, onDone)
    }

    // Готова ли альтернативная модель к работе (по списку файлов).
    fun isExtraReady(key: String): Boolean {

        val entry = extraModel(key) ?: return false
        val dir = File(baseDir(), entry.dir)

        return entry.files.all { verifyFile(File(dir, it.name), it.sizeBytes, it.sha256) }
    }

    // Сколько мегабайт уже лежит в папке модели (без .part).
    fun sizeOf(dirName: String): Long =
        File(baseDir(), dirName)
            .listFiles(FileFilter { file -> !file.name.endsWith(".part") })
            ?.sumOf { it.length() }?.div(1024 * 1024) ?: 0L

    // Есть ли встроенная zipformer (проверяем файлы по model_urls.json, независимо
    // от того, какая модель выбрана сейчас).
    fun isBuiltInReady(): Boolean {

        val dir = File(baseDir(), DIR_NAME)
        val expected = files(DIR_NAME)

        if (expected.isEmpty()) return false

        return expected.all { verifyFile(File(dir, it.name), it.sizeBytes, "") }
    }

    // Развёрнутая установка из zip: появляется папка, которой нет в списках.
    fun customDirs(): List<String> =
        baseDir().listFiles { f -> f.isDirectory && isModelDir(f) }
            ?.map { it.name }
            ?.filter { name -> name != DIR_NAME && extraModels().none { it.dir == name } }
            ?.sorted() ?: emptyList()

    fun isModelReady(): Boolean {

        // Своя модель (zip или скачанная альтернатива): файлы проверяем по её списку.
        val active = activeDirName()
        val dir = modelDir()

        if (active != DIR_NAME) {

            val extra = extraModels().firstOrNull { it.dir == active }
            if (extra != null) {
                return extra.files.all { verifyFile(File(dir, it.name), it.sizeBytes, it.sha256) }
            }

            return isModelDir(dir)
        }

        val expected = files(DIR_NAME)
        if (expected.isEmpty()) return false

        val missing = expected.filter { !verifyFile(File(dir, it.name), it.sizeBytes, "") }

        return missing.isEmpty()
    }

    // Скачивание произвольного списка файлов в files/models/<dir>.
    fun downloadFiles(
        dirName: String,
        expected: List<ModelFile>,
        onProgress: (Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {

        if (expected.isEmpty()) {
            onDone(false, "Не нашёл список файлов модели")
            return
        }

        val dir = File(baseDir(), dirName)
        if (!dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку модели")
            return
        }

        Thread({

            dir.listFiles(FileFilter { file -> file.name.endsWith(".part") })?.forEach { it.delete() }

            val totalBytes = expected.sumOf { it.sizeBytes }
            var doneBytes = 0L
            val hashes = LinkedHashMap<String, String>()

            for (file in expected) {

                val target = File(dir, file.name)

                if (verifyFile(target, file.sizeBytes, file.sha256)) {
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
                        return@Thread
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
                    onDone(false, "Не скачалось: ${file.name}")
                    return@Thread
                }

                if (!temp.renameTo(target)) {
                    temp.delete()
                    onDone(false, "Не смог сохранить ${file.name}")
                    return@Thread
                }

                if (!verifyFile(target, file.sizeBytes, file.sha256)) {
                    target.delete()
                    onDone(false, "Файл ${file.name} не прошёл проверку — скачался битым")
                    return@Thread
                }

                // Модель проверяем ДО переключения: неподходящую не активируем.
                val decision = SingleModel.decide(target)

                if (target.name.endsWith(".onnx", ignoreCase = true)) {
                    android.util.Log.w(
                        "BRAT", "stt: ${target.name} — " +
                            if (decision.supported) "подходит (${decision.kind})" else "не подойдёт: ${decision.reason}"
                    )
                }

                hashes[file.name] = sha256Hex(target)
                doneBytes += target.length()
            }

            try {
                File(dir, HASH_MARKER).writeText(
                    hashes.entries.joinToString("\n") { "${it.key} ${it.value}" } + "\n"
                )
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "не записал sha256: ${e.message}")
            }

            onDone(true, "Модель $dirName скачана")

        }, "brat-model-dl").start()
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