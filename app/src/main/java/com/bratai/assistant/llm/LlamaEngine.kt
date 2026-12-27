package com.bratai.assistant.llm

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

// Четвёртая ступень: локальная модель, если правила не поняли фразу.
// Жёсткие рамки: ответ не дольше 3 секунд, выгрузка после 60 секунд простоя.
class LlamaEngine(
    // internal: LlmRouter в том же модуле делает стриминг через тот же completer.
    internal val completer: LlamaCompleter,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_MS,
    private val onLog: (String) -> Unit = {}
) {

    companion object {

        // Если модель не успела — лучше честное «предложить поиск», чем 15 секунд тишины.
        // Модель 1–2B в Q4_K_M на 4 потоках телефона генерирует ~5–15 с на ответ.
        // 3 с гарантировали «llama не уложилась» и фолбэк на поиск — модель как будто
        // не подключалась. Ждём до 20 с, а вызывающий показывает «Думаю…».
        const val DEFAULT_TIMEOUT_MS = 20000L

        // Держать 900 МБ в памяти без дела нельзя.
        const val DEFAULT_IDLE_MS = 60_000L

        // 1–2 предложения обычно укладываются в 30–50 токенов; 64 — с запасом,
        // чтобы модель успевала сама закрыть реплику и не «уходила» в шаблон.
        const val MAX_TOKENS = 64
    }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "brat-llm").apply { isDaemon = true }
    }

    @Volatile private var lastUseAt = 0L

    @Volatile private var loading = false

    // Нативный вызов уже идёт (или завис после таймаута) — второй не запускаем.
    @Volatile private var busy = false

    fun isLoaded(): Boolean = completer.isLoaded()

    // Модель грузится прямо сейчас (для состояния MODEL_LOADING).
    val isLoading: Boolean get() = loading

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
                    // Видимый путь: иначе битая модель выглядит как «молчит» без причины.
                    val file = java.io.File(modelPath)
                    onLog(
                        "llama не загрузилась: путь=$modelPath" +
                            " (файл=${if (file.isFile) "есть" else "НЕТ"}," +
                            " размер=${file.length() / 1024 / 1024} МБ)"
                    )
                }
            } catch (e: Exception) {
                onLog("загрузка llama: ${e.message}")
            } finally {
                loading = false
            }
        }
    }

    // Идёт ли сейчас генерация — экран может показать «Думаю…» и не слать второй вопрос.
    @Volatile var generating: Boolean = false
        private set

    // Ответ модели. Пустая строка — не успела, не загружена или ошибка.
    fun ask(prompt: String, maxTokens: Int = MAX_TOKENS): String {

        if (!completer.isLoaded()) return ""
        // Прошлый вызов ещё не вернулся из натива (после таймаута) — не копим очередь.
        if (busy) return ""

        busy = true
        generating = true
        val startedAt = System.currentTimeMillis()

        val task = try {
            executor.submit(Callable {
                try {
                    completer.complete(prompt, maxTokens)
                } finally {
                    busy = false
                    generating = false
                }
            })
        } catch (e: Exception) {
            busy = false
            generating = false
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
    // 0..1 — сколько уже загружено; роутер/экран рисуют кольцо.
    fun loadProgress(): Float = if (completer.isLoaded()) 1f else completer.loadProgress()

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