package com.bratai.assistant.llm

import com.bratai.assistant.AssistantCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Регрессия на «молчит минутами»: файл модели битый, движок не грузится,
// а роутер крутил цикл загрузки бесконечно — пользователь ждал «Думаю…».
// Теперь максимум MAX_LOAD_ATTEMPTS попыток на вопрос, дальше честный фолбэк.
class LlmRouterLoadCapTest {

    @Before
    fun disableFileChecksForFakes() {
        // Фейки грузят пути-пустышки: проверку заголовка GGUF выключаем.
        LlamaEngine.checkFilesOnLoad = false
        // Файла модели в тестах нет: проверку размера выключаем.
        LlmRouter.checkModelSize = false
    }

    private class BrokenCompleter : LlamaCompleter {

        var loadAttempts = 0

        override fun load(modelPath: String, threads: Int, contextSize: Int): Boolean {
            loadAttempts++
            return false
        }

        override fun isLoaded(): Boolean = false

        override fun complete(prompt: String, maxTokens: Int): String = ""

        override fun completeStream(prompt: String, maxTokens: Int, onSentence: (String) -> Unit): String = ""

        override fun unload() = Unit
    }

    @Test
    fun brokenModelGivesUpAfterCapInsteadOfLooping() {

        val completer = BrokenCompleter()
        val router = LlmRouter(LlamaEngine(completer), enabled = true)
        router.modelPath = "/data/data/app/models/qwen.gguf"

        var result: String? = "не вызывался"
        var calls = 0

        router.answerAsync(
            AssistantCommand.Unknown("что-то"),
            "что-то",
            onResult = { answer ->
                calls++
                result = answer
            }
        )

        // Ждём максимум: 2 попытки × 8 с ожидания + запас.
        val deadline = System.currentTimeMillis() + 20_000

        while (calls == 0 && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }

        assertEquals("фолбэк должен получить null", null, result)
        assertTrue(
            "загрузок не больше MAX_LOAD_ATTEMPTS (было ${completer.loadAttempts})",
            completer.loadAttempts in 1..LlmRouter.MAX_LOAD_ATTEMPTS
        )
    }

    @Test
    fun slowLoadStillAnswersOnSecondAttempt() {

        // Модель поднимается не мгновенно (простой): load готовит флаг
        // с задержкой меньше окна ожидания — роутер должен дождаться и ответить.
        val completer = object : LlamaCompleter {

            var loadCalls = 0

            override fun load(modelPath: String, threads: Int, contextSize: Int): Boolean {
                loadCalls++
                Thread.sleep(300)
                loadedFlag = true
                return true
            }

            private var loadedFlag = false

            override fun isLoaded(): Boolean = loadedFlag

            override fun complete(prompt: String, maxTokens: Int): String = "Готов."

            override fun completeStream(prompt: String, maxTokens: Int, onSentence: (String) -> Unit): String {
                onSentence("Готов.")
                return "Готов."
            }

            override fun unload() {
                loadedFlag = false
            }
        }

        val router = LlmRouter(LlamaEngine(completer), enabled = true)
        router.modelPath = "/data/data/app/models/qwen.gguf"

        var result: String? = null

        router.answerAsync(
            AssistantCommand.Unknown("привет"),
            "привет",
            onResult = { answer -> result = answer }
        )

        val deadline = System.currentTimeMillis() + 20_000

        while (result == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
        }

        assertEquals("Готов.", result)
    }
}
