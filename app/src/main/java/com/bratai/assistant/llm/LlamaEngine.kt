package com.bratai.assistant.llm

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

// Четвёртая ступень: локальная модель, если правила не поняли фразу.
// Жёсткие рамки: ответ не дольше 3 секунд, выгрузка после 60 секунд простоя.
class LlamaEngine(
    private val completer: LlamaCompleter,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_MS,
    private val onLog: (String) -> Unit = {}
) {

    companion object {

        // Если модель не успела — лучше честное «предложить поиск», чем 15 секунд тишины.
        const val DEFAULT_TIMEOUT_MS = 3000L

        // Держать 900 МБ в памяти без дела нельзя.
        const val DEFAULT_IDLE_MS = 60_000L

        const val MAX_TOKENS = 80
    }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "brat-llm").apply { isDaemon = true }
    }

    @Volatile private var lastUseAt = 0L

    @Volatile private var loading = false

    // Нативный вызов уже идёт (или завис после таймаута) — второй не запускаем.
    @Volatile private var busy = false

    fun isLoaded(): Boolean = completer.isLoaded()

    // Загрузка модели: долгая (секунды), поэтому отдельным потоком.
    fun loadAsync(modelPath: String, threads: Int = 4, contextSize: Int = 2048) {

        if (completer.isLoaded() || loading) return

        loading = true

        executor.execute {
            try {
                val startedAt = System.currentTimeMillis()
                val ok = completer.load(modelPath, threads, contextSize)

                if (ok) {
                    lastUseAt = System.currentTimeMillis()
                    onLog("llama загружена за ${System.currentTimeMillis() - startedAt} мс")
                } else {
                    onLog("llama не загрузилась")
                }
            } catch (e: Exception) {
                onLog("загрузка llama: ${e.message}")
            } finally {
                loading = false
            }
        }
    }

    // Ответ модели. Пустая строка — не успела, не загружена или ошибка.
    fun ask(prompt: String, maxTokens: Int = MAX_TOKENS): String {

        if (!completer.isLoaded()) return ""
        // Прошлый вызов ещё не вернулся из натива (после таймаута) — не копим очередь.
        if (busy) return ""

        busy = true
        val startedAt = System.currentTimeMillis()

        val task = try {
            executor.submit(Callable {
                try {
                    completer.complete(prompt, maxTokens)
                } finally {
                    busy = false
                }
            })
        } catch (e: Exception) {
            busy = false
            onLog("llama: ${e.message}")
            return ""
        }

        return try {

            val answer = task.get(timeoutMs, TimeUnit.MILLISECONDS)
            lastUseAt = System.currentTimeMillis()

            onLog("llama ответила за ${System.currentTimeMillis() - startedAt} мс: ${answer.length} символов")

            answer.trim()

        } catch (e: TimeoutException) {

            // Нативный вызов не прервать: отменяем задачу, а busy останется true,
            // пока натив не вернётся — следующие вопросы сразу пойдут по правилам.
            task.cancel(true)
            onLog("llama не уложилась в $timeoutMs мс — отвечаю без неё")
            ""

        } catch (e: Exception) {
            onLog("llama: ${e.message}")
            ""
        }
    }

    // Выгрузка по простою. Возвращает true, если модель действительно выгружена.
    fun unloadIfIdle(now: Long = System.currentTimeMillis()): Boolean {

        if (!completer.isLoaded()) return false
        if (lastUseAt == 0L) return false
        if (now - lastUseAt < idleTimeoutMs) return false

        completer.unload()
        onLog("llama выгружена после ${(now - lastUseAt) / 1000} с простоя")

        return true
    }

    fun unload() {
        completer.unload()
    }

    fun shutdown() {
        completer.unload()
        executor.shutdownNow()
    }
}