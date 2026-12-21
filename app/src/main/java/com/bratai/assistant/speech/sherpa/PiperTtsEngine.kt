package com.bratai.assistant.speech.sherpa

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.bratai.assistant.speech.TtsEngine
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

// Живой голос: Piper (VITS) через sherpa-onnx + воспроизведение AudioTrack.
// Генерация идёт в фоновом потоке очереди TtsQueue — UI не ждёт.
class PiperTtsEngine(
    private val context: Context,
    private val voiceRepository: VoiceRepository,
    private val onInitResult: (Boolean) -> Unit = {},
    private val onSpeakDone: () -> Unit = {}
) : TtsEngine, TtsSpeaker {

    private var tts: OfflineTts? = null

    private var player: AudioTrack? = null

    @Volatile private var released = false

    @Volatile private var warming = false

    private val queue = TtsQueue(
        speaker = this,
        onError = { message -> android.util.Log.w("BRAT", message) }
    )

    // Прогрев в фоне: первая фраза не ждёт инициализацию 2–3 с.
    fun warmUp() {

        // Прогрев уже идёт — второй поток не нужен (speak() зовёт warmUp без блокировки).
        if (warming || tts != null || released) return

        warming = true

        Thread({
            try {
                val ready = ensureTts()
                onInitResult(ready)
                if (!ready) {
                    android.util.Log.w("BRAT", "Piper не поднялся: нет голоса")
                }
            } finally {
                warming = false
            }
        }, "brat-tts-warmup").start()
    }

    // Блокирующая подготовка (для кнопки «Прослушать» и первого запуска).
    fun prepare(): Boolean = ensureTts()

    fun switchVoice() {
        // Голос сменили — старый движок освобождаем, новый поднимется лениво.
        stop()
        tts?.release()
        tts = null
    }

    private fun ensureTts(): Boolean {

        if (released) return false
        if (tts != null) return true

        val voice = voiceRepository.selectedVoice() ?: return false

        return try {
            tts = createTts(voice)
            true
        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "Piper init: ${e.message}")
            false
        }
    }

    private fun createTts(voice: VoiceRepository.PiperVoice): OfflineTts {

        val configFromAssets = voice.bundled

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = if (configFromAssets) voice.modelPath else voiceRepository.modelFile(voice).absolutePath,
                    tokens = if (configFromAssets) voice.tokensPath else voiceRepository.tokensFile(voice).absolutePath,
                    dataDir = if (configFromAssets) voice.dataDirPath else voiceRepository.dataDir(voice).absolutePath
                ),
                numThreads = 2,
                provider = "cpu"
            ),
            maxNumSentences = 1,
            silenceScale = 0.2f
        )

        return if (configFromAssets) {
            // Голос в APK: читаем прямо из assets, диск не тратим.
            OfflineTts(assetManager = context.assets, config = config)
        } else {
            OfflineTts(config = config)
        }
    }

    override fun isReady(): Boolean = tts != null && !released

    override fun speak(text: String, queueAdd: Boolean) {

        if (!isReady()) {
            // Голос ещё не поднят: не блокируем вызывающий поток (это может быть UI),
            // греем в фоне, а вызывающий до тех пор честно идёт в системный голос.
            warmUp()
            return
        }

        queue.speak(text, queueAdd)
    }

    override fun stop() {
        queue.stop()
    }

    // --- TtsSpeaker ---

    override fun speakNow(text: String) {

        val engine = tts ?: return

        val startedAt = System.currentTimeMillis()

        val audio = engine.generate(text = text, sid = 0, speed = 1.0f)

        if (audio.samples.isEmpty()) {
            onSpeakDone()
            return
        }

        play(audio.samples, audio.sampleRate)

        android.util.Log.w(
            "BRAT",
            "tts: ${text.length} символов, синтез ${System.currentTimeMillis() - startedAt} мс, " +
                "${audio.samples.size * 1000 / audio.sampleRate} мс звука"
        )

        onSpeakDone()
    }

    override fun stopNow() {

        try {
            player?.pause()
            player?.flush()
            player?.stop()
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "AudioTrack stop: ${e.message}")
        } finally {
            player?.release()
            player = null
        }
    }

    private fun play(samples: FloatArray, sampleRate: Int) {

        val pcm = ShortArray(samples.size) { index ->
            val value = (samples[index] * 32767f).toInt().coerceIn(-32768, 32767)
            value.toShort()
        }

        val bytes = pcm.size * 2

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(bytes, 4096))
            .build()

        player = track

        try {
            track.play()

            var offset = 0
            while (offset < pcm.size && !released) {
                val written = track.write(pcm, offset, minOf(2048, pcm.size - offset))
                if (written <= 0) break
                offset += written
            }

        } catch (e: Exception) {
            // track уже мог быть освобождён из stopNow() при замене реплики.
            android.util.Log.w("BRAT", "AudioTrack play: ${e.message}")
        } finally {
            try {
                track.stop()
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "AudioTrack finish: ${e.message}")
            }

            track.release()
            if (player === track) player = null
        }
    }

    fun release() {

        released = true
        stop()
        tts?.release()
        tts = null
    }

    // Проверка готовности голоса без загрузки модели.
    fun voiceInstalled(): Boolean = voiceRepository.selectedVoice()?.let {
        voiceRepository.isInstalled(it)
    } ?: false

    fun sampleDir(): File = voiceRepository.selectedVoice()?.let { voiceRepository.voiceDir(it) }
        ?: File(context.filesDir, "piper")
}