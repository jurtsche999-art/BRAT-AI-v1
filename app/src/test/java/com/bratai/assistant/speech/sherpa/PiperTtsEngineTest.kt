package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Очередь озвучки (Piper-часть без нативного движка и AudioTrack):
// границы очереди, stop(), isReady() до инициализации.
class PiperTtsEngineTest {

    // Фейковое «аудио»: пишет, что произнесено, и умеет тормозить.
    private class FakeSpeaker(
        var ready: Boolean = true,
        private val delayMs: Long = 0L
    ) : TtsSpeaker {

        val spoken = ArrayList<String>()

        var stops = 0

        override fun isReady(): Boolean = ready

        override fun speakNow(text: String) {
            if (delayMs > 0) Thread.sleep(delayMs)
            synchronized(spoken) { spoken.add(text) }
        }

        override fun stopNow() {
            stops++
        }
    }

    @Test
    fun notReadyBeforeInit() {

        val speaker = FakeSpeaker(ready = false)
        val queue = TtsQueue(speaker)

        assertFalse("до инициализации голос не готов", queue.isReady())
    }

    @Test
    fun speaksQueuedPhrasesInOrder() {

        val speaker = FakeSpeaker()
        val queue = TtsQueue(speaker)

        queue.speak("раз", queueAdd = true)
        queue.speak("два", queueAdd = true)
        queue.speak("три", queueAdd = true)

        assertTrue(queue.awaitIdle(2000))
        Thread.sleep(60)

        assertEquals(listOf("раз", "два", "три"), speaker.spoken)
        assertEquals(0, queue.pendingCount)
    }

    @Test
    fun queueIsBounded() {

        // Медленный голос: первая реплика «звучит» долго, пока копятся остальные.
        val speaker = FakeSpeaker(delayMs = 150)
        val queue = TtsQueue(speaker, maxPending = 3)

        queue.speak("первая", queueAdd = false)

        // Пока первая в работе, кладём ещё 6 — в очереди должно остаться не больше 3.
        for (i in 1..6) {
            queue.speak("реплика $i", queueAdd = true)
        }

        assertTrue("очередь не должна расти бесконечно", queue.pendingCount <= 3)

        queue.stop()
        assertTrue(queue.awaitIdle(2000))
    }

    @Test
    fun stopClearsQueueAndSpeaksNothingMore() {

        val speaker = FakeSpeaker(delayMs = 60)
        val queue = TtsQueue(speaker)

        queue.speak("раз", queueAdd = false)
        queue.speak("два", queueAdd = true)
        queue.speak("три", queueAdd = true)

        queue.stop()

        assertEquals(0, queue.pendingCount)
        assertTrue(queue.awaitIdle(2000))

        Thread.sleep(200)

        assertFalse("после stop() реплики не должны произноситься", speaker.spoken.contains("три"))
        assertTrue(speaker.stops > 0)
    }

    @Test
    fun replaceModeDropsPreviousQueue() {

        val speaker = FakeSpeaker(delayMs = 60)
        val queue = TtsQueue(speaker)

        queue.speak("старая", queueAdd = false)
        queue.speak("старая вторая", queueAdd = true)

        // Новая реплика без queueAdd заменяет очередь.
        queue.speak("новая", queueAdd = false)

        assertTrue(queue.awaitIdle(3000))
        Thread.sleep(150)

        assertFalse(speaker.spoken.contains("старая вторая"))
        assertTrue(speaker.spoken.contains("новая"))
    }

    @Test
    fun blankTextIsIgnored() {

        val speaker = FakeSpeaker()
        val queue = TtsQueue(speaker)

        queue.speak("   ", queueAdd = true)

        assertEquals(0, queue.pendingCount)
        Thread.sleep(50)
        assertTrue(speaker.spoken.isEmpty())
    }

    @Test
    fun voicesFileIsValid() {

        val candidates = listOf(
            File("src/main/assets/piper_voices.json"),
            File("app/src/main/assets/piper_voices.json")
        )

        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("piper_voices.json не найден", file)

        val voices = VoiceRepository.parseVoices(file!!.readText())

        assertEquals(listOf("dmitri", "irina", "ruslan", "denis"), voices.map { it.id })

        val dmitri = voices.first { it.id == "dmitri" }
        assertTrue("dmitri должен быть в APK", dmitri.bundled)
        assertTrue(dmitri.sizeBytes > 70_000_000L)

        val others = voices.filter { !it.bundled }
        assertEquals(3, others.size)
        others.forEach { voice ->
            assertTrue(
                "у ${voice.id} должна быть ссылка на модель",
                voice.modelUrl.startsWith("https://huggingface.co/")
            )
            assertTrue(voice.modelUrl.endsWith("ru_RU-${voice.id}-medium.onnx"))
            assertTrue(voice.tokensUrl.endsWith("/tokens.txt"))
            assertTrue(voice.sizeBytes > 60_000_000L)
        }
    }
}