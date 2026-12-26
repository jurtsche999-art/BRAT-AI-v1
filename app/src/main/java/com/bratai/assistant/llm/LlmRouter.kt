package com.bratai.assistant.llm

import com.bratai.assistant.AssistantCommand

// Решение «спрашивать ли модель». Правило одно и жёсткое:
// если правила (словарь, фонетика, банк реплик, память) что-то поняли — модель не вызывается.
class LlmRouter(
    private val engine: LlamaEngine,
    var enabled: Boolean = false,
    private val onLog: (String) -> Unit = {}
) {

    companion object {
        // Модель выгружается после простоя: первый после паузы вопрос ждёт загрузку
        // не дольше этого времени, иначе честный фолбэк (поиск/правила).
        const val LOAD_WAIT_MS = 8000L
        const val MAX_LOAD_ATTEMPTS = 2
    }

    // Сколько раз модель реально вызывалась — для честной статистики (и для тестов).
    var calls: Int = 0
        private set

    // Можно ли вообще спрашивать модель по этой команде.
    fun canAsk(command: AssistantCommand): Boolean =
        enabled && engine.isLoaded() && command is AssistantCommand.Unknown

    // Можно ли звать модель, даже если она ещё не поднята (файл на месте — поднимем).
    fun canAskAfterLoad(command: AssistantCommand): Boolean =
        enabled && command is AssistantCommand.Unknown

    // Ответ модели или null, если спрашивать нельзя/нечего.
    fun answer(command: AssistantCommand, phrase: String): String? {

        if (!canAsk(command)) return null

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
            onResult(null)
            return
        }

        // Модель выгружается после простоя: пока она не поднята, грузим и ждём,
        // а не отдаём сразу «не ответила» (первый после паузы вопрос терялся).
        if (!engine.isLoaded()) {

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

    // Путь к файлу модели — чтобы поднять её после выгрузки по простою.
    var modelPath: String = ""
}
