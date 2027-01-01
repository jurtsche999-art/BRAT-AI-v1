package com.bratai.assistant.speech.sherpa

import android.content.Context
import com.bratai.assistant.JsonCodec
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

// Голоса Piper: dmitri лежит в APK, остальные (irina / ruslan / denis) качаются
// по выбору. natasha в релизах sherpa/piper для ru_RU отсутствует — не выдумываем.
class VoiceRepository(private val context: Context) {

    companion object {

        const val ASSET_VOICES = "piper_voices.json"
        const val PREFS = "brat_settings"
        const val KEY_VOICE = "voice_id"
        const val DEFAULT_VOICE = "dmitri"
        const val BUNDLED_DIR = "piper/dmitri"
        const val ESPEAK_ASSET_DIR = "piper/dmitri/espeak-ng-data"

        // Разбор piper_voices.json — чистая часть, покрывается тестом.
        fun parseVoices(json: String): List<PiperVoice> {

            return JsonCodec.parseArray(json).mapNotNull { item ->

                val id = (item["id"] as? String)?.trim().orEmpty()
                if (id.isEmpty()) return@mapNotNull null

                val size = when (val value = item["sizeBytes"]) {
                    is Long -> value
                    is Double -> value.toLong()
                    else -> 0L
                }

                PiperVoice(
                    id = id,
                    title = (item["title"] as? String) ?: id,
                    bundled = item["bundled"] as? Boolean ?: false,
                    sampleRate = when (val value = item["sampleRate"]) {
                        is Long -> value.toInt()
                        else -> 22050
                    },
                    sizeBytes = size,
                    modelUrl = (item["modelUrl"] as? String).orEmpty(),
                    tokensUrl = (item["tokensUrl"] as? String).orEmpty(),
                    sha256 = (item["sha256"] as? String).orEmpty()
                )
            }
        }
    }

    data class PiperVoice(
        val id: String,
        val title: String,
        val bundled: Boolean,
        val sampleRate: Int,
        val sizeBytes: Long,
        val modelUrl: String,
        val tokensUrl: String,
        val sha256: String
    ) {

        // Пути в assets — только для встроенного голоса.
        val modelPath: String get() = "$BUNDLED_DIR/ru_RU-$id-medium.onnx"
        val tokensPath: String get() = "$BUNDLED_DIR/tokens.txt"
        val dataDirPath: String get() = ESPEAK_ASSET_DIR
    }

    fun voices(): List<PiperVoice> {

        val json = try {
            context.assets.open(ASSET_VOICES).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "piper_voices.json: ${e.message ?: e.javaClass.simpleName}")
            return emptyList()
        }

