package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Лента диалога: максимум 50 в памяти, персистится последняя пара,
// пустые реплики не добавляются, перезапуск поднимает сохранённую пару.
class ChatFeedTest {

    private class MemoryStore : ChatFeed.Store {

        var saved: List<String> = emptyList()

        override fun load(): List<String> = saved

        override fun save(lines: List<String>) {
            saved = lines
        }
    }

    @Test
    fun addKeepsOrderAndMarksWho() {

        val feed = ChatFeed(MemoryStore())

        feed.add(true, "который час")
        feed.add(false, "Сейчас 14:07.")

        val lines = feed.lines()

        assertEquals(2, lines.size)
        assertEquals("который час", lines[0].text)
        assertTrue(lines[0].fromUser)
        assertEquals("Сейчас 14:07.", lines[1].text)
        assertFalse(lines[1].fromUser)
    }

    @Test
    fun blankLinesAreIgnored() {

        val feed = ChatFeed(MemoryStore())

        feed.add(true, "   ")
        feed.add(false, "\n")

        assertTrue(feed.isEmpty())
    }

    @Test
    fun multilineIsFlattenedForStorage() {

        val store = MemoryStore()
        val feed = ChatFeed(store)

        feed.add(false, "строка раз\nстрока два")

        assertTrue(!store.saved[0].contains('\n'))
        assertEquals("строка раз строка два", feed.lines()[0].text)
    }

    @Test
    fun capacityIsCapped() {

        val feed = ChatFeed(MemoryStore(), capacity = 5)

        repeat(10) { index -> feed.add(true, "фраза $index") }

        assertEquals(5, feed.lines(50).size)
        assertEquals("фраза 5", feed.lines(50).first().text)
    }

    @Test
    fun onlyLastPairIsPersisted() {

        val store = MemoryStore()
        val feed = ChatFeed(store)

        feed.add(true, "раз")
        feed.add(false, "два")
        feed.add(true, "три")

        assertEquals(2, store.saved.size)

        // Перезапуск: новые ленты читают сохранённую пару.
        val restored = ChatFeed(store)

        assertEquals("два", restored.lines()[0].text)
        assertEquals("три", restored.lines()[1].text)
    }

    @Test
    fun clearWipesMemoryAndStorage() {

        val store = MemoryStore()
        val feed = ChatFeed(store)

        feed.add(true, "раз")
        feed.clear()

        assertTrue(feed.isEmpty())
        assertTrue(ChatFeed(store).isEmpty())
    }

    @Test
    fun windowScrollsBackFromNewestReply() {

        val feed = ChatFeed(MemoryStore())

        repeat(15) { index -> feed.add(index % 2 == 0, "реплика $index") }

        // Свежие 3 — в конце.
        assertEquals(
            listOf("реплика 12", "реплика 13", "реплика 14"),
            feed.window(3, offset = 0).map { it.text }
        )

        // Прокрутка вверх на одну — уезжаем в историю.
        assertEquals(
            listOf("реплика 11", "реплика 12", "реплика 13"),
            feed.window(3, offset = 1).map { it.text }
        )

        // Десять видимых, сдвиг на 5.
        assertEquals(10, feed.window(10, offset = 5).size)

        // Дальше начала списка не уходим: окно упирается в первую реплику.
        assertEquals("реплика 0", feed.window(10, offset = 99).first().text)
        assertEquals("не листаем за пределы", 15, feed.size())
    }
}
