package com.bratai.assistant.speech.sherpa

import java.io.File

// Проверка модели ДО вызова sherpa: какой opset и какие метаданные.
//
// Зачем снова: GigaAM-v3 умеет приходить в двух вариантах — «сырой» из HF
// (opset ai.onnx.ml = 5) и исправленный нами (ai.onnx.ml = 4). Сырой валит процесс
// в нативном коде (tombstone_06), и Kotlin-catch его не ловит. Поэтому перед
// загрузкой читаем хвост файла и отказываемся мягко, с причиной в журнале.
//
// Ключи метаданных у GigaAM, которые нужны sherpa в nemo_ctc:
//   vocab_size, subsampling_factor, is_giga_am=1, normalize_type=per_feature.
//
// Логика без Android — проверяется тестами на JVM.
object ModelCheck {

    const val MAX_ML_OPSET = 4
    const val MAX_OPSET = 25

    private const val TAIL = 2 * 1024 * 1024

    // opset_import из хвоста ModelProto: список «домен=версия».
    fun opsets(file: File): List<Pair<String, Int>> {

        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val length = minOf(raf.length(), TAIL.toLong()).toInt()
                raf.seek(raf.length() - length)
                val buf = ByteArray(length)
                raf.readFully(buf)
                parseOpsets(buf)
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "opset: ${e.message ?: e.javaClass.simpleName}")
            emptyList()
        }
    }

    fun parseOpsets(data: ByteArray): List<Pair<String, Int>> {

        val result = ArrayList<Pair<String, Int>>()
        var i = 0

        while (i < data.size - 2) {

            if ((data[i].toInt() and 0xFF) != 0x42) {
                i++
                continue
            }

            val (size, start) = varint(data, i + 1, data.size)
            // Блок opset_import короткий (домен + версия).
            if (size <= 0 || size > 64 || start <= 0 || start + size > data.size) {
                i++
                continue
            }

            val end = start + size
            var version = 0
            val domains = ArrayList<String>()
            var pos = start

            while (pos < end - 1) {
                val tag = data[pos].toInt() and 0xFF
                val field = tag shr 3
                val wire = tag and 7

                if (wire == 0) {
                    val (value, after) = varint(data, pos + 1, end)
                    if (after <= pos) break
                    if (field == 2) version = value
                    pos = after
                } else if (wire == 2) {
                    val (len, textStart) = varint(data, pos + 1, end)
                    if (len < 0 || textStart <= 0 || textStart + len > end) break
                    if (field == 1) domains.add(String(data, textStart, len, Charsets.UTF_8))
                    pos = textStart + len
                } else {
                    break
                }
            }

            val domain = domains.joinToString(",")

            // Правдоподобные версии; ai.onnx.ml — не выше 4.
            val ok = domain.isEmpty() || domain == "ai.onnx" || domain == "ai.onnx.ml"
            if ((ok && version in 1..MAX_OPSET) ||
                (!ok && version in 1..MAX_ML_OPSET && domain.length > 3)
            ) {
                result.add(Pair(domain.ifBlank { "ai.onnx" }, version))
            }

            i = end
        }

        return result
    }

    // Причина отказа ("" = можно грузить).
    fun rejectReason(file: File): String {

        if (!file.isFile) return "файла нет"

        val opsets = opsets(file)

        val ml = opsets.firstOrNull { it.first == "ai.onnx.ml" && it.second > MAX_ML_OPSET }
        if (ml != null) {
            return "opset ai.onnx.ml = ${ml.second} > $MAX_ML_OPSET: onnxruntime sherpa такой файл " +
                "не примет (нужен «Скачать» ещё раз, файл с хэшем " + GigaModel.ONNX_SHA256.take(8) + "…)"
        }

        // Ключи метаданных: без vocab_size sherpa зовёт exit(255).
        val keys = metadataKeys(file)
        if (!keys.contains("vocab_size") || !keys.contains("subsampling_factor")) {
            return "в метаданных нет vocab_size/subsampling_factor — sherpa уйдёт в exit(255)"
        }

        return ""
    }

    // Ключи metadata_props (блок 0x72) из хвоста файла.
    fun metadataKeys(file: File): Set<String> {

        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val length = minOf(raf.length(), TAIL.toLong()).toInt()
                raf.seek(raf.length() - length)
                val buf = ByteArray(length)
                raf.readFully(buf)
                parseKeys(buf)
            }
        } catch (e: Exception) {
            emptySet()
        }
    }

    fun parseKeys(data: ByteArray): Set<String> {

        val keys = HashSet<String>()
        var i = 0

        while (i < data.size - 2) {

            if ((data[i].toInt() and 0xFF) != 0x72) {
                i++
                continue
            }

            val (size, start) = varint(data, i + 1, data.size)
            if (size <= 0 || start <= 0 || start + size > data.size) {
                i++
                continue
            }

            val end = start + size
            var pos = start

            while (pos < end - 2) {
                if ((data[pos].toInt() and 0xFF) != 0x0A) {
                    pos++
                    continue
                }
                val (key, afterKey) = stringAt(data, pos, end)
                if (key != null && key.length <= 40 &&
                    afterKey > 0 && afterKey < end && (data[afterKey].toInt() and 0xFF) == 0x12
                ) {
                    val (_, afterValue) = stringAt(data, afterKey, end)
                    if (afterValue > 0) {
                        keys.add(key)
                        pos = afterValue
                        continue
                    }
                }
                pos++
            }

            i = end
        }

        return keys
    }

    private fun varint(b: ByteArray, o: Int, end: Int): Pair<Int, Int> {

        var v = 0
        var shift = 0
        var p = o

        while (p < end) {
            val x = b[p].toInt() and 0xFF
            p++
            v = v or ((x and 0x7F) shl shift)
            if (x and 0x80 == 0) return Pair(v, p)
            shift += 7
            if (shift > 21) break
        }

        return Pair(-1, -1)
    }

    private fun stringAt(b: ByteArray, tag: Int, end: Int): Pair<String?, Int> {

        val (len, start) = varint(b, tag + 1, end)
        if (len <= 0 || start <= 0 || start + len > end) return Pair(null, -1)
        return Pair(String(b, start, len, Charsets.UTF_8), start + len)
    }
}