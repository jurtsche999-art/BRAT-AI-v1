package com.bratai.assistant.llm

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

// Четвёртая ступень: локальная модель, если правила не поняли фразу.
// Жёсткие рамки: ответ не дольше 3 секунд, выгрузка после 60 секунд простоя.

// Чтение little-endian чисел из GGUF-заголовка.
private fun java.io.RandomAccessFile.readIntLe(): Int {
    val b = ByteArray(4)
    readFully(b)
    return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or
        ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)
}

private fun java.io.RandomAccessFile.readLongLe(): Long {
    val b = ByteArray(8)
    readFully(b)
    var v = 0L
    for (i in 7 downTo 0) v = (v shl 8) or (b[i].toLong() and 0xFF)
    return v
}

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

        // 1–2 предложения для озвучки: 120 токенов достаточно, а короткий ответ
        // быстрее генерируется (по заданию 28.12.26 — n_predict 120).
        const val MAX_TOKENS = 120

        // Ниже этого размера GGUF — недокачанный файл, не модель (50 МБ).
        const val MIN_MODEL_BYTES = 50L * 1024 * 1024

        // Архитектуры, которые умеет нативная libjllama.so (проверено по строкам .so).
        val SUPPORTED_ARCHITECTURES = setOf("llama", "phi3", "gemma", "gemma3", "mistral", "qwen2")

        // Проверка заголовка GGUF: в тестах фейки грузят «пути-пустышки»,
        // поэтому её можно выключить через checkFilesOnLoad = false (тесты).
        @Volatile var checkFilesOnLoad: Boolean = true
    }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "brat-llm").apply { isDaemon = true }
    }

    @Volatile private var lastUseAt = 0L

    @Volatile private var loading = false

    // Нативный вызов уже идёт (или завис после таймаута) — второй не запускаем.
    @Volatile private var busy = false

    // Когда busy подняли: натив не прерывается, и после таймаута флаг может
    // висеть минутами («первое предложение за 138393 мс»). Через этот лимит
    // считаем прошлый вызов мёртвым и работаем дальше.
    @Volatile private var busySince = 0L

    private fun busyExpired(now: Long = System.currentTimeMillis()): Boolean =
        busy && busySince > 0 && now - busySince > timeoutMs * 3

    fun isLoaded(): Boolean = completer.isLoaded()

    // Модель грузится прямо сейчас (для состояния MODEL_LOADING).
    val isLoading: Boolean get() = loading

    // Загрузка модели: долгая (секунды), поэтому отдельным потоком.
    fun loadAsync(modelPath: String, threads: Int = 4, contextSize: Int = 1024) {

        if (completer.isLoaded() || loading) return

        loading = true
        loadStartedAt = System.currentTimeMillis()
        loadExpectedMs = expectedLoadMs(modelPath)
        onLoadingChanged?.invoke(true)

        executor.execute {
            try {
                val startedAt = System.currentTimeMillis()

                // Битый/недокачанный GGUF llama.cpp отказывается грузить общей фразой
                // «could not load model from given file path» — проверяем магию сами,
                // чтобы в логе и на экране была честная причина.
                val header = if (checkFilesOnLoad) ggufMagic(modelPath) else "GGUF"
                if (header != "GGUF") {
                    lastLoadError = "Модель битая: начало файла «$header», не GGUF"
                    onLog(
                        "llama: файл не GGUF (начало «$header») — модель битая/недокачана: " +
                            "перекачайте её в настройках"
                    )
                    return@execute
                }

                if (checkFilesOnLoad &&
                    java.io.File(modelPath).length() < MIN_MODEL_BYTES
                ) {
                    lastLoadError = "Модель недокачана: файл меньше 50 МБ"
                    onLog("llama: файл меньше ${MIN_MODEL_BYTES / 1024 / 1024} МБ — недокачан")
                    return@execute
                }

                // Архитектура внутри GGUF: наша libjllama.so знает llama, phi3,
                // gemma/gemma3, mistral, qwen2 — на qwen3/qwen35/gemma4 падает
                // общей «could not load model from given file path».
                if (checkFilesOnLoad) {
                    val arch = ggufArchitecture(modelPath)
                    if (arch != null && arch !in SUPPORTED_ARCHITECTURES) {
                        lastLoadError = "Модель не поддерживается: $arch. Возьмите Qwen2.5 или Gemma"
                        onLog("llama: архитектура «$arch» не поддерживается этим движком")
                        return@execute
                    }
                }

                val ok = completer.load(modelPath, threads, contextSize)

                if (ok) {
                    lastLoadError = null
                    loadedAtMs = System.currentTimeMillis()
                    lastUseAt = System.currentTimeMillis()
                    onLog("llama загружена за ${System.currentTimeMillis() - startedAt} мс")
                } else {
                    // Видимый путь: иначе битая модель выглядит как «молчит» без причины.
                    val file = java.io.File(modelPath)
                    lastLoadError = "Модель не поднялась (${file.length() / 1024 / 1024} МБ)"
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
                onLoadingChanged?.invoke(false)
            }
        }
    }

    // general.architecture из заголовка GGUF: читаем только строковые ключи
    // до нужного, значения остальных пропускаем по типу.
    // Проверяется тестом на настоящих файлах моделей.
    fun ggufArchitecture(modelPath: String): String? {

        return try {
            java.io.RandomAccessFile(modelPath, "r").use { file ->

                val magic = ByteArray(4)
                file.readFully(magic)
                if (String(magic, Charsets.US_ASCII) != "GGUF") return null

                file.readIntLe()            // version
                file.readLongLe()           // tensor count
                val kvCount = file.readLongLe()

                repeat(kvCount.coerceAtMost(64L).toInt()) {

                    val keyBytes = ByteArray(file.readLongLe().toInt())
                    file.readFully(keyBytes)
                    val key = String(keyBytes, Charsets.UTF_8)

                    when (val type = file.readIntLe()) {
                        8 -> {
                            val length = file.readLongLe().toInt()
                            val value = ByteArray(length)
                            file.readFully(value)
                            if (key == "general.architecture") {
                                return String(value, Charsets.UTF_8)
                            }
                        }
                        9 -> { // array: тип + количество, значения пропускаем
                            file.readIntLe()
                            val count = file.readLongLe()
                            file.skipBytes((count * 8).toInt())
                        }
                        else -> file.skipBytes(valueSize(type))
                    }
                }

                null
            }
        } catch (e: Exception) {
            onLog("llama: архитектуру не прочитал (${e.message})")
            null
        }
    }

    // Размер значения GGUF-метаданных по типу.
    private fun valueSize(type: Int): Int = when (type) {
        0, 1 -> 1     // uint8, int8
        2, 3 -> 2     // uint16, int16
        4, 5 -> 4     // uint32, int32
        6, 7 -> 8     // uint32/int32... float32(6), bool(7)
        10, 11, 12 -> 8
        else -> 4
    }

    // Первые 4 байта GGUF: «GGUF» у настоящего файла, мусор/пусто — у битого.
    private fun ggufMagic(modelPath: String): String {

        return try {
            java.io.RandomAccessFile(modelPath, "r").use { file ->
                val bytes = ByteArray(4)
                file.readFully(bytes)
                String(bytes, Charsets.US_ASCII)
            }
        } catch (e: Exception) {
            "нет доступа: ${e.message}"
        }
    }

    // Когда модель поднялась: первый вопрос после загрузки идёт без парсера —
    // натив ещё прогревается, и любой лишний вызов съедает поток.
    @Volatile var loadedAtMs: Long = 0L
        private set

    // Прогресс загрузки натива не отдаёт (de.kherud 4.2.0 без колбэка) —
    // считаем по времени от размера файла: ~0,7 с на 1 ГБ, от 2,5 до 12 с.
    // Пока грузится — не выше 0.95: «почти» видно, а полным кольцо становится
    // только реально загруженной моделью.
    fun loadProgress(): Float {

        if (completer.isLoaded()) return 1f
        if (!loading || loadStartedAt == 0L || loadExpectedMs <= 0L) return 0f

        val elapsed = System.currentTimeMillis() - loadStartedAt

        return (elapsed.toFloat() / loadExpectedMs).coerceIn(0f, 0.95f)
    }

    // Сигнал экрану: загрузка началась/закончилась — кольцо прогресса
    // показывается и когда модель грузит роутер по требованию, не только на старте.
    var onLoadingChanged: ((Boolean) -> Unit)? = null

    // Последняя причина отказа загрузки (битый GGUF, нет файла) — экран показывает её.
    @Volatile var lastLoadError: String? = null
        private set

    private var loadStartedAt = 0L

    private var loadExpectedMs = 0L

    private fun expectedLoadMs(modelPath: String): Long {

        val gigabytes = java.io.File(modelPath).length() / 1_000_000_000.0

        return (gigabytes * 700.0).toLong().coerceIn(2500L, 12_000L)
    }

    // Идёт ли сейчас генерация — экран может показать «Думаю…» и не слать второй вопрос.
    @Volatile var generating: Boolean = false
        private set

    // Ответ модели. Пустая строка — не успела, не загружена или ошибка.
    fun ask(prompt: String, maxTokens: Int = MAX_TOKENS): String {

        if (!completer.isLoaded()) return ""

        // Прошлый вызов ещё не вернулся из натива (после таймаута) — не копим очередь,
        // но и не залипаем навсегда: протухший busy снимаем.
        if (busy) {
            if (!busyExpired()) return ""
            onLog("llama: прошлый вызов завис — снимаю флаг")
            busy = false
            generating = false
        }

        busy = true
        busySince = System.currentTimeMillis()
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

    // Короткий ответ по JSON-схеме: модель-парсер (тот же Qwen2.5, что и ответчик).
    // Таймаут отдельный: парсер должен уложиться в пару секунд, иначе база бесполезна.
    fun askJson(prompt: String, schema: String?, maxTokens: Int = 64, timeoutMs: Long = 6000L): String {

        if (!completer.isLoaded()) return ""

        if (busy) {
            if (!busyExpired()) return ""
            onLog("llama: прошлый вызов завис — снимаю флаг")
            busy = false
            generating = false
        }

        busy = true
        busySince = System.currentTimeMillis()
        generating = true
        val startedAt = System.currentTimeMillis()

        val task = try {
            executor.submit(Callable {
                try {
                    completer.completeJson(prompt, maxTokens, schema)
                } finally {
                    busy = false
                    generating = false
                }
            })
        } catch (e: Exception) {
            busy = false
            generating = false
            onLog("llama json: ${e.message}")
            return ""
        }

        return try {
            val answer = task.get(timeoutMs, TimeUnit.MILLISECONDS)
            lastUseAt = System.currentTimeMillis()
            onLog("llama парсер за ${System.currentTimeMillis() - startedAt} мс: $answer")
            answer.trim()
        } catch (e: TimeoutException) {
            task.cancel(true)
            // Натив не прерывается: пока он не вернётся, поток занят.
            // Простой считаем от момента вызова, иначе модель выгрузится под рукой.
            lastUseAt = System.currentTimeMillis()
            onLog("llama парсер не уложился в $timeoutMs мс")
            ""
        } catch (e: Exception) {
            lastUseAt = System.currentTimeMillis()
            onLog("llama json: ${e.message}")
            ""
        }
    }

    // Выгрузка по простою. Возвращает true, если модель действительно выгружена.
    // Выгрузка по простою. Возвращает true, если модель действительно выгружена.
    fun unloadIfIdle(now: Long = System.currentTimeMillis()): Boolean {

        if (!completer.isLoaded()) return false
        // Парсер или ответчик ещё в работе — выгружать нельзя.
        if (busy || generating) return false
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