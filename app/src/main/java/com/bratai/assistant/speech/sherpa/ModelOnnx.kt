package com.bratai.assistant.speech.sherpa

import java.io.File

// Проверка метаданных ONNX до загрузки в sherpa.
//
// Зачем: sherpa на неподходящей модели делает exit(255) — процесс умирает
// молча. Проверено по исходникам sherpa-onnx 1.13.8:
//   offline-nemo-enc-dec-ctc-model.cc:Init читает macro SHERPA_ONNX_READ_META_DATA
//   (vocab_size, subsampling_factor) → при отсутствии SHERPA_ONNX_EXIT(-1);
//   online-t-one-ctc-model.cc:Init требует frame_length_ms, state_dim, sample_rate.
//
// Правильное место ключей — блок metadata_props ModelProto (поле 14, тег 0x72).
// Старый вариант искал подстроку в первых 256 КБ файла: «tokens.txt» в
// graph.input срабатывал как ложное «есть». Здесь блок metadata_props
// разбирается по proto, поэтому graph (входы/выходы) в ответ не попадает.
//
// Логика без Android — проверяется тестами на JVM.
object ModelOnnx {

    const val KEY_MODEL_TYPE = "model_type"
    const val KEY_VOCAB_SIZE = "vocab_size"
    const val KEY_SUBSAMPLING = "subsampling_factor"
    const val KEY_IS_GIGA_AM = "is_giga_am"

    // T-one streaming-модель: её Init читает эти три ключа.
    const val KEY_FRAME_LENGTH_MS = "frame_length_ms"
    const val KEY_STATE_DIM = "state_dim"
    const val KEY_SAMPLE_RATE = "sample_rate"

    // Тег metadata_props в ModelProto: field_number = 14, wire type 2 → 0x72.
    private const val METADATA_TAG = 0x72

    // Метаданные лежат в хвосте файла, вслед за graph. Читаем последние 1 МБ
    // (для sherpa-моделей хватает: проверено на t-one и gigaam).
    private const val TAIL_BYTES = 1024 * 1024
    private const val TAIL_HEAD_BYTES = 4 * 1024 * 1024

    // Ключи метаданных модели.
    fun keys(file: File): Set<String> {

        val fromTail = keysFromFile(file, TAIL_BYTES, tail = true)
        if (fromTail.isNotEmpty()) return fromTail

        // Резерв для моделей, где metadata_props стоит в начале файла.
        return keysFromFile(file, TAIL_HEAD_BYTES, tail = false)
    }

    private fun keysFromFile(file: File, size: Int, tail: Boolean): Set<String> {

        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                val available = raf.length()
                val length = if (available > size) size else available.toInt()
                if (length <= 0) return emptySet()
                val start = if (tail && available > size) available - size else 0L
                raf.seek(start)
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

    // Разбор блока metadata_props: 0x72, varint-длина, внутри пары EntryProto
    // (key = поле 1, тег 0x0A; value = поле 2, тег 0x12).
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

    // Значение ключа из metadata_props (пустая строка, если ключа нет).
    fun value(file: File, key: String): String {

        val fromTail = valueFromFile(file, key, TAIL_BYTES, tail = true)
        if (fromTail.isNotEmpty()) return fromTail
        return valueFromFile(file, key, TAIL_HEAD_BYTES, tail = false)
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
                    val entries = entriesWithValues(buffer, block.first, block.second)
                    entries.firstOrNull { it.first == key }?.second?.let { return it }
                    index = block.second
                }
                ""
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "onnx metadata value: ${e.message?.let { it } ?: e.javaClass.simpleName}")
            ""
        }
    }

    // Границы блока metadata_props: (начало, конец) или null.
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

            // Сразу за ключом должен стоять тег value 0x12.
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

    // varint: значение и позиция после него.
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

    // Строка protobuf: тег уже пропущен, дальше varint-длина и байты.
    fun readString(bytes: ByteArray, tagPos: Int, end: Int): Pair<String?, Int> {

        val (size, start) = readVarint(bytes, tagPos + 1, end)
        if (size <= 0 || start <= 0 || start + size > end) return Pair(null, -1)
        return Pair(String(bytes, start, size, Charsets.UTF_8), start + size)
    }

    private fun isKey(text: String): Boolean {
        if (text.isEmpty() || text.length > 40) return false
        return text.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
    }

    // Подходит ли одиночный ONNX для offline-распознавания через nemo_ctc.
    // sherpa читает vocab_size и subsampling_factor — без них exit(255).
    fun canOfflineNemoCtc(keys: Set<String>): Boolean =
        keys.contains(KEY_VOCAB_SIZE) && keys.contains(KEY_SUBSAMPLING)

    // Подходит ли одиночный ONNX для streaming T-one CTC.
    fun canOnlineToneCtc(keys: Set<String>): Boolean =
        keys.contains(KEY_FRAME_LENGTH_MS) && keys.contains(KEY_STATE_DIM) &&
            keys.contains(KEY_SAMPLE_RATE)

    // Почему модель не подошла — текст для лога (пусто = подошла).
    fun rejectReason(keys: Set<String>): String {

        if (canOnlineToneCtc(keys) || canOfflineNemoCtc(keys)) return ""

        if (keys.isEmpty()) {
            return "нет метаданных: ни t-one (frame_length_ms/state_dim/sample_rate), " +
                "ни gigaam (vocab_size/subsampling_factor) — sherpa убьёт процесс"
        }

        val missing = ArrayList<String>()
        if (!keys.contains(KEY_FRAME_LENGTH_MS)) missing.add(KEY_FRAME_LENGTH_MS)
        if (!keys.contains(KEY_VOCAB_SIZE)) missing.add(KEY_VOCAB_SIZE)
        return "нет ключей: " + missing.joinToString(", ") + " (есть: " + keys.joinToString(", ") + ")"
    }
}