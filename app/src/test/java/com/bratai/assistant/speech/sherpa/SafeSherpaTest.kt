package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Выбор варианта распознавателя: с hotwords / без (01.01.27).
// Причина появления — падение в нативном коде при getResult (hotwords не в BPE).
class SafeSherpaTest {

    @Test
    fun defaultIsHotwords() {

        assertEquals(SafeSherpa.VARIANT_HOTWORDS, SafeSherpa.variant(null))
        assertEquals(SafeSherpa.VARIANT_HOTWORDS, SafeSherpa.variant(""))
        assertEquals(SafeSherpa.VARIANT_HOTWORDS, SafeSherpa.variant("неизвестно"))
    }

    @Test
    fun plainSticksAfterFailure() {

        assertEquals(SafeSherpa.VARIANT_PLAIN, SafeSherpa.variant(SafeSherpa.VARIANT_PLAIN))
    }

    @Test
    fun hotwordsFileSwitches() {

        val real = File("/tmp/real.txt")
        val empty = File("/tmp/empty.txt")

        assertEquals(real, SafeSherpa.hotwordsFor(SafeSherpa.VARIANT_HOTWORDS, real, empty))
        assertEquals("без hotwords — пустой файл", empty, SafeSherpa.hotwordsFor(SafeSherpa.VARIANT_PLAIN, real, empty))
    }

    @Test
    fun silenceIsOneAndHalfSecondAt16k() {

        val samples = SafeSherpa.silence()

        assertEquals(24000, samples.size)
        assertTrue(samples.all { it == 0.0f })
    }

    @Test
    fun tokensMissingDetected() {

        val dir = File(System.getProperty("java.io.tmpdir"), "safe-sherpa-test")
        dir.deleteRecursively()
        dir.mkdirs()

        assertTrue("пустая папка не годится", SafeSherpa.tokensMissing(dir))

        File(dir, "tokens.txt").writeText("<blk> 0\n")

        assertEquals(false, SafeSherpa.tokensMissing(dir))
        dir.deleteRecursively()
    }
}