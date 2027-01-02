package com.bratai.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Читаемость ленты поверх обоев (задание 02.01.27).
class OverlayReadabilityTest {

    @Test
    fun fadeStartsHigherThanBefore() {

        // Было 0.50 — нижние строки успевали «растаять». Теперь 0.45.
        assertEquals(0.45f, OverlayAlpha.FADE_END, 0.0001f)
        assertEquals(0.33f, OverlayAlpha.FADE_START, 0.0001f)
    }

    @Test
    fun bubbleIsAlmostOpaque() {

        assertTrue("подложка пузыря должна быть плотной: ${OverlayAlpha.BUBBLE_ALPHA}",
            OverlayAlpha.BUBBLE_ALPHA >= 0.98f)
    }

    @Test
    fun bubbleHasShadow() {

        assertTrue("тень отделяет пузырь от иконок", OverlayAlpha.BUBBLE_SHADOW_DP in 2f..4f)
    }

    @Test
    fun lowerPartOfScreenIsFullyOpaque() {

        // У самой нижней строки (yNorm ~0) альфа полная.
        assertEquals(1f, OverlayAlpha.alpha(0f), 0.0001f)

        // Между 0.33 и 0.45 — плавное затухание.
        val mid = OverlayAlpha.alpha(0.39f)
        assertTrue("в середине затухания полупрозрачно: $mid", mid in 0.1f..0.9f)
    }

    @Test
    fun textFadesOnlyNearTop() {

        assertEquals("внизу текст полный", 1f, OverlayAlpha.textAlpha(0.30f), 0.0001f)
        assertEquals("до 55 % полный", 1f, OverlayAlpha.textAlpha(0.55f), 0.0001f)
        // 55→80 %: линейно от 1.0 до 0.5, значит на 70 % — 1 - (0.15/0.25)*0.5 = 0.7
        assertEquals("на 70 % слабее", 0.7f, OverlayAlpha.textAlpha(0.70f), 0.05f)
        assertTrue("но не исчезает", OverlayAlpha.textAlpha(0.95f) >= 0.4f)
    }

    @Test
    fun aboveFadeIsHidden() {

        assertFalse(OverlayAlpha.visible(0.46f))
        assertTrue(OverlayAlpha.visible(0.44f))
    }
}