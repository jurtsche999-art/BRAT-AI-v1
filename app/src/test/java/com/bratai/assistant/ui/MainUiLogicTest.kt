package com.bratai.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Логика главного экрана после редизайна: альфа оверлея, цвета ободка,
// префиксы ленты, роутинг настроек. Отрисовка проверяется на устройстве.
class MainUiLogicTest {

    @Test
    fun overlayAlphaIsSolidBelow33Percent() {

        assertEquals(1f, OverlayAlpha.alpha(0f))
        assertEquals(1f, OverlayAlpha.alpha(0.20f))
        assertEquals(1f, OverlayAlpha.alpha(0.33f))
        assertEquals(1f, OverlayAlpha.alpha(0.10f))
    }

    @Test
    fun overlayAlphaFadesFrom33To45() {

        // Задание 02.01.27: затухание начинается выше — с 45 % (было 50 %).
        val mid = OverlayAlpha.alpha(0.39f)

        assertTrue("в середине затухания полупрозрачно: $mid", mid > 0.3f && mid < 0.7f)

        // монотонно убывает
        assertTrue(OverlayAlpha.alpha(0.34f) > OverlayAlpha.alpha(0.39f))
        assertTrue(OverlayAlpha.alpha(0.39f) > OverlayAlpha.alpha(0.44f))
    }

    @Test
    fun overlayAlphaIsZeroAbove45Percent() {

        assertEquals(0f, OverlayAlpha.alpha(0.45f))
        assertEquals(0f, OverlayAlpha.alpha(0.50f))
        assertEquals(0f, OverlayAlpha.alpha(0.70f))
        assertEquals(0f, OverlayAlpha.alpha(1f))
    }

    @Test
    fun linesAbove45PercentAreNotDrawn() {

        assertFalse(OverlayAlpha.visible(0.45f))
        assertFalse(OverlayAlpha.visible(0.90f))
        assertTrue(OverlayAlpha.visible(0.33f))
        assertTrue(OverlayAlpha.visible(0.44f))
    }

    @Test
    fun ringColorsMatchStates() {

        assertEquals(0xFFA3B0BD.toInt(), RingPalette.color(OrbState.IDLE))
        assertEquals(0xFF2E6F8E.toInt(), RingPalette.color(OrbState.LISTENING))
        assertEquals(0xFF4B6CA8.toInt(), RingPalette.color(OrbState.THINKING))
        assertEquals(0xFF2C8C8C.toInt(), RingPalette.color(OrbState.SPEAKING))
        assertEquals(0xFFB45B57.toInt(), RingPalette.color(OrbState.ERROR))
    }

    @Test
    fun chatPrefixes() {

        assertEquals("ты", ChatPrefix.forLine(true))
        assertEquals("брат", ChatPrefix.forLine(false))
    }

    @Test
    fun routesForSettingsAndDiagnostics() {

        assertEquals("MemoryScreen", MainRoutes.target("memory"))
        assertEquals("UnderstandingLogScreen", MainRoutes.target("journal"))
        assertEquals("NotificationsScreen", MainRoutes.target("events"))
        assertEquals("UnderstandingCheckScreen", MainRoutes.target("check"))
        assertEquals("SettingsScreen", MainRoutes.target("settings"))
        assertEquals("SettingsScreen", MainRoutes.target("offline"))
    }
}
