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

        // Качаем ИСПРАВЛЕННЫЙ файл (opset-домены вычищены), не сырой из HF.
        assertEquals(319868980L, onnx.bytes)
        assertEquals("89f49b3185838b033f358ec8ea73e2690bf2db593a02777b93dc8f5490e700b7", onnx.sha256)
        assertTrue(onnx.url.contains("BRAT-AI-v1/releases/download/asr-gigaam-v3"))
        assertEquals(2006L, tokens.bytes)
    }

    @Test
    fun rawHfFileIsReportedAsOldVersion() {

        val dir = temp()
        java.io.RandomAccessFile(File(dir, GigaModel.ONNX), "rw").use { it.setLength(319869121L) }

        assertTrue("видно, что файл старый: " + GigaModel.status(dir), GigaModel.status(dir).contains("старая версия"))
        dir.deleteRecursively()
    }

    @Test
    fun mlOpsetFiveIsRejectedBeforeSherpa() {

        // Так падал tombstone_06: сырой файл с ai.onnx.ml = 5.
        val data = byteArrayOf(0x42, 0x0E, 0x0A, 0x0A) + "ai.onnx.ml".toByteArray() + byteArrayOf(0x10, 0x05)

        val opsets = ModelCheck.parseOpsets(data)

        assertTrue(opsets.any { it.first == "ai.onnx.ml" && it.second == 5 })
    }

    @Test
    fun mlOpsetFourPasses() {

        val data = byteArrayOf(0x42, 0x0E, 0x0A, 0x0A) + "ai.onnx.ml".toByteArray() + byteArrayOf(0x10, 0x04)

        val opsets = ModelCheck.parseOpsets(data)

        assertTrue(opsets.any { it.first == "ai.onnx.ml" && it.second == 4 })
        assertTrue("нет запретного домена", opsets.none { it.first == "ai.onnx.ml" && it.second > 4 })
    }

    @Test
    fun metadataKeysAreRead() {

        // MetadataProto: 0x72 len, внутри EntryProto 0x0A len key 0x12 len value.
        val key = "vocab_size".toByteArray()
        val value = "1025".toByteArray()
        val entry = byteArrayOf(0x0A, key.size.toByte()) + key + byteArrayOf(0x12, value.size.toByte()) + value
        val data = byteArrayOf(0x72, entry.size.toByte()) + entry

        assertTrue(ModelCheck.parseKeys(data).contains("vocab_size"))
    }

    @Test
    fun logLineShowsNemoBranch() {

        val line = GigaModel.logLine(File("/data/user/0/app/files/models/gigaam"))

        assertTrue(line.contains("ветка=nemo"))
        assertTrue(line.contains("hotwords выключены"))
    }
}