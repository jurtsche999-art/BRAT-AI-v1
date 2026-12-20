package com.bratai.assistant.text

import org.junit.Assert.assertEquals
import org.junit.Test

class StemmerTest {

    @Test
    fun nounsToOneStem() {
        assertEquals("собак", Stemmer.stem("собака"))
        assertEquals("собак", Stemmer.stem("собаку"))
        assertEquals("собак", Stemmer.stem("собаке"))
        assertEquals("собак", Stemmer.stem("собаки"))
    }

    @Test
    fun verbsToSameStem() {
        assertEquals(Stemmer.stem("открыть"), Stemmer.stem("открыл"))
        assertEquals(Stemmer.stem("сделать"), Stemmer.stem("сделал"))
        assertEquals(Stemmer.stem("помнить"), Stemmer.stem("помнил"))
    }

    @Test
    fun yoBecomesYe() {
        assertEquals(Stemmer.stem("еще"), Stemmer.stem("ещё"))
    }

    @Test
    fun shortWordsUnchanged() {
        assertEquals("кот", Stemmer.stem("кот"))
        assertEquals("дом", Stemmer.stem("дом"))
    }

    @Test
    fun phrasesToStems() {
        assertEquals(
            Stemmer.stemPhrase("какая у меня собака"),
            Stemmer.stemPhrase("какие у меня собаки")
        )
    }
}
