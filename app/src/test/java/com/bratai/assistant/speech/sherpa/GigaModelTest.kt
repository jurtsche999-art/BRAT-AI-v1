package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Одна модель GigaAM-v3 по кнопке (задание 01.01.27).
class GigaModelTest {

    private fun temp(): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "giga-model-test")
        dir.deleteRecursively()
        dir.mkdirs()
        return dir
    }

    @Test
    fun emptyIsNotReady() {
        val dir = temp()

        assertFalse(GigaModel.isReady(dir))
        assertFalse(GigaModel.hasAny(dir))
        assertEquals("GigaAM-v3 не скачана", GigaModel.status(dir))
        dir.deleteRecursively()
    }

    @Test
    fun rightSizeIsReady() {
        val dir = temp()

        java.io.RandomAccessFile(File(dir, GigaModel.ONNX), "rw").use { it.setLength(1024) }
        File(dir, GigaModel.TOKENS).writeText("<blk> 0\n")

        assertTrue(GigaModel.isReady(dir, expectedBytes = 1024))
        dir.deleteRecursively()
    }

    @Test
    fun halfDownloadedIsNotReady() {
        val dir = temp()

        File(dir, GigaModel.ONNX + ".part").writeText("кусок")

        assertFalse(GigaModel.hasAny(dir))
        dir.deleteRecursively()
    }

    @Test
    fun verifyChecksSizeAndHash() {
        val dir = temp()
        val file = File(dir, "x.onnx")
        file.writeText("abcdef")

        val hash = GigaDownloader.sha256Hex(file)

        assertTrue(GigaDownloader.verify(file, 6, hash))
        assertFalse("другой размер — брак", GigaDownloader.verify(file, 7, hash))
        assertFalse("другой хэш — брак", GigaDownloader.verify(file, 6, "00"))
        assertTrue("хэш не задан — только размер", GigaDownloader.verify(file, 6, ""))
        dir.deleteRecursively()
    }

    @Test
    fun progressTextIsReadable() {

        assertEquals("Скачиваю 42%", GigaModel.progressText(42))
        assertEquals("Скачиваю 12 МБ", GigaModel.progressText(-12))
    }

    @Test
    fun specsMatchTask() {

        val onnx = GigaModel.FILES.first { it.name == GigaModel.ONNX }
        val tokens = GigaModel.FILES.first { it.name == GigaModel.TOKENS }

        assertEquals(319869121L, onnx.bytes)
        assertEquals("0aacb41f70f0f5aaac4b45dd430337b9e16b180f22c72af04db8516e7609c3c0", onnx.sha256)
        assertEquals(2006L, tokens.bytes)
        assertTrue(onnx.url.contains("Smirnov75/GigaAM-v3-sherpa-onnx"))
    }

    @Test
    fun logLineShowsNemoBranch() {

        val line = GigaModel.logLine(File("/data/user/0/app/files/models/gigaam"))

        assertTrue(line.contains("ветка=nemo"))
        assertTrue(line.contains("hotwords выключены"))
    }
}