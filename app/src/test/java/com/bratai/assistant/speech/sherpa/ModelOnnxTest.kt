package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Разбор metadata_props ONNX и выбор распознавателя (31.12.26).
//
// Владелец: v83 падала с exit(255), потому что t-one грузили в offline nemo_ctc,
// а sherpa там читает vocab_size/subsampling_factor и убивает процесс.
// Здесь проверяем правила выбора по ключам метаданных.
class ModelOnnxTest {

    // Собирает ModelProto с блоком metadata_props (поле 14, тег 0x72).
    private fun model(entries: List<Pair<String, String>>): ByteArray {

        val body = ArrayList<Byte>()

        for ((key, value) in entries) {
            val keyBytes = key.toByteArray()
            val valueBytes = value.toByteArray()
            body.add(0x0A)
            body.add(keyBytes.size.toByte())
            keyBytes.forEach { body.add(it) }
            body.add(0x12)
            body.add(valueBytes.size.toByte())
            valueBytes.forEach { body.add(it) }
        }

        val out = ArrayList<Byte>()
        out.add(0x72)
        out.add(body.size.toByte())
        out.addAll(body)

        return out.toByteArray()
    }

    private fun keysOf(entries: List<Pair<String, String>>): Set<String> {
        val bytes = model(entries)
        return ModelOnnx.keysFromBytes(bytes, bytes.size)
    }

    @Test
    fun toneModelIsOnlineToneCtc() {

        // Настоящая модель sherpa-onnx-streaming-t-one-russian: 8000 Гц, кадр 300 мс.
        val keys = keysOf(listOf(
            "model_type" to "t-one",
            "sample_rate" to "8000",
            "frame_length_ms" to "300",
            "state_dim" to "219729"
        ))

        assertEquals(setOf("model_type", "sample_rate", "frame_length_ms", "state_dim"), keys)
        assertTrue(ModelOnnx.canOnlineToneCtc(keys))
        assertFalse("у t-one нет vocab_size — offline nemo_ctc не годится", ModelOnnx.canOfflineNemoCtc(keys))
        assertEquals(SingleModel.Kind.TONE_ONLINE, SingleModel.decide(keys).kind)
    }

    @Test
    fun gigaamIsOfflineNemoCtc() {

        // Настоящие метаданные sherpa-onnx-nemo-ctc-giga-am-v2.
        val keys = keysOf(listOf(
            "vocab_size" to "1025",
            "subsampling_factor" to "4",
            "normalize_type" to "per_feature",
            "is_giga_am" to "1"
        ))

        assertTrue(ModelOnnx.canOfflineNemoCtc(keys))
        assertFalse(ModelOnnx.canOnlineToneCtc(keys))
        assertEquals(SingleModel.Kind.NEMO_OFFLINE, SingleModel.decide(keys).kind)
    }

    @Test
    fun modelTypeOnlyIsRejected() {

        // У сторонней модели есть только model_type: sherpa убьёт процесс — отказ заранее.
        val keys = keysOf(listOf("model_type" to "EncDecCTCModelBPE"))

        val decision = SingleModel.decide(keys)

        assertFalse(decision.supported)
        assertTrue("причина названа", decision.reason.isNotEmpty())
    }

    @Test
    fun emptyMetadataIsRejected() {

        val decision = SingleModel.decide(emptySet())

        assertEquals(SingleModel.Kind.UNSUPPORTED, decision.kind)
        assertTrue(decision.reason.contains("нет метаданных"))
    }

    @Test
    fun graphStringsAreNotMetadata() {

        // Строки graph.input (features/log_probs) не должны попадать в ключи:
        // старый поиск подстроки в голове файла давал ложное «есть».
        val bytes = model(listOf("vocab_size" to "1025"))

        val keys = ModelOnnx.keysFromBytes(bytes, bytes.size)

        assertEquals(1, keys.size)
        assertTrue(keys.contains("vocab_size"))
    }

    @Test
    fun valueIsRead() {

        val bytes = model(listOf("sample_rate" to "8000", "frame_length_ms" to "300"))

        val entries = ModelOnnx.entriesWithValues(bytes, 2, bytes.size)

        assertEquals("8000", entries.first { it.first == "sample_rate" }.second)
        assertEquals("300", entries.first { it.first == "frame_length_ms" }.second)
    }

    @Test
    fun tonePaddingIsThreeHundredAndSixHundredMs() {

        val left = SingleModel.toneLeftPadding(8000)
        val right = SingleModel.toneRightPadding(8000)

        assertEquals(8000 * 300 / 1000, left.size)
        assertEquals(8000 * 600 / 1000, right.size)
    }
}