        // Задание 01.01.27: только вшитый голос — скачивания голосов нет.
        return parseVoices(json).filter { it.bundled }
    }

    fun voice(id: String): PiperVoice? = voices().firstOrNull { it.id == id }

    fun selectedVoice(): PiperVoice? {

        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_VOICE, DEFAULT_VOICE) ?: DEFAULT_VOICE

        return voice(id) ?: voice(DEFAULT_VOICE)
    }

    fun select(id: String) {

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VOICE, id)
            .apply()
    }

    fun voiceDir(voice: PiperVoice): File = File(File(context.filesDir, "piper"), voice.id)

    fun modelFile(voice: PiperVoice): File = File(voiceDir(voice), "ru_RU-${voice.id}-medium.onnx")

    fun tokensFile(voice: PiperVoice): File = File(voiceDir(voice), "tokens.txt")

    // espeak-ng-data общая для всех русских голосов.
    // ВАЖНО (краш 21.12): sherpa требует АБСОЛЮТНЫЙ путь к espeak-ng-data на диске.
    // Если передать путь внутри assets («piper/dmitri/espeak-ng-data»), espeak_Initialize
    // не находит данные, возвращает ошибку, а sherpa вызывает exit(-1) — и приложение
    // умирает с «destroyed mutex» в потоках hwui (см. InitEspeak в piper-phonemize-lexicon.cc).
    // Поэтому даже для встроенного голоса данные копируются в filesDir.
    fun dataDir(voice: PiperVoice): File = espeakDataDir()

    fun espeakDataDir(): File = File(File(context.filesDir, "piper"), "espeak-ng-data")

    // Копирует espeak-ng-data из assets в filesDir (один раз) и возвращает папку.
    fun ensureEspeakData(): File {
        copyEspeakData()
        return espeakDataDir()
    }

    fun isInstalled(voice: PiperVoice): Boolean {

        if (voice.bundled) {
            return try {
                context.assets.open(voice.modelPath).close()
                context.assets.open(voice.tokensPath).close()
                true
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "встроенный голос: ${e.message ?: e.javaClass.simpleName}")
                false
            }
        }

        return modelFile(voice).isFile && tokensFile(voice).isFile && espeakDataDir().isDirectory
    }

    fun sizeText(voice: PiperVoice): String {

        val bytes = if (voice.bundled) voice.sizeBytes else modelFile(voice).length()
        return (bytes / 1024 / 1024).toString() + " МБ"
    }

    fun download(voice: PiperVoice, onProgress: (Int) -> Unit, onDone: (Boolean, String) -> Unit) {

        if (voice.bundled) {
            onDone(true, "Голос уже в приложении")
            return
        }

        val dir = voiceDir(voice)
        if (!dir.exists() && !dir.mkdirs()) {
            onDone(false, "Не смог создать папку голоса")
            return
        }

        val total = voice.sizeBytes.coerceAtLeast(1L)

        try {
            val model = modelFile(voice)
            downloadFile(voice.modelUrl, model) { written ->
                onProgress(((written * 100) / total).toInt().coerceIn(0, 100))
            }

            if (model.length() != voice.sizeBytes) {
                model.delete()
                onDone(false, "Модель скачалась не целиком")
                return
            }

            downloadFile(voice.tokensUrl, tokensFile(voice)) { }

            copyEspeakData()

        } catch (e: Exception) {
            android.util.Log.w("BRAT", "скачивание голоса ${voice.id}: ${e.message ?: e.javaClass.simpleName}")
            onDone(false, "Не скачалось: ${e.message ?: e.javaClass.simpleName}")
            return
        }

        onDone(true, "Голос ${voice.title} готов: " + sizeText(voice))
    }

    fun delete(voice: PiperVoice) {

        if (voice.bundled) return
        voiceDir(voice).deleteRecursively()
    }

    private fun downloadFile(url: String, target: File, onBytes: (Long) -> Unit) {

        val temp = File(target.absolutePath + ".part")

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
        }

        connection.connect()

        if (connection.responseCode !in 200..299) {
            connection.disconnect()
            throw IllegalStateException("сервер ответил ${connection.responseCode}")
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
                    onBytes(written)
                }
            }
        }

        connection.disconnect()

        if (!temp.renameTo(target)) {
            temp.delete()
            throw IllegalStateException("не смог сохранить ${target.name}")
        }
    }

    // Копируем espeak-ng-data из APK один раз: скачанным голосам нужны файлы на диске.
    private fun copyEspeakData() {

        val target = espeakDataDir()
        if (target.isDirectory && target.listFiles()?.isNotEmpty() == true) return

        if (!target.mkdirs() && !target.isDirectory) {
            throw IllegalStateException("не смог создать папку espeak-ng-data")
        }

        val todo = ArrayDeque<String>()
        todo.addLast(ESPEAK_ASSET_DIR)

        while (todo.isNotEmpty()) {

            val path = todo.removeFirst()
            val children = context.assets.list(path).orEmpty()

            if (children.isEmpty()) {
                // Это файл — копируем.
                val relative = path.removePrefix(ESPEAK_ASSET_DIR).trimStart('/')
                val out = if (relative.isEmpty()) File(target, "espeak-ng-data") else File(target, relative)
                out.parentFile?.mkdirs()
                context.assets.open(path).use { input ->
                    FileOutputStream(out).use { output -> input.copyTo(output) }
                }
            } else {
                children.forEach { todo.addLast("$path/$it") }
            }
        }
    }
}