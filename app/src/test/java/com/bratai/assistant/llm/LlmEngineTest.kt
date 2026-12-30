package com.bratai.assistant.llm

import com.bratai.assistant.AssistantCommand
import com.bratai.assistant.TimeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// Четвёртая ступень: таймаут 3 с, выгрузка по простою, и главное —
// правила всегда главнее модели.
class LlmEngineTest {

    @Before
    fun disableFileChecksForFakes() {
        // Фейки грузят пути-пустышки: проверку заголовка GGUF выключаем.
        LlamaEngine.checkFilesOnLoad = false
        // Файла модели в тестах нет: проверку размера выключаем.
        LlmRouter.checkModelSize = false
    }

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
            if (delayMs > 0) {
                // Как нативный вызов: работу не прерывает отмена задачи.
                val until = System.currentTimeMillis() + delayMs
                while (System.currentTimeMillis() < until) {
                    try {
                        Thread.sleep(20)
                    } catch (e: InterruptedException) {
                        // игнорируем — так ведёт себя JNI-вызов
                    }
                }
            }
            return answer
        }

        override fun completeStream(prompt: String, maxTokens: Int, onSentence: (String) -> Unit): String {
            completes++
            lastPrompt = prompt
            // Как настоящий стример: отдаём готовую строку по предложениям.
            answer.split('.', '!', '?', '…', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { onSentence(it + ".") }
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
        assertTrue("по умолчанию ждём долго: 1–2B в Q4 отвечает за секунды", LlamaEngine.DEFAULT_TIMEOUT_MS >= 15000L)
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
    fun cleanCutsTemplateTailFromSmallModel() {

        // Реальный артефакт Qwen2.5-1.5B Q4: модель не закрыла реплику и продолжила шаблон.
        val leaked = "Комету Галеря прилетает раз в 20-30 лет.<|im_start|>user сколько..."

        assertEquals(
            "Комету Галеря прилетает раз в 20-30 лет.",
            SystemPrompt.clean(leaked)
        )

        // Без служебных скобок, но с новой «ролью» и переносом строки.
        assertEquals(
            "Ответ по теме.",
            SystemPrompt.clean("Ответ по теме\nuser что-то ещё")
        )

        // Без служебных скобок и без переноса: «Толстой. user какая самая длинная книга…»
        assertEquals(
            "Александр Толстой.",
            SystemPrompt.clean("Александр Толстой. user какая самая длинная книга в списке")
        )

        // Обычный ответ с точкой не портится (в прошлой версии точка срезалась).
        assertEquals(
            "Сейчас 40 процентов.",
            SystemPrompt.clean("Сейчас 40 процентов.")
        )

        // Маркер конца реплики не съедает законное окончание ответа.
        assertEquals(
            "Макрон.",
            SystemPrompt.clean("Макрон.<|im_end|>")
        )
    }

    @Test
    fun truncatedAnswerIsCutToLastSentence() {

        // Упёрлись в лимит токенов: обрыв на полуслове — озвучивать такое нельзя.
        assertEquals(
            "Это очень большой период.",
            SystemPrompt.clean("Это очень большой период. И её появ")
        )

        // Знака конца предложения нет вовсе — ставим точку, текст не режем.
        assertEquals(
            "Он прилетает раз в двадцать лет примерно.",
            SystemPrompt.clean("Он прилетает раз в двадцать лет примерно")
        )

        // Нормальный ответ не трогаем.
        assertEquals("Готово.", SystemPrompt.clean("Готово."))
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
        assertTrue("по умолчанию Q4_K_M", info!!.url.contains("q4_k_m"))
        assertTrue("размер известен", info.sizeBytes > 1_000_000_000L)
        assertEquals(64, info.sha256.length)
        assertTrue(info.url.startsWith("https://huggingface.co/Qwen/"))
    }

    @Test
    fun locatorRejectsNonGgufAndKeepsFileName() {

        val ok = LlmLocator.parse(
            "{\"llm\":{\"url\":\"https://example.com/models/m.gguf\",\"sizeBytes\":123}}"
        )

        assertNotNull(ok)
        assertEquals("m.gguf", ok!!.defaultFile.name)
        assertEquals(123L, ok.sizeBytes)

        assertNull(
            "не GGUF — не качаем",
            LlmLocator.parse("{\"llm\":{\"url\":\"https://example.com/models/m.bin\"}}")
        )
    }

    @Test
    fun canAskOnlyForUnknownWhenEnabledAndLoaded() {

        val completer = FakeCompleter(loaded = true)
        val router = LlmRouter(engine(completer), enabled = true)

        val unknown = AssistantCommand.Unknown("что-то")
        val command = AssistantCommand.TellDateTime(TimeKind.TIME)

        assertTrue(router.canAsk(unknown))
        assertFalse("команду правила уже поняли", router.canAsk(command))

        router.enabled = false
        assertFalse("профиль Lite", router.canAsk(unknown))

        router.enabled = true
        completer.unload()
        assertFalse("модель не загружена", router.canAsk(unknown))
    }

    @Test
    fun answerAsyncCallsBackOffMainPath() {

        val completer = FakeCompleter(loaded = true, answer = "Макрон.")
        val router = LlmRouter(engine(completer, timeout = 2000), enabled = true)

        val done = java.util.concurrent.CountDownLatch(1)
        var result: String? = null

        router.answerAsync(AssistantCommand.Unknown("кто президент Франции"), "кто президент Франции") {
            result = it
            done.countDown()
        }

        assertTrue("ответ должен прийти", done.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals("Макрон.", result)
        assertEquals(1, router.calls)
    }

    @Test
    fun answerAsyncWaitsForModelLoadAfterIdleUnload() {

        // Модель выгружена по простою: вопрос должен дождаться загрузки, а не потеряться.
        val completer = FakeCompleter(loaded = false, answer = "Макрон.")
        val router = LlmRouter(engine(completer, timeout = 2000), enabled = true)
        router.modelPath = "/models/q.gguf"

        val done = java.util.concurrent.CountDownLatch(1)
        var result: String? = null

        router.answerAsync(AssistantCommand.Unknown("кто президент Франции"), "кто президент Франции") {
            result = it
            done.countDown()
        }

        assertTrue("ответ должен прийти после загрузки", done.await(3, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals("Макрон.", result)
        assertTrue("модель должна была подняться", completer.loaded)
    }

    @Test
    fun busyModelDoesNotQueueSecondCall() {

        // Модель «зависла»: первый вызов не уложится в таймаут.
        val completer = FakeCompleter(loaded = true, delayMs = 600)
        val engine = LlamaEngine(completer, timeoutMs = 150, idleTimeoutMs = 10_000)

        assertEquals("", engine.ask("раз"))
        assertEquals(1, completer.completes)

        // Пока натив не вернулся, второй вопрос не ставим в очередь.
        assertEquals("", engine.ask("два"))
        assertEquals("второй вызов не должен уйти в натив", 1, completer.completes)

        // После возврата натива движок снова готов.
        Thread.sleep(700)
        engine.ask("три")
        assertEquals(2, completer.completes)
    }

    @Test
    fun completeStreamReturnsSentences() {

        // Фейк режет готовую строку по . ! ? … \n — три предложения тремя вызовами.
        val completer = FakeCompleter(loaded = true, answer = "Раз. Два. Три.")

        val sentences = mutableListOf<String>()

        val fullText = completer.completeStream("тест", 64) { sentence ->
            sentences.add(sentence)
        }

        assertEquals("Раз. Два. Три.", fullText)
        assertEquals(listOf("Раз.", "Два.", "Три."), sentences)
    }

    @Test
    fun completeStreamHandlesEdgeCases() {

        // Обрыв на полуслове: последний кусок без точки всё равно отдаётся.
        val completer = FakeCompleter(loaded = true, answer = "Это очень большой период. И её появ")

        val sentences = mutableListOf<String>()

        completer.completeStream("тест", 64) { sentence ->
            sentences.add(sentence)
        }

        assertEquals(2, sentences.size)
        assertEquals("Это очень большой период.", sentences[0])
        assertTrue("хвост без точки тоже озвучиваем", sentences[1].startsWith("И её появ"))

        // Пустой ответ — ни одного вызова, пустая строка.
        val empty = FakeCompleter(loaded = true, answer = "")
        val none = mutableListOf<String>()

        assertEquals("", empty.completeStream("тест", 64) { none.add(it) })
        assertTrue("на пустом ответе TTS не дёргаем", none.isEmpty())
    }


    @Test
    fun cleanStreamSentenceCutsTemplateMarkers() {

        // Регрессия: служебные маркеры уезжали в TTS — слушатель слышал
        // «эйм энд» и «эйм старт».
        assertEquals(
            "Привет",
            cleanStreamSentence("<|im_end|> Привет")
        )
        assertEquals(
            "как дела",
            cleanStreamSentence("<|im_start|>user как дела")
        )
        assertEquals(
            "Эверест построен в 1930 году",
            cleanStreamSentence("  <|im_start|>assistant Эверест построен в 1930 году")
        )
        assertEquals("шум", cleanStreamSentence("\u0007шум"))
    }

    @Test
    fun loadProgressIsZeroBeforeLoadAndFullAfter() {

        val completer = FakeCompleter(loaded = false)
        val engine = LlamaEngine(completer, idleTimeoutMs = 10_000)

        assertEquals(0f, engine.loadProgress())

        engine.loadAsync("/models/q.gguf")

        var waited = 0
        while (!engine.isLoaded() && waited < 2000) {
            Thread.sleep(20)
            waited += 20
        }

        assertEquals("загруженная модель — полное кольцо", 1f, engine.loadProgress())
    }

    @Test
    fun ggufArchitectureReadsRealHeader() {

        // Проверка на настоящих GGUF с телефона (если смонтированы): qwen2 грузится,
        // qwen3 — нет, движок обязан отличать их до вызова натива.
        val qwen2 = File("/var/minis/mounts/модели/qwen2.5-3b-q4km.gguf")
        val qwen3 = File("/var/minis/mounts/модели/Qwen3-4B-Q4_K_M.gguf")

        if (qwen2.isFile) {
            val arch2 = LlamaEngine(FakeCompleter(loaded = false), idleTimeoutMs = 10_000)
                .ggufArchitecture(qwen2.absolutePath)
            assertEquals("qwen2", arch2)
            assertTrue(
                "qwen2 поддерживается движком",
                "qwen2" in LlamaEngine.SUPPORTED_ARCHITECTURES
            )
        }

        if (qwen3.isFile) {
            val arch3 = LlamaEngine(FakeCompleter(loaded = false), idleTimeoutMs = 10_000)
                .ggufArchitecture(qwen3.absolutePath)
            assertEquals("qwen3", arch3)
            assertFalse(
                "qwen3 не поддерживается нативной libjllama.so",
                "qwen3" in LlamaEngine.SUPPORTED_ARCHITECTURES
            )
        }
    }
}
