package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Определение формата zip по содержимому (задание 30.12.26).
class ModelZipTest {

    @Test
    fun zipformerFlat() {

        val plan = ModelZip.plan("m.zip", listOf(
            "encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"
        ))

        assertTrue(plan.ok)
        assertEquals(ModelZip.Format.ZIPFORMER, plan.format)
        assertEquals("zipformer-ru", plan.folderName)
    }

    @Test
    fun zipformerInsideFolder() {

        val plan = ModelZip.plan("m.zip", listOf(
            "sherpa/encoder.onnx", "sherpa/decoder.onnx",
            "sherpa/joiner.onnx", "sherpa/tokens.txt"
        ))

        assertTrue("папка внутри архива не мешает", plan.ok)
        assertEquals(ModelZip.Format.ZIPFORMER, plan.format)
    }

    @Test
    fun singleOnnxToneWithPrefixedTokens() {

        // Владелец: любые файлы с «tokens» в имени принимаем.
        val plan = ModelZip.plan("t-one.zip", listOf("t-one_model.onnx", "t-one_tokens.txt"))

        assertTrue(plan.ok)
        assertEquals(ModelZip.Format.SINGLE_ONNX, plan.format)
        assertEquals("t-one", plan.folderName)
    }

    @Test
    fun singleOnnxWithTokens() {

        val plan = ModelZip.plan("z.zip", listOf("model.onnx", "tokens.txt"))

        assertTrue(plan.ok)
        assertEquals(ModelZip.Format.SINGLE_ONNX, plan.format)
    }

    @Test
    fun gigaamNameGivesFolder() {

        val plan = ModelZip.plan("z.zip", listOf("gigaam_v3_e2e_ctc_int8.onnx", "tokens.txt"))

        assertTrue(plan.ok)
        assertEquals(ModelZip.Format.SINGLE_ONNX, plan.format)
        assertEquals("gigaam", plan.folderName)
    }

    @Test
    fun tokensOnlyIsRejected() {

        val plan = ModelZip.plan("z.zip", listOf("tokens.txt"))

        assertFalse(plan.ok)
        assertEquals("В архиве нет .onnx", plan.error)
    }

    @Test
    fun severalModelsRejected() {

        val plan = ModelZip.plan("z.zip", listOf("a.onnx", "b.onnx", "tokens.txt"))

        assertFalse(plan.ok)
        assertEquals("В архиве больше одной модели — не выбираю", plan.error)
    }

    @Test
    fun threeOnnxWithoutTokensRejected() {

        val plan = ModelZip.plan("z.zip", listOf("encoder.onnx", "decoder.onnx", "joiner.onnx"))

        assertFalse(plan.ok)
        assertTrue("есть текст ошибки", plan.error != null)
    }
}