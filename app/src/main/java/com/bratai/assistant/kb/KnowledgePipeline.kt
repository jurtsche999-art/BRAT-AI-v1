package com.bratai.assistant.kb

import com.bratai.assistant.llm.LlamaEngine

// Новый шаг обработки фразы: модель-парсер → база знаний → поиск.
//
// Правило задания: модель НЕ отвечает на факты «из головы». Сначала парсер
// переводит фразу в запрос, база отдаёт ответ из данных, и только если в базе
// пусто и есть сеть — поиск, потом короткая выжимка тем же Qwen2.5.
class KnowledgePipeline(
    private val engine: LlamaEngine,
    private val onLog: (String) -> Unit = {}
) {

    // Что вернуть экрану.
    sealed class Outcome {

        // Готовый ответ (база или поиск) — озвучиваем.
        data class Answer(val text: String, val source: String) : Outcome()

        // Ни база, ни поиск не дали ответа.
        object Unknown : Outcome()

        // Парсер не смог — дальше обычный фолбэк приложения.
        object Skip : Outcome()
    }

    var webSearch: WebSearch = WebSearch(onLog)

    var knowledgeBaseProvider: (() -> KnowledgeBase)? = null

    // Главный вход: фраза человека → ответ или skip.
    fun handle(phrase: String): Outcome {

        // 1. Парсер: строгий JSON по грамматике.
        val raw = engine.askJson(ParserPrompt.build(phrase), ParserPrompt.SCHEMA)

        if (raw.isBlank()) {
            onLog("kb: парсер молчит")
            return Outcome.Skip
        }

        return when (val parsed = ParserResult.parse(raw)) {

            is ParseResult.Fact -> {

                val query = ParserPrompt.normalizeQuery(parsed.query)

                // 2. База знаний — ДО модели-ответчика.
                val base = knowledgeBaseProvider?.invoke()

                val answer = base?.lookup(query, parsed.arg)

                if (answer is Answer.Found) {
                    return Outcome.Answer(answer.text, "база")
                }

                onLog("kb: в базе нет ($query ${parsed.arg})")

                // 3. Поиск — только если парсер сам попросил (kind=web).
                Outcome.Unknown
            }

            is ParseResult.Web -> {

                // Для kind=web база не смотрит: это не «страна/город».
                search(parsed.question)
            }

            ParseResult.None -> {
                onLog("kb: парсер вернул none")
                Outcome.Skip
            }
        }
    }

    // Поиск: ссылки → текст → выжимка моделью. Нет сети — «Не знаю».
    private fun search(question: String): Outcome {

        if (!webSearch.online()) {
            onLog("kb: сети нет — не ищу")
            return Outcome.Unknown
        }

        val links = runCatching { webSearch.findLinks(question) }.getOrDefault(emptyList())

        if (links.isEmpty()) {
            onLog("kb: поиск не дал ссылок")
            return Outcome.Unknown
        }

        val sources = links.mapNotNull { link ->
            runCatching { webSearch.pageText(link) }.getOrNull()?.takeIf { it.length > 120 }
        }.joinToString("\n").take(4000)

        if (sources.isBlank()) {
            onLog("kb: страницы пустые")
            return Outcome.Unknown
        }

        val answer = engine.ask(webSearch.answerPrompt(question, sources), maxTokens = 96)

        val clean = com.bratai.assistant.llm.SystemPrompt.clean(answer)

        if (clean.isBlank() || clean.contains("НЕ ЗНАЮ", ignoreCase = true)) {
            onLog("kb: поиск без ответа")
            return Outcome.Unknown
        }

        return Outcome.Answer(clean, "поиск")
    }
}