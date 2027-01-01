package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Сводка состояния моделей для экрана настроек (01.01.27).
// Требование владельца: видно, что скачано, что включено и что не прошло проверку.
class ModelStatusTest {

    private fun item(
        ready: ModelStatus.Ready,
        active: Boolean = false,
        sizeMb: Long = 0,
        title: String = "t-one"
    ) = ModelStatus.Item(
        dir = "t-one",
        title = title,
        kind = "streaming",
        ready = ready,
        sizeMb = sizeMb,
        active = active
    )

    @Test
    fun readyAndActive() {
        val line = ModelStatus.line(item(ModelStatus.Ready.READY, active = true, sizeMb = 137))

        assertTrue(line.contains("готова"))
        assertTrue(line.contains("включена"))
        assertEquals("Включена", ModelStatus.action(item(ModelStatus.Ready.READY, active = true)))
    }

    @Test
    fun missingSaysNotDownloaded() {
        val line = ModelStatus.line(item(ModelStatus.Ready.MISSING))

        assertTrue(line.contains("не скачана"))
        assertEquals("Скачать", ModelStatus.action(item(ModelStatus.Ready.MISSING)))
    }

    @Test
    fun brokenCarriesReason() {

        val line = ModelStatus.line(
            item(ModelStatus.Ready.BROKEN, sizeMb = 144),
            "opset ai.onnx.ml = 5 > 4"
        )

        assertTrue(line.contains("не прошли проверку"))
        assertTrue("причина видна на экране: $line", line.contains("ai.onnx.ml"))
        assertEquals("Скачать заново", ModelStatus.action(item(ModelStatus.Ready.BROKEN)))
    }

    @Test
    fun readyButNotActiveCanBeSwitchedOn() {

        assertEquals("Включить", ModelStatus.action(item(ModelStatus.Ready.READY)))
    }
}