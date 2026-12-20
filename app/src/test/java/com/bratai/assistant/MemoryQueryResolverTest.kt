package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Свободный поиск по памяти: вопрос по теме находит заметку.
class MemoryQueryResolverTest {

    @Test
    fun recallsNoteByKeyword() {

        val storage = FakeFactStorageHolder()
        val memory = LongTermMemory(storage)

        memory.remember(
            key = "note_у-меня-собака-бобик",
            label = "Заметка",
            value = "у меня собака Бобик",
            source = "запомни, что у меня собака Бобик"
        )

        val answer = MemoryQueryResolver.resolve(
            "какая у меня собака",
            memory,
            null
        )

        assertTrue(answer != null)
        assertTrue(answer!!.contains("Бобик"))
        assertTrue(!answer.contains("Я помню"))
        assertTrue(answer.startsWith("У тебя"))
    }

    @Test
    fun unknownTopicWithoutNotesStaysHonest() {

        val memory = LongTermMemory(FakeFactStorageHolder())

        val answer = MemoryQueryResolver.resolve(
            "какая у меня собака",
            memory,
            null
        )

        // Ничего в памяти — честный ответ (через прежние ветки).
        assertTrue(answer == null || !answer.contains("Я помню:"))
    }
}
