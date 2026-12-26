package com.bratai.assistant.llm

// Прослойка между нами и нативной llama.cpp: в тестах подменяется фейком,
// поэтому таймаут, выгрузка по простою и роутер проверяются на JVM.
interface LlamaCompleter {

    // Загрузить GGUF. false — не получилось (нет файла, не грузится .so, мало памяти).
    fun load(modelPath: String, threads: Int, contextSize: Int): Boolean

    fun isLoaded(): Boolean

    // Один ответ на промпт. Блокирующий вызов, максимум maxTokens токенов.
    fun complete(prompt: String, maxTokens: Int): String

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