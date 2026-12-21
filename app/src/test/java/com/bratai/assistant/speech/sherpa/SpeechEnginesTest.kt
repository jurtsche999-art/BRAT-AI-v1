package com.bratai.assistant.speech.sherpa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

// Общий движок: второй экземпляр невозможен — фабрика вызывается один раз,
// release() отдаёт объект на уничтожение только один раз, после него — новый.
class SpeechEnginesTest {

    @Test
    fun repeatedGetReturnsSameInstance() {

        var created = 0
        val released = ArrayList<Any>()
        val shared = SharedEngine<Any> { released.add(it) }

        val first = shared.get { created++; Any() }
        val second = shared.get { created++; Any() }

        assertSame("второй get должен вернуть тот же объект", first, second)
        assertEquals("фабрика вызывается один раз", 1, created)
        assertTrue(shared.isCreated)
        assertTrue("до release ничего не освобождается", released.isEmpty())
    }

    @Test
    fun releaseDestroysOnceAndNextGetCreatesNew() {

        val created = AtomicInteger()
        val released = ArrayList<Any>()
        val shared = SharedEngine<Any> { released.add(it) }

        val first = shared.get { created.incrementAndGet(); Any() }
        shared.release()
        shared.release()

        assertEquals("destroy вызывается один раз", 1, released.size)
        assertSame(first, released.first())
        assertFalse(shared.isCreated)

        val second = shared.get { created.incrementAndGet(); Any() }

        assertNotSame(first, second)
        assertEquals(2, created.get())
    }

    @Test
    fun concurrentGetCreatesOneInstance() {

        val created = AtomicInteger()
        val shared = SharedEngine<Any> { }
        val start = CountDownLatch(1)
        val done = CountDownLatch(8)
        val results = java.util.Collections.synchronizedList(ArrayList<Any>())

        repeat(8) {
            Thread {
                start.await()
                results.add(shared.get { created.incrementAndGet(); Any() })
                done.countDown()
            }.start()
        }

        start.countDown()
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))

        assertEquals("одна фабрика на все потоки", 1, created.get())
        val first = results.first()
        results.forEach { assertSame(first, it) }
    }
}
