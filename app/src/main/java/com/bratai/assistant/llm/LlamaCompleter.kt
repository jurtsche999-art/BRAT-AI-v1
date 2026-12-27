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

    fun unload()

    // Прогресс загрузки 0..1. Фейки в тестах и нативная llama.cpp процентов не дают —
    // значение по умолчанию «ноль», а кольцо на экране крутится по времени.
    fun loadProgress(): Float = 0f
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

    override fun complete(prompt: String, maxTokens: Int): String {

        val current = model ?: return ""

        return try {
            val parameters = de.kherud.llama.InferenceParameters(prompt)
                .setNPredict(maxTokens)
                .setTemperature(0.3f)
                .setTopP(0.9f)

            current.complete(parameters).trim()
        } catch (e: Throwable) {
            onLog("llama не ответила: ${e.message}")
            ""
        }
    }

    override fun completeStream(prompt: String, maxTokens: Int, onSentence: (String) -> Unit): String {
        val current = model ?: return ""

        val builder = StringBuilder()
        val sentenceBuffer = StringBuilder()

        try {
            val parameters = de.kherud.llama.InferenceParameters(prompt)
                .setNPredict(maxTokens)
                .setTemperature(0.3f)
                .setTopP(0.9f)

            // use generate() which returns an iterable of tokens
            val tokens = current.generate(parameters)
            var tokenCount = 0

            for (token in tokens) {
                tokenCount++
                val tokenText = token.text
                builder.append(tokenText)
                sentenceBuffer.append(tokenText)

                // Check for sentence delimiters: . ! ? … \n
                val lastChar = tokenText.lastOrNull() ?: ' '
                if (lastChar == '.' || lastChar == '!' || lastChar == '?' || lastChar == '…' || lastChar == '\n') {
                    val sentence = cleanStreamSentence(sentenceBuffer.toString()).trim()
                    if (sentence.isNotEmpty()) {
                        onSentence(sentence)
                    }
                    sentenceBuffer.clear()
                } else if (sentenceBuffer.length >= 120) {
                    // If we have more than 120 chars without a sentence delimiter, cut by word
                    val lastSpace = sentenceBuffer.lastIndexOf(' ')
                    if (lastSpace > 0) {
                        val sentence = cleanStreamSentence(sentenceBuffer.substring(0, lastSpace)).trim()
                        if (sentence.isNotEmpty()) {
                            onSentence(sentence)
                        }
                        sentenceBuffer.delete(0, lastSpace)
                    } else {
                        // No space found, cut at 120 chars anyway
                        val sentence = cleanStreamSentence(sentenceBuffer.toString()).trim()
                        if (sentence.isNotEmpty()) {
                            onSentence(sentence)
                        }
                        sentenceBuffer.clear()
                    }
                }
            }

            // Send any remaining text
            val remaining = cleanStreamSentence(sentenceBuffer.toString()).trim()
            if (remaining.isNotEmpty()) {
                onSentence(remaining)
            }

            return builder.toString().trim()

        } catch (e: Throwable) {
            onLog("llama stream error: ${e.message}")

            // Send remaining if any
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
    // Очистка строки от служебных маркеров и ролей для стриминга в TTS.
    private fun cleanStreamSentence(text: String): String {
        var s = text
        s = s.replace("\u0007", " ")
        s = s.replace("\n", "")
        return s.trim()
    }
}
