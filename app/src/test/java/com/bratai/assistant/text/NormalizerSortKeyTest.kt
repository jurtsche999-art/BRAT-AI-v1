package com.bratai.assistant.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Ключ без учёта порядка слов и синонимы-сленг.
class NormalizerSortKeyTest {

    @Test
    fun sortKeyIgnoresWordOrder() {

        assertEquals(
            Normalizer.sortKey("сколько время"),
            Normalizer.sortKey("время сколько")
        )

        assertEquals(
            Normalizer.sortKey("который час"),
            Normalizer.sortKey("час который")
        )
    }

    @Test
    fun sortKeyStripsFillersAndActivator() {

        assertEquals(
            Normalizer.sortKey("сколько время"),
            Normalizer.sortKey(" брат ну сколько время, пожалуйста ")
        )
    }

    @Test
    fun differentVerbsDoNotCollapse() {

        assertNotEquals(
            Normalizer.sortKey("включи музыку"),
            Normalizer.sortKey("выключи музыку")
        )

        assertTrue(!Normalizer.sameWords("включи музыку", "выключи музыку"))
    }

    @Test
    fun differentAppsDoNotCollapse() {

        assertTrue(!Normalizer.sameWords("открой телеграм", "открой вк"))
    }

    @Test
    fun samePhraseWordsMatch() {

        assertTrue(Normalizer.sameWords("сколько время", "время сколько"))
    }

    @Test
    fun synonymsApplied() {

        assertEquals("фонарик", Normalizer.normalize("фонарь"))
        assertEquals("телеграм", Normalizer.normalize("телега"))
        assertEquals("ютуб", Normalizer.normalize("юпуб"))
        assertEquals("фонарик включи", Normalizer.normalize("фонарь включи"))
    }

    @Test
    fun synonymsIdempotent() {

        assertEquals("фонарик", Normalizer.normalize("фонарик"))
        assertEquals(
            Normalizer.normalize("фонарь включи"),
            Normalizer.normalize(Normalizer.normalize("фонарь включи"))
        )
    }

    @Test
    fun unknownWordsUntouched() {

        assertEquals("открой браузер", Normalizer.normalize("открой браузер"))
    }
}