package com.bratai.assistant.llm

// Прослойка между нами и нативной llama.cpp: в тестах подменяется фейком,
// поэтому таймаут, выгрузка по простою и роутер проверяются на JVM.
interface LlamaCompleter {

    // Загрузить GGUF. false — не получилось (нет файла, не грузится .so, мало памяти).
    fun load(modelPath: String, threads: Int, contextSize: Int): Boolean

    fun isLoaded(): Boolean

    // Один ответ на промпт. Блокирующий вызов, максимум maxTokens токенов.
    fun complete(prompt: String, maxTokens: Int): String

    // Отдаёт готовые ПРЕДЛОЖЕНИЯ по мере генерации. Возвращает полный текст.
    // onSentence вызывается из того же (фонового) потока, что и completeStream().
    fun completeStream(prompt: String, maxTokens: Int, onSentence: (String) -> Unit): String

    // Ответ строго по JSON-схеме (грамматика llama.cpp): для модели-парсера.
    // Схема null — обычный свободный ответ.
    fun completeJson(prompt: String, maxTokens: Int, schema: String?): String = complete(prompt, maxTokens)

    fun unload()

    // Прогресс загрузки 0..1. Фейки в тестах и нативная llama.cpp процентов не дают —
    // значение по умолчанию «ноль», а кольцо на экране крутится по времени.
    fun loadProgress(): Float = 0f
}

// Чистка куска стрима перед озвучкой: маркеры шаблона и роли чата в TTS не идут
// (Q3/Q4 малые модели дописывают диалог: «<|im_end|> <|im_start|>user …» — слушатель
// слышал «эйм энд» и «эйм старт»).
internal fun cleanStreamSentence(text: String): String {

    var s = text

    s = s.replace("\u0007", " ")  // BEL от квантованных моделей

    // Служебные маркеры шаблона — на пробел, затем обрезка по первому «<|@PIPE@».
    s = s.replace("<|im_end|>", " ")
    s = s.replace("<|im_start|>", " ")
    s = s.replace("<|endoftext|>", " ")
    s = s.replace("<|", " ")
    s = s.replace("<｜", " ")
    s = s.replace("</s>", " ").replace("<s>", " ")

    // Роли отдельными словами: «user», «assistant», «system».
    val role = Regex("(^|\\s)(user|assistant|system)(\\s|$)", RegexOption.IGNORE_CASE)
    while (true) {
        val m = role.find(s) ?: break
        s = s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1)
    }

    return s.replace(Regex("\\s+"), " ").trim()
}

