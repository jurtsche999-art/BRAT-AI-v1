package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Разбор assets/model_urls.json и проверка файлов модели (без Android и без сети).
class SherpaModelFilesTest {

    private fun assetJson(): String {

        val candidates = listOf(
            File("src/main/assets/model_urls.json"),
            File("app/src/main/assets/model_urls.json")
        )

        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("model_urls.json не найден", file)

        return file!!.readText()
    }

    @Test
    fun modelUrlsParseFiveSttFiles() {

        val files = SherpaModelManager.parseModelFiles(assetJson())

        assertEquals(5, files.size)
        assertEquals(
            listOf("encoder.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt", "bpe.model"),
            files.map { it.name }
        )
    }

    @Test
    fun sttSizesMatchSpec() {

        val files = SherpaModelManager.parseModelFiles(assetJson()).associateBy { it.name }

        assertEquals(90994145L, files["encoder.onnx"]!!.sizeBytes)
        assertEquals(2093080L, files["decoder.onnx"]!!.sizeBytes)
        assertEquals(1026462L, files["joiner.onnx"]!!.sizeBytes)
        assertEquals(6388L, files["tokens.txt"]!!.sizeBytes)
        assertEquals(246184L, files["bpe.model"]!!.sizeBytes)

        val total = files.values.sumOf { it.sizeBytes }
        assertTrue("модель ~94,9 МБ, а не $total", total > 94_000_000L && total < 96_000_000L)
    }

    @Test
    fun urlsPointToZipformerSmallRu() {

        val files = SherpaModelManager.parseModelFiles(assetJson())

        files.forEach { file ->
            assertTrue(
                "неожиданный адрес: ${file.url}",
                file.url.startsWith("https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-small-ru")
            )
        }
    }

    @Test
    fun parseIgnoresBrokenEntries() {

        val json = """
        {"stt": {"files": [
            {"url": "https://example.com/encoder.onnx", "sizeBytes": 10, "sha256": ""},
            {"url": "", "sizeBytes": 20},
            {"sha256": "abc"}
        ]}}
        """.trimIndent()

        val files = SherpaModelManager.parseModelFiles(json)

        assertEquals(1, files.size)
        assertEquals("encoder.onnx", files[0].name)
        assertEquals(10L, files[0].sizeBytes)
    }

    @Test
    fun sha256OfKnownContent() {

        val file = File.createTempFile("brat-hash", ".bin")
        file.writeText("брат")

        val hash = SherpaModelManager.sha256Hex(file)

        assertEquals(64, hash.length)
        assertTrue("хэш должен быть шестнадцатеричным: $hash", hash.all { it in "0123456789abcdef" })
        assertEquals(hash, SherpaModelManager.sha256Hex(file))

        file.delete()
    }

    @Test
    fun verifyFileChecksSizeAndHash() {

        val file = File.createTempFile("brat-verify", ".bin")
        file.writeText("модель")

        val hash = SherpaModelManager.sha256Hex(file)
        val size = file.length()

        assertTrue(SherpaModelManager.verifyFile(file, size, hash))
        assertTrue(SherpaModelManager.verifyFile(file, 0L, ""))
        assertFalse(SherpaModelManager.verifyFile(file, size + 1, hash))
        assertFalse(SherpaModelManager.verifyFile(file, size, "0".repeat(64)))
        assertFalse(SherpaModelManager.verifyFile(File(file.parentFile, "нет-такого"), 0L, ""))

        file.delete()
    }
}