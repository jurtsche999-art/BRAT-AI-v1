package com.bratai.assistant.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Q/A-память: занесение, варианты, удаление, замена. Фейковое хранилище.
class QaMemoryTest {

    private class FakeQaStorage : QaStorage {

        var data: String? = null

        override fun read(): String? = data

        override fun write(json: String) {
            data = json
        }
    }

    private fun memory(): QaMemory = QaMemory(FakeQaStorage())

    @Test
    fun addAndFind() {

        val memory = memory()

        val result = memory.add("кто ты", listOf("я Артём"), "фраза")

        assertTrue(result is QaMemory.QaResult.Added)

        val found = memory.findByQuestion("Кто ты?")

        assertNotNull(found)
        assertEquals("я Артём", found?.answers?.first())
        assertEquals("фраза", found?.source)
    }

    @Test
    fun normalizationMatchesForms() {

        val memory = memory()

        memory.add("кто ты", listOf("я Артём"), "фраза")

        assertNotNull(memory.findByQuestion("брат ну кто ты"))
        assertNotNull(memory.findByQuestion("кто  ты"))
    }

    @Test
    fun duplicateReturnsExists() {

        val memory = memory()

        memory.add("кто ты", listOf("первый"), "фраза")

        val second = memory.add("кто ты", listOf("второй"), "фраза")

        assertTrue(second is QaMemory.QaResult.Exists)
        assertEquals(1, memory.size())
    }

    @Test
    fun randomAnswerVaries() {

        val memory = memory()

        val added = memory.add("кто ты", listOf("раз", "два", "три"), "фраза")

        val fact = (added as QaMemory.QaResult.Added).fact

        val answers = (1..30).map { memory.randomAnswer(fact) }.toSet()

        assertTrue(answers.size > 1)
    }

    @Test
    fun replaceAndAddVariant() {

        val memory = memory()

        val added = memory.add("кто ты", listOf("первый"), "фраза") as QaMemory.QaResult.Added

        memory.replace(added.fact.id, listOf("новый"), "правка")

        assertEquals("новый", memory.findByQuestion("кто ты")?.answers?.first())

        memory.addVariant(added.fact.id, "ещё", "правка")

        assertEquals(2, memory.findByQuestion("кто ты")?.answers?.size)

        // Три — максимум.
        memory.addVariant(added.fact.id, "и ещё", "правка")
        memory.addVariant(added.fact.id, "четвёртый", "правка")

        assertEquals(3, memory.findByQuestion("кто ты")?.answers?.size)
    }

    @Test
    fun deleteByQuestion() {

        val memory = memory()

        memory.add("кто ты", listOf("я Артём"), "фраза")

        assertTrue(memory.deleteByQuestion("кто ты"))
        assertNull(memory.findByQuestion("кто ты"))
    }

    @Test
    fun parserDashForm() {

        val command = QaEntryParser.parse(
            "запомни на вопрос что ты делаешь — страдаю фигнёй"
        )

        assertTrue(command is QaEntryParser.Command.Add)
        assertEquals("что ты делаешь", (command as QaEntryParser.Command.Add).question)
        assertEquals("страдаю фигнёй", command.answer)
    }

    @Test
    fun parserReplyForm() {

        val command = QaEntryParser.parse(
            "запомни: на \"кто ты\" отвечай \"я Артём\""
        )

        assertTrue(command is QaEntryParser.Command.Add)
        assertEquals("кто ты", (command as QaEntryParser.Command.Add).question)
        assertEquals("я Артём", command.answer)
    }

    @Test
    fun parserDeleteForm() {

        val command = QaEntryParser.parse(
            "забудь, что на кто ты я отвечал"
        )

        assertTrue(command is QaEntryParser.Command.Delete)
        assertEquals("кто ты", (command as QaEntryParser.Command.Delete).question)
    }

    @Test
    fun parserIgnoresRegularPhrases() {

        assertNull(QaEntryParser.parse("запомни, что мой автомобиль Volvo"))
        assertNull(QaEntryParser.parse("открой ютуб"))
    }

    @Test
    fun persistenceAcrossInstances() {

        val storage = FakeQaStorage()

        val first = QaMemory(storage)
        first.add("кто ты", listOf("я Артём"), "фраза")

        val second = QaMemory(storage)

        assertNotNull(second.findByQuestion("кто ты"))
        assertEquals(1, second.size())
    }
}