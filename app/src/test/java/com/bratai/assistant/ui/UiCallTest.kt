package com.bratai.assistant.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Правило «экран жив»: после onDestroy (или isFinishing) ни один колбэк
// не доходит до View — это и была гонка с уничтоженным окном (hwui).
// Activity в JVM-тестах не инстанциируется (стабы кидают «Stub!»),
// поэтому проверяется чистая часть правила по флагам и реестру экранов.
class UiCallTest {

    @Test
    fun finishingScreenIsNotAlive() {

        assertFalse("экран закрывается — колбэки не принимаем", UiCall.alive(true, false, Any()))
    }

    @Test
    fun destroyedFlagClosesScreen() {

        assertFalse(UiCall.alive(false, true, Any()))
    }

    @Test
    fun liveScreenPasses() {

        assertTrue(UiCall.alive(false, false, Any()))
    }

    @Test
    fun markDestroyedClosesScreenForever() {

        val screen = Any()

        assertTrue("до onDestroy экран живой", UiCall.alive(false, false, screen))

        UiCall.markDestroyedKey(screen)

        assertFalse("после onDestroy — мёртвый", UiCall.alive(false, false, screen))
        assertTrue("чужая Activity не затронута", UiCall.alive(false, false, Any()))
    }
}