package com.bratai.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Логика главного экрана после редизайна: альфа оверлея, цвета ободка,
// префиксы ленты, роутинг настроек. Отрисовка проверяется на устройстве.
class MainUiLogicTest {

    @Test
    fun overlayAlphaIsSolidBelow75Percent() {

        // Диалог занимает верхнюю половину: плотно почти до самого верха.
        assertEquals(1f, OverlayAlpha.alpha(0f))
        assertEquals(1f, OverlayAlpha.alpha(0.50f))
        assertEquals(1f, OverlayAlpha.alpha(0.75f))
    }

    @Test
    fun overlayAlphaFadesFrom75To95() {

        val mid = OverlayAlpha.alpha(0.85f)

        assertTrue(mid > 0.3f && mid < 0.7f)

        assertTrue(OverlayAlpha.alpha(0.76f) > OverlayAlpha.alpha(0.85f))
        assertTrue(OverlayAlpha.alpha(0.85f) > OverlayAlpha.alpha(0.94f))
    }

    @Test
    fun overlayAlphaIsZeroAbove95Percent() {

        assertEquals(0f, OverlayAlpha.alpha(0.95f))
        assertEquals(0f, OverlayAlpha.alpha(1f))
    }

    @Test
    fun linesAbove95PercentAreNotDrawn() {

        assertFalse(OverlayAlpha.visible(0.95f))
        assertTrue(OverlayAlpha.visible(0.50f))
        assertTrue(OverlayAlpha.visible(0.94f))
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
