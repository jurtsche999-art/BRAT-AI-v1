package com.bratai.assistant.llm

import com.bratai.assistant.AssistantCommand

// Решение «спрашивать ли модель». Правило одно и жёсткое:
// если правила (словарь, фонетика, банк реплик, память) что-то поняли — модель не вызывается.
class LlmRouter(
    private val engine: LlamaEngine,
    var enabled: Boolean = false
) {

    // Сколько раз модель реально вызывалась — для честной статистики (и для тестов).
    var calls: Int = 0
        private set

    // Можно ли вообще спрашивать модель по этой команде.
    fun canAsk(command: AssistantCommand): Boolean =
        enabled && engine.isLoaded() && command is AssistantCommand.Unknown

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

        if (!canAsk(command)) {
            onResult(null)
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
}