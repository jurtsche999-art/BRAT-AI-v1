package com.bratai.assistant.llm

import com.bratai.assistant.AssistantCommand
import com.bratai.assistant.speech.TtsEngine

// Решение «спрашивать ли модель». Правило одно и жёсткое:
// если правила (словарь, фонетика, банк реплик, память) что-то поняли — модель не вызывается.
class LlmRouter(
    private val engine: LlamaEngine,
    var enabled: Boolean = false,
    private val onLog: (String) -> Unit = {}
) {

    // Публичный доступ к onLog для использования в answerStream
    fun onLogPublic(msg: String) = onLog(msg)

    companion object {
        // Модель выгружается после простоя: первый после паузы вопрос ждёт загрузку
        // не дольше этого времени, иначе честный фолбэк (поиск/правила).
        const val LOAD_WAIT_MS = 8000L
        const val MAX_LOAD_ATTEMPTS = 2
        // Таймаут на первое предложение — если за 20 с не пришло ни одного куска, фолбэк
        const val FIRST_SENTENCE_TIMEOUT_MS = 20000L

        // В тестах файла модели нет: проверку размера можно выключить.
        @Volatile var checkModelSize: Boolean = true
    }

    // Сколько раз модель реально вызывалась — для честной статистики (и для тестов).
    var calls: Int = 0
        private set

    // Единая проверка права на вызов модели: включена, файл на месте и не больше
    // лимита. Через неё идут ВСЕ вызовы — иначе «модель не включаю» в логе
    // соседствовало с реальным ответом (v69).
    fun sizeOk(): Boolean {
        if (!checkModelSize) return true
        if (modelPath.isEmpty()) return false
        val file = java.io.File(modelPath)
        return file.isFile && file.length() <= LlmModelManager.MAX_LOAD_BYTES
    }

    // Причина, по которой модель сейчас нельзя спросить ("" — можно).
    // Задание 02.01.27: раньше в логе было «отвечает модель» и дальше тишина,
    // потому что отказ не объяснялся. Теперь причина идёт в лог и в ленту.
    fun refuseReason(): String {

        if (!enabled) return "мозг выключен"
        if (modelPath.isEmpty()) return "модель не выбрана"

        val file = java.io.File(modelPath)

        if (!file.isFile) return "файл модели не найден"
        if (checkModelSize && file.length() > LlmModelManager.MAX_LOAD_BYTES) {
            return "модель ${file.length() / 1024 / 1024} МБ больше лимита " +
                "${LlmModelManager.MAX_LOAD_BYTES / 1024 / 1024} МБ"
        }

        engine.lastLoadError?.let { return it }

        if (!engine.isLoaded()) return "модель не загружена"

        return ""
    }

    // Можно ли вообще спрашивать модель по этой команде (уже загружена).
    fun canAsk(command: AssistantCommand): Boolean =
        enabled && sizeOk() && engine.isLoaded() && command is AssistantCommand.Unknown

    // Можно ли звать модель, даже если она ещё не поднята (файл на месте — поднимем).
    fun canAskAfterLoad(command: AssistantCommand): Boolean =
        enabled && sizeOk() && command is AssistantCommand.Unknown

    private fun logRejected(where: String) {
        onLog("llm: вызов отклонён ($where, canAsk=false)")
    }

    // Ответ модели или null, если спрашивать нельзя/нечего.
    fun answer(command: AssistantCommand, phrase: String): String? {

        if (!canAsk(command)) {
            logRejected("answer")
            return null
        }

        calls++

        val reply = SystemPrompt.clean(engine.ask(SystemPrompt.build(phrase)))

        if (!SystemPrompt.isSpeakable(reply)) return null

        return reply
    }

    // Неблокирующий вариант: ответ приходит в onResult уже не в UI-потоке —
    // вызывающий сам решает, как вернуться в главный. null — модель не ответила.
    fun answerAsync(
        command: AssistantCommand,
        phrase: String,
        onResult: (String?) -> Unit
    ) {
        answerAsync(command, phrase, attempts = 0, onResult)
    }

    private fun answerAsync(
        command: AssistantCommand,
        phrase: String,
        attempts: Int,
        onResult: (String?) -> Unit
    ) {

        if (!canAskAfterLoad(command)) {
            logRejected("answerAsync")
            onResult(null)
            return
        }

        // Модель выгружается после простоя: пока она не поднята, грузим и ждём,
        // а не отдаём сразу «не ответила» (первый после паузы вопрос терялся).
        if (!engine.isLoaded()) {

            // Слишком большая модель не грузим вовсе: иначе она поднималась
            // в обход лимита и отвечала дольше таймаута («модель не включается»).
            val modelFile = java.io.File(modelPath)
            if (modelPath.isNotEmpty() && modelFile.length() > LlmModelManager.MAX_LOAD_BYTES) {
                onLog(
                    "llm: модель ${modelFile.name} ${modelFile.length() / 1024 / 1024} МБ " +
                        "больше лимита — не включаю"
                )
                onResult(null)
                return
            }

            // Файл модели битый/нечитаемый: без капы этот цикл крутился бы
            // вечно — пользователь ждал «Думаю…» минутами и слышал тишину.
            if (attempts >= MAX_LOAD_ATTEMPTS) {
                onLog("llama не поднялась после $attempts попыток — отвечаю без неё")
                onResult(null)
                return
            }

            engine.loadAsync(modelPath)

            Thread({

                val deadline = System.currentTimeMillis() + LOAD_WAIT_MS

                while (!engine.isLoaded() && System.currentTimeMillis() < deadline) {
                    Thread.sleep(50)
                }

                answerAsync(command, phrase, attempts + 1, onResult)

            }, "brat-llm-wait").apply { isDaemon = true }.start()

            return
        }

        Thread({

            calls++

            val reply = try {
                val text = SystemPrompt.clean(engine.ask(SystemPrompt.build(phrase)))
                if (SystemPrompt.isSpeakable(text)) text else null
            } catch (e: Exception) {
                null
            }

            onResult(reply)

        }, "brat-llm-ask").start()
    }

    // Стриминг: генерирует предложения по мере готовности и кидает в TTS.
    // Умеет дождаться загрузки модели (первый после паузы вопрос): грузим и ждём
    // как в answerAsync, потом стримим. Возвращает false, если стримить нечем.
    fun answerStream(
        command: AssistantCommand,
        phrase: String,
        tts: TtsEngine,
        onFirstSentenceReady: ((Long) -> Unit)? = null,
        onSentence: ((String) -> Unit)? = null,
        onResult: ((Int, Int) -> Unit)? = null // (totalChars, sentenceCount); 0 предложений — неудача
    ): Boolean {

        if (!canAskAfterLoad(command)) {
            val file = java.io.File(modelPath)
            onLogPublic(
                "llm: вызов отклонён (canAsk=false: " +
                    "${file.name} ${file.length() / 1024 / 1024} МБ, лимит " +
                    "${LlmModelManager.MAX_LOAD_BYTES / 1024 / 1024} МБ)"
            )
            return false
        }

        fun streamNow() {
            calls++

            val startTime = System.currentTimeMillis()
            var firstSentenceTime = -1L
            var totalChars = 0
            var sentenceCount = 0

            try {
                engine.completer.completeStream(
                    SystemPrompt.build(phrase),
                    LlamaEngine.MAX_TOKENS
                ) { sentence ->
                    if (firstSentenceTime < 0) {
                        firstSentenceTime = System.currentTimeMillis() - startTime
                        onFirstSentenceReady?.invoke(firstSentenceTime)
                        onLogPublic("llm: первое предложение за $firstSentenceTime мс")
                    }

                    runCatching { tts.speak(sentence, queueAdd = true) }
                    onSentence?.invoke(sentence)
                    totalChars += sentence.length
                    sentenceCount++
                }
            } catch (e: Exception) {
                onLogPublic("llm stream error: ${e.message}")
            }

            val totalTime = System.currentTimeMillis() - startTime
            onLogPublic("llm: всего $totalChars символов, $sentenceCount предложений за $totalTime мс")
            onResult?.invoke(totalChars, sentenceCount)
        }

        if (engine.isLoaded()) {
            Thread({ streamNow() }, "brat-llm-stream").apply { isDaemon = true }.start()
            return true
        }

        // Модель не поднята (выгрузка по простою / только выбор): грузим и ждём,
        // затем стримим. Без этого стриминг работал только когда модель уже в памяти.
        Thread({

            var attempts = 0

            while (attempts < MAX_LOAD_ATTEMPTS && !engine.isLoaded()) {
                attempts++
                engine.loadAsync(modelPath)

                val deadline = System.currentTimeMillis() + LOAD_WAIT_MS
                while (!engine.isLoaded() && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(50)
                    } catch (e: InterruptedException) {
                        return@Thread
                    }
                }
            }

            if (!engine.isLoaded()) {
                onLogPublic("llm: не поднялась после $attempts попыток — отвечаю без неё")
                onResult?.invoke(0, 0)
                return@Thread
            }

            streamNow()

        }, "brat-llm-stream-load").apply { isDaemon = true }.start()

        return true
    }

    // Путь к файлу модели — чтобы поднять её после выгрузки по простою.
    var modelPath: String = ""
}