// Настоящая llama.cpp через de.kherud:llama 4.2.0 (jar с JNI под Android arm64).
// Библиотека libjllama.so лежит в jniLibs/arm64-v8a и грузится стандартным путём Android.
class NativeLlamaCompleter(
    private val nativeLibraryDir: String?,
    private val onLog: (String) -> Unit = {}
) : LlamaCompleter {

    private var model: de.kherud.llama.LlamaModel? = null

    override fun isLoaded(): Boolean = model != null

    override fun load(modelPath: String, threads: Int, contextSize: Int): Boolean {

        if (model != null) return true

        return try {

            // Библиотека ищется сначала в jniLibs (штатный путь), затем по явному пути.
            if (nativeLibraryDir != null) {
                System.setProperty("de.kherud.llama.lib.path", nativeLibraryDir)
            }

            try {
                System.loadLibrary("jllama")
            } catch (e: UnsatisfiedLinkError) {
                onLog("libjllama.so не загрузилась: ${e.message}")
                return false
            }

            val parameters = de.kherud.llama.ModelParameters()
                .setModel(modelPath)
                .setThreads(threads)
                .setCtxSize(contextSize)

            model = de.kherud.llama.LlamaModel(parameters)
            true

        } catch (e: Throwable) {
            onLog("llama не поднялась: ${e.message}")
            model = null
            false
        }
    }

    override fun completeJson(prompt: String, maxTokens: Int, schema: String?): String {

        val current = model ?: return ""

        return try {
            val parameters = de.kherud.llama.InferenceParameters(prompt)
                .setNPredict(maxTokens)
                .setTemperature(0.1f)
                .setTopP(0.85f)
                .setRepeatPenalty(1.15f)

            if (schema != null) {
                // Грамматика держит ответ в рамках схемы — модель не «уходит» в текст.
                parameters.setGrammar(
                    de.kherud.llama.LlamaModel.jsonSchemaToGrammar(schema)
                )
            }

            current.complete(parameters).trim()
        } catch (e: Throwable) {
            onLog("llama json: ${e.message}")
            ""
        }
    }

    override fun complete(prompt: String, maxTokens: Int): String {

        val current = model ?: return ""

        return try {
            val parameters = de.kherud.llama.InferenceParameters(prompt)
                .setNPredict(maxTokens)
                .setTemperature(0.1f)
                .setTopP(0.85f)
                .setRepeatPenalty(1.15f)

            current.complete(parameters).trim()
        } catch (e: Throwable) {
            onLog("llama не ответила: ${e.message}")
            ""
        }
    }

    // Самое раннее появление шаблонного хвоста в буфере или -1.
    // Малые кванты не закрывают реплику и начинают следующий ход диалога:
    // «...1930 году<|im_end|> <|im_start|>user когда построена...» — после маркера
    // продолжать бессмысленно, генерацию останавливаем.
    private fun templateTailIndex(buffer: CharSequence): Int {

        var index = buffer.indexOf("<|")

        listOf("<|im_end|>", "<|im_start|>", "<|endoftext|>", "</s>", "<s>").forEach { marker ->
            val at = buffer.indexOf(marker)
            if (at >= 0 && (index < 0 || at < index)) index = at
        }

        // Роль с новой строки без маркера — тоже переход к чужой реплике.
        Regex("\\n\\s*(user|assistant|system)\\s", RegexOption.IGNORE_CASE)
            .find(buffer)?.let { if (it.range.first < index || index < 0) index = it.range.first }

        return index
    }

    override fun completeStream(prompt: String, maxTokens: Int, onSentence: (String) -> Unit): String {

        val current = model ?: return ""

        val builder = StringBuilder()
        val sentenceBuffer = StringBuilder()

        try {
            val parameters = de.kherud.llama.InferenceParameters(prompt)
                .setNPredict(maxTokens)
                .setTemperature(0.1f)
                .setTopP(0.85f)
                .setRepeatPenalty(1.15f)

            // generate() отдаёт текст по токенам — на этом держится стриминг в TTS.
            val tokens = current.generate(parameters)

            for (token in tokens) {
                val tokenText = token.text
                builder.append(tokenText)
                sentenceBuffer.append(tokenText)

                // Шаблон полез дальше ответа: отдаём что было до маркера и стоп.
                val tail = templateTailIndex(sentenceBuffer)
                if (tail >= 0) {
                    val sentence = cleanStreamSentence(sentenceBuffer.substring(0, tail)).trim()
                    if (sentence.isNotEmpty()) {
                        onSentence(sentence)
                    }
                    sentenceBuffer.setLength(0)
                    break
                }

                // Знак конца предложения — кусок можно озвучивать.
                val lastChar = tokenText.lastOrNull() ?: ' '
                if (lastChar == '.' || lastChar == '!' || lastChar == '?' ||
                    lastChar == '…' || lastChar == '\n'
                ) {
                    val sentence = cleanStreamSentence(sentenceBuffer.toString()).trim()
                    if (sentence.isNotEmpty()) {
                        onSentence(sentence)
                    }
                    sentenceBuffer.setLength(0)
                } else if (sentenceBuffer.length >= 120) {

                    // Долгий кусок без знака — режем по границе слова.
                    val lastSpace = sentenceBuffer.lastIndexOf(' ')
                    if (lastSpace > 0) {
                        val sentence = cleanStreamSentence(sentenceBuffer.substring(0, lastSpace)).trim()
                        if (sentence.isNotEmpty()) {
                            onSentence(sentence)
                        }
                        sentenceBuffer.delete(0, lastSpace + 1)
                    } else {
                        val sentence = cleanStreamSentence(sentenceBuffer.toString()).trim()
                        if (sentence.isNotEmpty()) {
                            onSentence(sentence)
                        }
                        sentenceBuffer.setLength(0)
                    }
                }
            }

            // Остаток без знака конца тоже озвучиваем (обрыв на полуслове — не тихо же).
            val remaining = cleanStreamSentence(sentenceBuffer.toString()).trim()
            if (remaining.isNotEmpty()) {
                onSentence(remaining)
            }

            return builder.toString().trim()

        } catch (e: Throwable) {
            onLog("llama stream error: ${e.message}")

            val remaining = cleanStreamSentence(sentenceBuffer.toString()).trim()
            if (remaining.isNotEmpty()) {
                onSentence(remaining)
            }

            return builder.toString().trim()
        }
    }

    override fun unload() {

        try {
            model?.close()
        } catch (e: Exception) {
            onLog("выгрузка llama: ${e.message}")
        } finally {
            model = null
        }
    }
}
