package com.bratai.assistant.matching

import com.bratai.assistant.matching.PhoneticMatcher.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Фонетика: ключ, идемпотентность, пороги 0.75 (приложения) и 0.85 (фразы).
class PhoneticMatcherTest {

    private val apps = listOf(
        AppEntry("YouTube", "com.google.android.youtube", "YouTube"),
        AppEntry("Telegram", "org.telegram.messenger", "Telegram"),
        AppEntry("Ozon", "ru.ozon.app.android", "Ozon"),
        AppEntry("WhatsApp", "com.whatsapp", "WhatsApp"),
        AppEntry("MAX", "ru.oneme.app", "MAX"),
        AppEntry("Максидом", "ru.maxidom.app", "Maxidom"),
        AppEntry("ВКонтакте", "com.vkontakte.android", "VK"),
        AppEntry("Фонарик", "ru.example.flashapp", "Flashlight")
    )

    @Test
    fun keysAreIdempotent() {

        listOf("ютуб", "телегам", "азон", "вотсап", "фонарь включи", "который час", "YouTube", "Whatsup")
            .forEach { text ->
                val key = PhoneticMatcher.toPhoneticKey(text)
                assertEquals("ключ не идемпотентен: $text → $key", key, PhoneticMatcher.toPhoneticKey(key))
            }
    }

    @Test
    fun youtubeKeyMatchesAcrossScripts() {

        val spoken = PhoneticMatcher.toPhoneticKey("ютуб")
        val latin = PhoneticMatcher.toPhoneticKey("youtube")

        assertTrue(
            "ютуб=$spoken youtube=$latin должны сходиться на пороге 0.75",
            PhoneticMatcher.similarity(spoken, latin) >= PhoneticMatcher.APP_THRESHOLD
        )
        assertEquals(
            "ютуб и ютьюб — один ключ",
            spoken,
            PhoneticMatcher.toPhoneticKey("ютьюб")
        )
    }

    @Test
    fun youtyubFindsYouTube() {

        val match = PhoneticMatcher.matchApp("ютьюб", apps)
        assertNotNull("«ютьюб» должен найтись", match)
        assertEquals("com.google.android.youtube", match!!.packageName)
    }

    @Test
    fun telegamFindsTelegram() {

        val match = PhoneticMatcher.matchApp("телегам", apps)
        assertNotNull(match)
        assertEquals("org.telegram.messenger", match!!.packageName)
    }

    @Test
    fun azonFindsOzon() {

        val match = PhoneticMatcher.matchApp("азон", apps)
        assertNotNull("«азон» должен находить Ozon", match)
        assertEquals("ru.ozon.app.android", match!!.packageName)
    }

    @Test
    fun votsapFindsWhatsApp() {

        val match = PhoneticMatcher.matchApp("вотсап", apps)
        assertNotNull(match)
        assertEquals("com.whatsapp", match!!.packageName)
    }

    @Test
    fun maxDoesNotFindMaxidom() {

        val match = PhoneticMatcher.matchApp("макс", apps)

        assertTrue(
            "«макс» не должен уходить в Максидом: ${match?.packageName}",
            match == null || match.packageName == "ru.oneme.app"
        )
    }

    @Test
    fun photoapparatMatchedByPhraseThreshold() {

        val variants = listOf("фотоаппарат")

        assertEquals(
            "фотоапарат",
            variants.firstOrNull { PhoneticMatcher.similarity(
                PhoneticMatcher.toPhoneticKey("фотоапарат"),
                PhoneticMatcher.toPhoneticKey(it)
            ) >= PhoneticMatcher.PHRASE_THRESHOLD }?.let { "фотоапарат" }
        )

        assertEquals(
            "фотоаппарат",
            PhoneticMatcher.matchPhrase("фотоапарат", variants)
        )
    }

    @Test
    fun musicIsNotCartoons() {

        assertNull(
            "«включи музыку» не должно склеиваться с «включи мультики»",
            PhoneticMatcher.matchPhrase("включи музыку", listOf("включи мультики"))
        )

        assertEquals(
            "включи музыку",
            PhoneticMatcher.matchPhrase("включи музыку", listOf("включи музыку"))
        )
    }

    @Test
    fun fonarFindsFlashlightPhrase() {

        val variants = listOf("фонарик включи", "фонарик давай")

        assertEquals(
            "фонарик включи",
            PhoneticMatcher.matchPhrase("фонарь включи", variants)
        )
    }

    @Test
    fun shortNamesNeedPrefix() {

        // «макс» — 4 буквы, но ключ совпадает с MAX полностью.
        assertEquals(
            "ru.oneme.app",
            PhoneticMatcher.matchApp("макс", apps)?.packageName
        )

        // «ок» (2 буквы) не должен цеплять всё подряд.
        val okApps = apps + AppEntry("ОК", "ru.ok.android", "OK")
        val match = PhoneticMatcher.matchApp("ок", okApps)
        assertTrue(match == null || match.packageName == "ru.ok.android")
    }

    @Test
    fun reductionFollowsSpeech() {

        // о→а, и→е, оглушение з→с: «озон» и «азон» дают одинаковый ключ.
        assertEquals(
            PhoneticMatcher.toPhoneticKey("озон"),
            PhoneticMatcher.toPhoneticKey("азон")
        )
    }

    @Test
    fun similarityIsBounded() {

        assertEquals(1.0, PhoneticMatcher.similarity("абв", "абв"), 0.0001)
        assertEquals(0.0, PhoneticMatcher.similarity("", "абв"), 0.0001)

        val score = PhoneticMatcher.similarity("телеграм", "телегам")
        assertTrue("близость должна быть высокой: $score", score > 0.85)
        assertFalse(PhoneticMatcher.similarity("музыку", "мультики") >= PhoneticMatcher.PHRASE_THRESHOLD)
    }
}