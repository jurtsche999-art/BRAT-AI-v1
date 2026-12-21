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

    // Ответ модели или null, если спрашивать нельзя/нечего.
    fun answer(command: AssistantCommand, phrase: String): String? {

        if (!enabled) return null
        if (command !is AssistantCommand.Unknown) return null
        if (!engine.isLoaded()) return null

        val prompt = SystemPrompt.build(phrase)

        calls++

        val reply = SystemPrompt.clean(engine.ask(prompt))

        if (!SystemPrompt.isSpeakable(reply)) return null

        return reply
    }
}