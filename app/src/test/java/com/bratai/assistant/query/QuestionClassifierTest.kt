package com.bratai.assistant.query

import org.junit.Assert.assertEquals
import org.junit.Test

class QuestionClassifierTest {

    init {
        QuestionClassifier.commandVerbs = listOf(
            "открой", "включи", "поставь", "запомни", "напомни", "покажи", "громче", "тише"
        )
        QuestionClassifier.commandNouns = listOf(
            "зарядку", "заряд", "зарядки", "время", "будильник", "громкость", "музыку"
        )
        QuestionClassifier.questionWords = listOf(
            "кто", "что", "сколько", "какой", "какая", "где", "почему", "когда", "как"
        )
    }

    @Test
    fun actionBeatsFactual() {

        assertEquals(
            QuestionClassifier.Type.ACTION,
            QuestionClassifier.analyze("сколько у меня зарядки")
        )
    }

    @Test
    fun factualQuestion() {

        assertEquals(
            QuestionClassifier.Type.FACTUAL,
            QuestionClassifier.analyze("кто президент франции")
        )

        assertEquals(
            QuestionClassifier.Type.FACTUAL,
            QuestionClassifier.analyze("какая погода")
        )
    }

    @Test
    fun commandPhrase() {

        assertEquals(
            QuestionClassifier.Type.ACTION,
            QuestionClassifier.analyze("открой ютуб")
        )
    }

    @Test
    fun unknownPhrase() {

        assertEquals(
            QuestionClassifier.Type.UNKNOWN,
            QuestionClassifier.analyze("спрыгни с крыши")
        )
    }

    @Test
    fun emptyIsUnknown() {

        assertEquals(QuestionClassifier.Type.UNKNOWN, QuestionClassifier.analyze("   "))
    }
}