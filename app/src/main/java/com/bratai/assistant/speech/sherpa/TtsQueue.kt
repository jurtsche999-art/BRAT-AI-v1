package com.bratai.assistant.speech.sherpa

import com.bratai.assistant.speech.TtsEngine
import java.util.ArrayDeque
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

// Абстракция «как именно произносить»: на устройстве это Piper + AudioTrack,
// в тестах — фейк. Очередь от этого не зависит и тестируется на JVM.
interface TtsSpeaker {
    fun isReady(): Boolean
    // Блокирующая генерация и воспроизведение одной реплики.
    fun speakNow(text: String)
    fun stopNow()
}

// Очередь реплик с ограничением: она не растёт бесконечно, stop() её очищает.
// Работает в одном фоновом потоке, чтобы не блокировать UI.
class TtsQueue(
    private val speaker: TtsSpeaker,
    private val maxPending: Int = 4,
    private val onError: (String) -> Unit = {}
) : TtsEngine {

    private val lock = ReentrantLock()

    private val hasWork = lock.newCondition()

    private val pending = ArrayDeque<String>()

    private var worker: Thread? = null

    private var stopped = false

    override fun isReady(): Boolean = speaker.isReady()

    // Сколько реплик ещё ждёт (для тестов и для честного статуса).
    val pendingCount: Int
        get() = lock.withLock { pending.size }

    override fun speak(text: String, queueAdd: Boolean) {

        if (text.isBlank()) return

        lock.withLock {

            if (!queueAdd) {
                // Замена текущей речи: очередь чистим, звук рвём.
                pending.clear()
                speaker.stopNow()
            }

            // Ограничение: самая старая реплика вылетает, новая встаёт в конец.
            while (pending.size >= maxPending) {
                pending.removeFirst()
            }

            pending.addLast(text)
            stopped = false

            if (worker?.isAlive != true) {
                startWorkerLocked()
            }

            hasWork.signalAll()
        }
    }

    override fun stop() {

        lock.withLock {
            pending.clear()
            stopped = true
            speaker.stopNow()
            hasWork.signalAll()
        }
    }

    private fun startWorkerLocked() {

        val thread = Thread({

            while (true) {

                var next: String? = null

                lock.withLock {

                    while (pending.isEmpty() && !stopped) {
                        try {
                            hasWork.await(200, TimeUnit.MILLISECONDS)
                        } catch (e: InterruptedException) {
                            worker = null
                            return@Thread
                        }
                    }

                    if (pending.isEmpty()) {
                        // Стоп и очередь пуста — поток больше не нужен.
                        worker = null
                        return@Thread
                    }

                    next = pending.removeFirst()
                }

                val text = next ?: continue

                try {
                    speaker.speakNow(text)
                } catch (e: Exception) {
                    onError("озвучка: ${e.message}")
                }
            }
        }, "brat-tts")

        thread.isDaemon = true
        worker = thread
        thread.start()
    }

    // Для тестов и для кнопки «Прослушать»: дождаться, пока всё проговорится.
    fun awaitIdle(timeoutMs: Long): Boolean {

        val deadline = System.currentTimeMillis() + timeoutMs

        while (System.currentTimeMillis() < deadline) {
            if (pendingCount == 0) return true
            try {
                Thread.sleep(10)
            } catch (e: InterruptedException) {
                return pendingCount == 0
            }
        }

        return pendingCount == 0
    }
}