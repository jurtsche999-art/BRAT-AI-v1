package com.bratai.assistant.speech.sherpa

import java.io.File

// Проверка ONNX-модели до вызова sherpa.
//
// Две независимые причины, по которым приложение умирало молча (обе проверены
// на настоящих файлах 31.12.26):
//
//  1. opset. onnxruntime внутри sherpa принимает ai.onnx.ml только до 4. Модель,
//     сконвертированная из PyTorch со всеми импортами (ai.onnx.ml = 5), валит
//     процесс с «ONNX Runtime only *guarantees* support…» → SIGABRT прямо в
//     нативном коде, и никакой Kotlin-catch не спасает.
//  2. метаданные. Offline nemo_ctc читает vocab_size и subsampling_factor
//     (offline-nemo-enc-dec-ctc-model.cc:Init → SHERPA_ONNX_EXIT(-1) без них);
//     streaming t-one читает frame_length_ms, state_dim, sample_rate
//     (online-t-one-ctc-model.cc:Init).
//
// Поэтому тип распознавателя решают только метаданные самой модели, а opset
// проверяется первым — на нём модель отбраковывается без единого вызова sherpa.
// Логика без Android — проверяется тестами на JVM.
object ModelOnnx {

    const val KEY_MODEL_TYPE = "model_type"
    const val KEY_VOCAB_SIZE = "vocab_size"
    const val KEY_SUBSAMPLING = "subsampling_factor"
    const val KEY_FRAME_LENGTH_MS = "frame_length_ms"
    const val KEY_STATE_DIM = "state_dim"
    const val KEY_SAMPLE_RATE = "sample_rate"

    // Максимум ai.onnx.ml в onnxruntime, который везёт sherpa.
    const val MAX_ML_OPSET = 4

    // Правдоподобный максимум версии opset (onnx 1.19 — opset 25).
    const val MAX_OPSET_VERSION = 25

    // metadata_props в ModelProto: поле 14, wire type 2.
    private const val METADATA_TAG = 0x72

    private const val TAIL_BYTES = 1024 * 1024
    private const val HEAD_BYTES = 512 * 1024

    data class Opsets(val domain: String, val version: Int)

    // ---------------- opset ----------------

    // Все opset_import модели (поле 8 ModelProto).
    //
    // Ключевая тонкость опросника protobuf: в блоках, вложенных в ModelProto,
    // первыми идут имя оператора/граф, и только потом поля 1/2. Поэтому домен
    // берём как ВСЮ последовательность field 1 через запятую (в блоках "0x42"
    // он один), а не «последнее прочитанное 0x0A».
    fun opsets(data: ByteArray, length: Int): List<Opsets> {

        val result = ArrayList<Opsets>()
        var index = 0

        while (index < length - 2) {

            if ((data[index].toInt() and 0xFF) != 0x42) {
                index++
                continue
            }

            val (size, start) = readVarint(data, index + 1, length)
            // Блок opset_import короткий (домен + версия). Длинный блок 0x42 —
            // это граф или веса, туда не лезем.
            if (size <= 0 || size > 64 || start <= 0 || start + size > length) {
                index++
                continue
            }

            val end = start + size
            var versions = 0
            val domains = ArrayList<String>()

            var pos = start
            while (pos < end - 1) {
                val tag = data[pos].toInt() and 0xFF
                val field = tag shr 3
                val wire = tag and 7

                if (wire == 0) {
                    val (value, after) = readVarint(data, pos + 1, end)
                    if (after <= pos) break
                    if (field == 2) versions = value
                    pos = after
                } else if (wire == 2) {
                    val (len, textStart) = readVarint(data, pos + 1, end)
                    if (len < 0 || textStart <= 0 || textStart + len > end) break
                    if (field == 1) domains.add(String(data, textStart, len, Charsets.UTF_8))
                    pos = textStart + len
                } else {
                    break
                }
            }

            val domain = domains.joinToString(",")

            val known = domain.isEmpty() || domain == "ai.onnx" || domain == "ai.onnx.ml"

            if ((known && versions in 1..MAX_OPSET_VERSION) ||
                (!known && versions in 1..MAX_ML_OPSET && domain.length > 3)
            ) {
                result.add(Opsets(domain.ifBlank { "ai.onnx" }, versions))
            }

            index = end
        }

        return result
    }

    // opset_import лежит в ModelProto ПОСЛЕ графа и весов (у t-one — за 300 байт
    // до конца файла в 144 МБ), поэтому читаем голову и хвост, а не только начало.
    fun opsets(file: File): List<Opsets> {

        val fromTail = opsetsFromFile(file, TAIL_BYTES, tail = true)
        if (fromTail.isNotEmpty()) return fromTail
        return opsetsFromFile(file, HEAD_BYTES, tail = false)
    }

