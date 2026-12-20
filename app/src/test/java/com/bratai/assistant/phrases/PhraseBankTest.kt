package com.bratai.assistant.phrases

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Банк реплик: покрытие, матчинг, случайность в пределах вариантов.
class PhraseBankTest {

    @Test
    fun bankIsBig() {
        assertTrue(PhraseBank.size() >= 150)
    }

    @Test
    fun greetingMatches() {

        val answer = PhraseBank.respond("Привет")

        assertTrue(answer != null)
        assertTrue(
            answer in listOf(
                "Здорово. Что делаем?",
                "Привет. Слушаю.",
                "Здорово, брат. Чем помочь?"
            )
        )
    }

    @Test
    fun slangMatches() {

        assertTrue(PhraseBank.respond("чё как") != null)
        assertTrue(PhraseBank.respond("Ну чё") != null)
        assertTrue(PhraseBank.respond("Молодец, братан") != null)
    }

    @Test
    fun wakePrefixStripped() {

        assertTrue(PhraseBank.respond("брат, привет") != null)
    }

    @Test
    fun punctuationIgnored() {

        // Случайность: ответ может отличаться, но оба — из вариантов записи.
        val a = PhraseBank.respond("спасибо")
        val b = PhraseBank.respond("Спасибо!")

        assertTrue(a != null && b != null)

        val entry = PhrasesBank.entries.first {
            it.triggers.contains("спасибо")
        }

        assertTrue(a in entry.answers)
        assertTrue(b in entry.answers)
    }

    @Test
    fun knownBankPhrasesAnswer() {

        // «открой телеграм» есть в банке, но в рантайме банк вызывается
        // только после разбора команд — реальные команды выигрывают.
        assertTrue(PhraseBank.respond("открой телеграм") != null)
    }

    @Test
    fun unknownPhraseReturnsNull() {

        assertNull(PhraseBank.respond("посчитай квадратный корень из семнадцати"))
    }

    @Test
    fun answersNeverContainEllipsis() {

        PhrasesBank.entries.forEach { entry ->
            entry.answers.forEach { answer ->
                assertTrue(!answer.contains("…"))
            }
        }
    }
}
