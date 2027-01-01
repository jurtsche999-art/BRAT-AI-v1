package com.bratai.assistant.speech.sherpa

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// Скачивание GigaAM-v3 по кнопке (задание 01.01.27).
//
// Требования задания:
//   * всё в фоне, прогресс в видимой строке (раньше ломался — здесь обновляем на каждый блок);
//   * после скачивания проверка размера и sha256, не совпало — удалить и сказать
//     «скачалось с ошибкой»;
//   * файлы кладём в files/models/gigaam/ через .part, чтобы недописанное не считалось моделью.
//
// Логика без Android (размер/хэш/имена) — проверяется тестами на JVM.
class GigaDownloader(private val dir: File) {

    // Скачать все файлы. onProgress: 0..100 (или -1/−МБ при неизвестном размере).
    fun download(onProgress: (Int) -> Unit, onDone: (Boolean, String) -> Unit) {

        Thread({

            if (!dir.exists() && !dir.mkdirs()) {
                onDone(false, "Не смог создать папку модели")
                return@Thread
            }

            // Хвосты прошлых попыток не занимают место.
            dir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }

            val total = GigaModel.FILES.sumOf { it.bytes }
            var doneBytes = 0L

            for (spec in GigaModel.FILES) {

                val target = File(dir, spec.name)

                if (verify(target, spec)) {
                    doneBytes += target.length()
                    onProgress(percent(doneBytes, total))
                    continue
                }

                val part = File(dir, spec.name + ".part")

                val code = fetch(spec.url, part) { written ->
                    onProgress(percent(doneBytes + written, total))
                }

                if (code != 0) {
                    part.delete()
                    onDone(false, "Не скачалось: ${spec.name} (ошибка $code)")
                    return@Thread
                }

                if (!part.renameTo(target)) {
                    part.delete()
                    onDone(false, "Не смог сохранить ${spec.name}")
                    return@Thread
                }

                if (!verify(target, spec)) {
                    target.delete()
                    onDone(false, "${spec.name}: скачалось с ошибкой")
                    return@Thread
                }

                doneBytes += target.length()
                onProgress(percent(doneBytes, total))
            }

            onDone(true, GigaModel.status(dir))

        }, "brat-giga-dl").apply { isDaemon = true }.start()
    }

    private fun percent(done: Long, total: Long): Int =
        if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1

    // Возвращает 0 при успехе, иначе HTTP-код (или -1 для сетевой ошибки).
    private fun fetch(url: String, target: File, onBytes: (Long) -> Unit): Int {

        return try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
            }

            connection.connect()

            if (connection.responseCode !in 200..299) {
                val code = connection.responseCode
                connection.disconnect()
                return code
            }

            connection.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(256 * 1024)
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
            0
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "скачивание $url: ${e.message ?: e.javaClass.simpleName}")
            -1
        }
    }

    companion object {

        // Проверка скачанного: размер (всегда) и sha256 (если задан).
        fun verify(file: File, spec: GigaModel.FileSpec): Boolean =
            verify(file, spec.bytes, spec.sha256)

        fun verify(file: File, bytes: Long, sha256: String): Boolean {

            if (!file.isFile || file.length() == 0L) return false
            if (bytes > 0 && file.length() != bytes) return false
            if (sha256.isEmpty()) return true

            return sha256Hex(file).equals(sha256, ignoreCase = true)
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
}