    private fun opsetsFromFile(file: File, size: Int, tail: Boolean): List<Opsets> {

        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val available = raf.length()
                val length = if (available > size) size else available.toInt()
                if (length <= 0) return emptyList()
                raf.seek(if (tail && available > size) available - size else 0L)
                val buffer = ByteArray(length)
                raf.readFully(buffer)
                opsets(buffer, length)
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "onnx opset: ${e.message ?: e.javaClass.simpleName}")
            emptyList()
        }
    }

    // Модель не загрузится в sherpa из-за opset.
    fun badOpsetReason(opsets: List<Opsets>): String {

        val ml = opsets.firstOrNull { it.domain == "ai.onnx.ml" && it.version > MAX_ML_OPSET }
            ?: return ""

        return "opset ai.onnx.ml = ${ml.version} > $MAX_ML_OPSET: onnxruntime sherpa " +
            "не примет модель и убьёт процесс (нужен opset <= $MAX_ML_OPSET)"
    }

    // ---------------- метаданные ----------------

    fun keys(file: File): Set<String> {

        val fromTail = keysFromFile(file, TAIL_BYTES, tail = true)
        if (fromTail.isNotEmpty()) return fromTail
        return keysFromFile(file, HEAD_BYTES, tail = false)
    }

    private fun keysFromFile(file: File, size: Int, tail: Boolean): Set<String> {

        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val available = raf.length()
                val length = if (available > size) size else available.toInt()
                if (length <= 0) return emptySet()
                raf.seek(if (tail && available > size) available - size else 0L)
                val buffer = ByteArray(length)
                raf.readFully(buffer)
                keysFromBytes(buffer, length)
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "onnx metadata: ${e.message ?: e.javaClass.simpleName}")
            emptySet()
        }
    }

    fun metadataHas(file: File, key: String): Boolean = keys(file).contains(key)

    // Блок metadata_props (0x72) → его пары key/value.
    fun keysFromBytes(bytes: ByteArray, length: Int): Set<String> {

        val found = HashSet<String>()
        var index = 0

        while (index < length - 2) {

            val block = metadataBlock(bytes, index, length)
            if (block == null) {
                index++
                continue
            }

            val keys = entriesWithValues(bytes, block.first, block.second).map { it.first }
            if (keys.isEmpty()) {
                index++
                continue
            }

            found.addAll(keys)
            index = block.second
        }

        return found
    }

    // Значение ключа из metadata_props ("" если ключа нет).
    fun value(file: File, key: String): String {

        val fromTail = valueFromFile(file, key, TAIL_BYTES, tail = true)
        if (fromTail.isNotEmpty()) return fromTail
        return valueFromFile(file, key, HEAD_BYTES, tail = false)
    }

    private fun valueFromFile(file: File, key: String, size: Int, tail: Boolean): String {

        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val available = raf.length()
                val length = if (available > size) size else available.toInt()
                if (length <= 0) return ""
                raf.seek(if (tail && available > size) available - size else 0L)
                val buffer = ByteArray(length)
                raf.readFully(buffer)

                var index = 0
                while (index < length - 2) {
                    val block = metadataBlock(buffer, index, length)
                    if (block == null) {
                        index++
                        continue
                    }
                    entriesWithValues(buffer, block.first, block.second)
                        .firstOrNull { it.first == key }
                        ?.let { return it.second }
                    index = block.second
                }
                ""
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "onnx metadata value: ${e.message ?: e.javaClass.simpleName}")
            ""
        }
    }

    private fun metadataBlock(bytes: ByteArray, index: Int, length: Int): Pair<Int, Int>? {

        if ((bytes[index].toInt() and 0xFF) != METADATA_TAG) return null

        val (size, start) = readVarint(bytes, index + 1, length)
        if (size <= 0 || start <= 0 || start + size > length) return null

        return Pair(start, start + size)
    }

    // Пары key/value одного блока metadata_props.
    fun entriesWithValues(bytes: ByteArray, start: Int, end: Int): List<Pair<String, String>> {

        val entries = ArrayList<Pair<String, String>>()
        var pos = start

        while (pos < end - 2) {

            if ((bytes[pos].toInt() and 0xFF) != 0x0A) {
                pos++
                continue
            }

            val (key, afterKey) = readString(bytes, pos, end)
            if (key == null || !isKey(key)) {
                pos++
                continue
            }

            if (afterKey > 0 && afterKey < end && (bytes[afterKey].toInt() and 0xFF) == 0x12) {
                val (value, afterValue) = readString(bytes, afterKey, end)
                if (afterValue > 0) {
                    entries.add(Pair(key, value ?: ""))
                    pos = afterValue
                    continue
                }
            }

            pos++
        }

        return entries
    }

    fun readVarint(bytes: ByteArray, offset: Int, end: Int): Pair<Int, Int> {

        var value = 0
        var shift = 0
        var pos = offset

        while (pos < end) {
            val b = bytes[pos].toInt() and 0xFF
            pos++
            value = value or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return Pair(value, pos)
            shift += 7
            if (shift > 21) break
        }

        return Pair(-1, -1)
    }

    fun readString(bytes: ByteArray, tagPos: Int, end: Int): Pair<String?, Int> {

        val (size, start) = readVarint(bytes, tagPos + 1, end)
        if (size <= 0 || start <= 0 || start + size > end) return Pair(null, -1)
        return Pair(String(bytes, start, size, Charsets.UTF_8), start + size)
    }

    private fun isKey(text: String): Boolean {
        if (text.isEmpty() || text.length > 40) return false
        return text.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
    }

    // ---------------- решение ----------------

    // Подходит ли для offline nemo_ctc (GigaAM и совместимые).
    fun canOfflineNemoCtc(keys: Set<String>): Boolean =
        keys.contains(KEY_VOCAB_SIZE) && keys.contains(KEY_SUBSAMPLING)

    // Подходит ли для streaming t-one CTC.
    fun canOnlineToneCtc(keys: Set<String>): Boolean =
        keys.contains(KEY_FRAME_LENGTH_MS) && keys.contains(KEY_STATE_DIM) &&
            keys.contains(KEY_SAMPLE_RATE)
}