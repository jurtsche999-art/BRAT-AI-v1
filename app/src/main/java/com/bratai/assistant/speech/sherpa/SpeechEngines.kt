package com.bratai.assistant.speech.sherpa

import android.content.Context

// Один движок на приложение. Раньше MainActivity, SpeechScreen и UnderstandingCheckScreen
// держали по своему SherpaRecognizerEngine — при открытии экрана поднималась вторая
// onnx-сессия (~сотни МБ), а Piper в «Голосе» не освобождался вовсе.
// Создание — один раз по требованию, освобождение — только владельцем
// (MainActivity.onDestroy); экраны движок берут и не отпускают.
class SharedEngine<T : Any>(private val destroy: (T) -> Unit) {

    private val lock = Any()

    @Volatile private var value: T? = null

    val isCreated: Boolean get() = value != null

    // Второй вызов с любой фабрикой возвращает тот же объект — фабрика не вызывается.
    fun get(create: () -> T): T = synchronized(lock) {
        value ?: create().also { value = it }
    }

    fun release() {

        val old = synchronized(lock) {
            val current = value
            value = null
            current
        }

        old?.let(destroy)
    }
}

object SpeechEngines {

    // Контекст — только application: движок живёт дольше любой Activity.
    private val recognizer = SharedEngine<SherpaRecognizerEngine> { it.releaseModel() }

    private val piper = SharedEngine<PiperTtsEngine> { it.release() }

    fun recognizer(context: Context): SherpaRecognizerEngine =
        recognizer.get { SherpaRecognizerEngine(context.applicationContext) }

    // Колбэки — у первого создавшего (MainActivity); экранам достаточно пустых.
    fun piper(
        context: Context,
        onInitResult: (Boolean) -> Unit = {},
        onSpeakDone: () -> Unit = {}
    ): PiperTtsEngine = piper.get {
        PiperTtsEngine(
            context.applicationContext,
            VoiceRepository(context.applicationContext),
            onInitResult,
            onSpeakDone
        )
    }

    // Только владелец — MainActivity.onDestroy. Экраны этого не зовут.
    fun release() {
        recognizer.release()
        piper.release()
    }
}
