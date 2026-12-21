package com.bratai.assistant.llm

import com.bratai.assistant.AssistantCommand
import com.bratai.assistant.TimeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// Четвёртая ступень: таймаут 3 с, выгрузка по простою, и главное —
// правила всегда главнее модели.
class LlmEngineTest {

    private class FakeCompleter(
        var loaded: Boolean = false,
        private val answer: String = "Не знаю, брат.",
        private val delayMs: Long = 0L,
        var loadResult: Boolean = true
    ) : LlamaCompleter {

        var completes = 0
        var unloads = 0
        var lastPrompt = ""

        override fun load(modelPath: String, threads: Int, contextSize: Int): Boolean {
            loaded = loadResult
            return loaded
        }

        override fun isLoaded(): Boolean = loaded

        override fun complete(prompt: String, maxTokens: Int): String {
            completes++
            lastPrompt = prompt
            if (delayMs > 0) Thread.sleep(delayMs)
            return answer
        }

        override fun unload() {
            unloads++
            loaded = false
        }
    }

    private fun engine(completer: FakeCompleter, timeout: Long = 500, idle: Long = 1000) =
        LlamaEngine(completer, timeoutMs = timeout, idleTimeoutMs = idle)

    @Test
    fun notLoadedMeansEmptyAnswer() {

        val completer = FakeCompleter(loaded = false)

        assertEquals("", engine(completer).ask("привет"))
        assertEquals(0, completer.completes)
    }

    @Test
    fun slowModelIsCutByTimeout() {

        val completer = FakeCompleter(loaded = true, delayMs = 700)

        val answer = engine(completer, timeout = 200).ask("долгий вопрос")

        assertEquals("", answer)
        assertEquals(1, completer.completes)
    }

    @Test
    fun fastModelAnswers() {

        val completer = FakeCompleter(loaded = true, answer = "  В ящике.  ")

        assertEquals("В ящике.", engine(completer, timeout = 2000).ask("где ключи"))
    }

    @Test
    fun idleUnloadFreesMemory() {

        val completer = FakeCompleter(loaded = true)
        val engine = engine(completer, idle = 1000)

        engine.ask("раз")

        assertFalse("рано выгружать", engine.unloadIfIdle(now = System.currentTimeMillis() + 500))
        assertTrue(engine.unloadIfIdle(now = System.currentTimeMillis() + 2000))
        assertEquals(1, completer.unloads)
        assertFalse(completer.isLoaded())
    }

    @Test
    fun loadAsyncSetsLoadedFlag() {

        val completer = FakeCompleter(loaded = false)
        val engine = engine(completer)

        engine.loadAsync("/нет/такого.gguf")

        var waited = 0
        while (!engine.isLoaded() && waited < 2000) {
            Thread.sleep(20)
            waited += 20
        }

        assertTrue("модель должна подняться", engine.isLoaded())
    }

    @Test
    fun routerNeverOverridesRules() {

        val completer = FakeCompleter(loaded = true, answer = "Сейчас скажу.")
        val engine = engine(completer)
        val router = LlmRouter(engine, enabled = true)

        // Команда, которую поняли правила: модель не вызывается вообще.
        val timeCommand = AssistantCommand.TellDateTime(TimeKind.TIME)
        assertNull(router.answer(timeCommand, "который час"))
        assertEquals("на командах модель не должна вызываться", 0, completer.completes)

        // Фраза, которую правила не поняли: только тогда спрашиваем.
        val unknown = AssistantCommand.Unknown("какая-то непонятная фраза")
        assertNotNull(router.answer(unknown, "какая-то непонятная фраза"))
        assertEquals(1, completer.completes)
        assertEquals(1, router.calls)
    }

    @Test
    fun routerRespectsLiteProfile() {

        val completer = FakeCompleter(loaded = true)
        val router = LlmRouter(engine(completer), enabled = false)

        assertNull(router.answer(AssistantCommand.Unknown("что-то"), "что-то"))
        assertEquals(0, completer.completes)
    }

    @Test
    fun routerSkipsUnspeakableAnswer() {

        val completer = FakeCompleter(loaded = true, answer = "```код```")
        val router = LlmRouter(engine(completer), enabled = true)

        assertNull(router.answer(AssistantCommand.Unknown("что-то"), "что-то"))
        assertEquals(1, completer.completes)
    }

    @Test
    fun systemPromptIsShortAndClean() {

        val prompt = SystemPrompt.build("кто президент Франции")

        assertTrue(prompt.contains("1–2 короткими предложениями"))
        assertTrue(prompt.contains("кто президент Франции"))
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))

        assertTrue(SystemPrompt.isSpeakable("Сейчас во Франции президент Макрон."))
        assertFalse(SystemPrompt.isSpeakable(""))
        assertFalse(SystemPrompt.isSpeakable("Список:\n- раз\n- два"))
        assertFalse(SystemPrompt.isSpeakable("x".repeat(500)))

        assertEquals("Привет.", SystemPrompt.clean("  Привет. <|im_end|> "))
    }

    @Test
    fun modelInfoParsesFromAssets() {

        val candidates = listOf(
            File("src/main/assets/model_urls.json"),
            File("app/src/main/assets/model_urls.json")
        )

        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("model_urls.json не найден", file)

        val info = LlmModelManager.parseModelInfo(file!!.readText())

        assertNotNull("раздел llm не разобран", info)
        assertEquals(752880160L, info!!.sizeBytes)
        assertEquals(64, info.sha256.length)
        assertTrue(info.url.startsWith("https://huggingface.co/Qwen/"))
    }
}