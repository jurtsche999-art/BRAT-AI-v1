package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Разбор metadata_props и opset_import ONNX + выбор распознавателя (31.12.26).
//
// Почему появилось: v83–v91 падали с SIGABRT в нативном коде sherpa, когда
// модель со сконвертированным bake (ai.onnx.ml = 5) грузилась в offline nemo_ctc,
// а t-one вообще не может грузиться offline. Здесь проверяются правила выбора.
class ModelOnnxTest {

    // Вспомогательные: varint и сборка ModelProto.
    private fun varint(value: Int): ByteArray {

        var v = value
        val out = ArrayList<Byte>()

        while (true) {
            val b = v and 0x7F
            v = v shr 7
            if (v == 0) {
                out.add(b.toByte())
                return out.toByteArray()
            }
            out.add((b or 0x80).toByte())
        }
    }

    private fun model(entries: List<Pair<String, String>>, opsets: List<Pair<String, Int>>): ByteArray {

        val metaBody = ArrayList<Byte>()

        for ((key, value) in entries) {
            val kb = key.toByteArray()
            val vb = value.toByteArray()
            metaBody.add(0x0A)
            metaBody.addAll(varint(kb.size).toList())
            kb.forEach { metaBody.add(it) }
            metaBody.add(0x12)
            metaBody.addAll(varint(vb.size).toList())
            vb.forEach { metaBody.add(it) }
        }

        val head = ArrayList<Byte>()

        for ((domain, version) in opsets) {
            val db = domain.toByteArray()
            val idProto = ArrayList<Byte>()
            idProto.add(0x0A)
            idProto.addAll(varint(db.size).toList())
            db.forEach { idProto.add(it) }
            idProto.add(0x10)
            idProto.addAll(varint(version).toList())

            head.add(0x42)
            head.addAll(varint(idProto.size).toList())
            idProto.forEach { head.add(it) }
        }

        head.add(0x72)
        head.addAll(varint(metaBody.size).toList())
        metaBody.forEach { head.add(it) }

        return head.toByteArray()
    }

    private fun keysOf(bytes: ByteArray) = ModelOnnx.keysFromBytes(bytes, bytes.size)

    private val toneKeys = listOf(
        "model_type" to "t-one",
        "sample_rate" to "8000",
        "frame_length_ms" to "300",
        "state_dim" to "219729"
    )

    private val gigaKeys = listOf(
        "vocab_size" to "1025",
        "subsampling_factor" to "4",
        "normalize_type" to "per_feature",
        "is_giga_am" to "1"
    )

    @Test
    fun toneModelIsOnlineToneCtc() {

        // Официальная t-one: metadata есть, opset ai.onnx 17.
        val bytes = model(toneKeys, listOf("" to 17))
        val keys = keysOf(bytes)

        assertTrue(ModelOnnx.canOnlineToneCtc(keys))
        assertFalse("у t-one нет vocab_size — offline nemo_ctc не годится", ModelOnnx.canOfflineNemoCtc(keys))
        assertEquals(SingleModel.Kind.TONE_ONLINE, SingleModel.decide(keys).kind)
        assertEquals("", ModelOnnx.badOpsetReason(ModelOnnx.opsets(bytes, bytes.size)))
    }

    @Test
    fun gigaamIsOfflineNemoCtc() {

        val bytes = model(gigaKeys, listOf("" to 17))
        val keys = keysOf(bytes)

        assertTrue(ModelOnnx.canOfflineNemoCtc(keys))
        assertEquals(SingleModel.Kind.NEMO_OFFLINE, SingleModel.decide(keys).kind)
    }

    @Test
    fun convertedModelWithMlOpsetFiveIsRejectedBeforeSherpa() {

        // Так падала v91: модель из PyTorch с ai.onnx.ml = 5 -> Ort::Exception -> abort.
        val bytes = model(toneKeys, listOf("" to 17, "ai.onnx.ml" to 5))
        val opsets = ModelOnnx.opsets(bytes, bytes.size)

        assertEquals(2, opsets.size)
        assertTrue(ModelOnnx.badOpsetReason(opsets).contains("ai.onnx.ml = 5"))
    }

    @Test
    fun mlOpsetFourIsFine() {

        val bytes = model(gigaKeys, listOf("" to 17, "ai.onnx.ml" to 4))

        assertEquals("", ModelOnnx.badOpsetReason(ModelOnnx.opsets(bytes, bytes.size)))
    }

    @Test
    fun modelTypeOnlyIsRejected() {

        val keys = keysOf(model(listOf("model_type" to "EncDecCTCModelBPE"), listOf("" to 17)))
        val decision = SingleModel.decide(keys)

        assertFalse(decision.supported)
        assertTrue("причина названа: ${decision.reason}", decision.reason.contains("нет ключей"))
    }

    @Test
    fun emptyMetadataIsRejected() {

        val decision = SingleModel.decide(emptySet())

        assertEquals(SingleModel.Kind.UNSUPPORTED, decision.kind)
        assertTrue(decision.reason.contains("нет метаданных"))
    }

    @Test
    fun graphStringsAreNotMetadata() {

        // graph.input (features/log_probs) в ответ не попадает: читаем только блок 0x72.
        val bytes = model(listOf("vocab_size" to "1025"), listOf("" to 17))

        assertEquals(setOf("vocab_size"), keysOf(bytes))
    }

    @Test
    fun valueIsRead() {

        val bytes = model(listOf("sample_rate" to "8000", "frame_length_ms" to "300"), listOf("" to 17))
        // Блок metadata_props (0x72) идёт после opset_import: ищем его смещение.
        val start = (0 until bytes.size - 1).first { (bytes[it].toInt() and 0xFF) == 0x72 }
        val entries = ModelOnnx.entriesWithValues(bytes, start + 2, bytes.size)

        assertEquals("8000", entries.first { it.first == "sample_rate" }.second)
    }

    @Test
    fun tonePaddingIsThreeHundredAndSixHundredMs() {

        assertEquals(8000 * 300 / 1000, SingleModel.toneLeftPadding(8000).size)
        assertEquals(8000 * 600 / 1000, SingleModel.toneRightPadding(8000).size)
    }
}