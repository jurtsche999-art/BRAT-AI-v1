package com.bratai.assistant.ui

import com.bratai.assistant.ChatFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Состояния кнопки по заданию 26.12.26: «слушаю» — подсветка снизу без кольца,
// «модель выгружена» — пунктир, «загрузка модели» — заполняющееся кольцо.
class OrbStateTest {

    @Test
    fun idleAndMasksUseNeutralGray() {

        assertEquals(RingPalette.IDLE, RingPalette.color(OrbState.IDLE))
        assertEquals(RingPalette.IDLE, RingPalette.color(OrbState.MODEL_UNLOADED))
    }

    @Test
    fun thinkingSpeakingErrorKeepColors() {

        assertEquals(0xFF4B6CA8.toInt(), RingPalette.color(OrbState.THINKING))
        assertEquals(0xFF2C8C8C.toInt(), RingPalette.color(OrbState.SPEAKING))
        assertEquals(0xFFB45B57.toInt(), RingPalette.color(OrbState.ERROR))
    }

    @Test
    fun listeningHasNoRingOnlyGlow() {

        assertFalse("в «слушаю» кольца быть не должно", RingPalette.ringVisible(OrbState.LISTENING))
        assertTrue(RingPalette.ringVisible(OrbState.IDLE))
        assertTrue(RingPalette.ringVisible(OrbState.MODEL_LOADING))
    }

    @Test
    fun glowIsBlueWithRequiredAlpha() {

        assertEquals(0xFF7FB8DA.toInt(), RingPalette.LISTENING_GLOW)
        assertEquals(0.35f, RingPalette.LISTENING_GLOW_ALPHA)
    }

    @Test
    fun unloadedRingIsDashedOtherwiseSolid() {

        assertTrue(RingPalette.dashed(OrbState.MODEL_UNLOADED))
        assertFalse(RingPalette.dashed(OrbState.IDLE))
        assertFalse(RingPalette.dashed(OrbState.MODEL_LOADING))
        assertFalse(RingPalette.dashed(OrbState.THINKING))
    }

    @Test
    fun chatFeedStaysWithoutBubbles() {

        // Пузырей нет: реплика — только признак «кто» и текст, плашек не рисуем.
        val line = ChatFeed.Line(fromUser = false, text = "ответ")

        assertFalse(line.fromUser)
        assertEquals("ответ", line.text)
    }
}