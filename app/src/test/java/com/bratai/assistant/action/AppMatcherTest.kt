package com.bratai.assistant.action

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Тесты универсального лаунчера: транслитерация, синонимы,
// сопоставление с установленными приложениями.
class AppMatcherTest {

    private val apps = listOf(
        "MAX" to "ru.oneme.app",
        "YouTube" to "com.google.android.youtube",
        "Avito" to "ru.avito.android",
        "ВКонтакте" to "com.vkontakte.android",
        "WhatsApp" to "com.whatsapp",
        "Telegram" to "org.telegram.messenger",
        "Spotify" to "com.spotify.music",
        "Часы" to "com.android.deskclock",
        "Настройки" to "com.android.settings",
        "Три строки" to "ru.example.threelines"
    )

    @Test
    fun findsMaxBySpokenName() {

        val match = AppMatcher.bestMatch("макс", apps)

        assertEquals("ru.oneme.app", match?.second)
    }

    @Test
    fun findsYoutube() {

        assertEquals(
            "com.google.android.youtube",
            AppMatcher.bestMatch("ютуб", apps)?.second
        )

        assertEquals(
            "com.google.android.youtube",
            AppMatcher.bestMatch("youtube", apps)?.second
        )
    }

    @Test
    fun findsAvitoCaseInsensitive() {

        assertEquals(
            "ru.avito.android",
            AppMatcher.bestMatch("авито", apps)?.second
        )
    }

    @Test
    fun findsRussianLabelApps() {

        assertEquals(
            "com.android.settings",
            AppMatcher.bestMatch("настройки", apps)?.second
        )

        assertEquals(
            "com.android.deskclock",
            AppMatcher.bestMatch("часы", apps)?.second
        )

        assertEquals(
            "com.vkontakte.android",
            AppMatcher.bestMatch("вконтакте", apps)?.second
        )
    }

    @Test
    fun partialQueryStillMatches() {

        assertEquals(
            "org.telegram.messenger",
            AppMatcher.bestMatch("телеграм", apps)?.second
        )
    }

    @Test
    fun unknownAppReturnsNull() {

        assertNull(AppMatcher.bestMatch("квадрат", apps))
    }

    @Test
    fun fuzzyToleratesRecognitionNoise() {

        // Распознавание могло услышать «максс» или «макс».
        assertTrue(AppMatcher.score("максс", "MAX", "ru.oneme.app") >= 45)
    }

    @Test
    fun normalizationTransliterates() {

        assertEquals("max", AppMatcher.normalize("макс"))
        assertTrue(AppMatcher.normalize("макс").startsWith("ma"))
        assertEquals("youtube", AppMatcher.normalize("ютуб"))
    }

    @Test
    fun multicharWordsAreNotSwallowed() {

        // «Три строки» не должно находиться по «тр».
        assertNull(AppMatcher.bestMatch("тр", apps))
    }
}
