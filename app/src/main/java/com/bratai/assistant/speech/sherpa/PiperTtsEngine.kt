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

    // initLock держится только на время создания движка (2–3 с): второй
    // вызывающий (прогрев + «Прослушать») ждёт и получает ГОТОВЫЙ движок,
    // а не поднимает вторую onnx-сессию поверх первой.
    private val initLock = Any()

    // engineLock — короткие операции с tts/busy/retire, без ожидания синтеза.
    private val engineLock = Any()

    @Volatile private var tts: OfflineTts? = null

    // Движок, который ждёт освобождения: switchVoice/release пришли, пока worker внутри generate().
    private var retire: OfflineTts? = null

    // Worker сейчас внутри generate()/play() — движок отпускать нельзя.
    private var busy = false

    // Смена голоса в момент прогрева: старый результат никому не нужен.
    @Volatile private var generation = 0

    // Номер реплики: stopNow() во время синтеза делает результат устаревшим.
    @Volatile private var utterance = 0

    @Volatile private var released = false

    @Volatile private var warming = false

    private var player: AudioTrack? = null

    private val queue = TtsQueue(
        speaker = this,
        onError = { message -> android.util.Log.w("BRAT", message) }
    )

    // Прогрев в фоне: первая фраза не ждёт инициализацию 2–3 с.
    fun warmUp() {

        // Прогрев уже идёт — второй поток не нужен (speak() зовёт warmUp без блокировки).
        if (warming || isReady() || released) return

        warming = true

        Thread({
            try {
                val ready = ensureTts()
                onInitResult(ready)
                if (!ready) {
                    android.util.Log.w("BRAT", "Piper не поднялся: нет голоса")
                }
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "Piper прогрев: ${e.message}")
            } finally {
                warming = false
            }
        }, "brat-tts-warmup").start()
    }

    // Блокирующая подготовка (для кнопки «Прослушать» и первого запуска).
    fun prepare(): Boolean = ensureTts()

    fun switchVoice() {
        // Голос сменили — старый движок освобождаем, новый поднимется лениво.
        generation++
        stop()
        synchronized(engineLock) {
            val old = tts
            tts = null
            // Worker ещё синтезирует старым движком: отпустим, когда выйдет (в speakNow).
            if (busy) retire = old ?: retire else old?.release()
        }
    }

    private fun ensureTts(): Boolean {

        synchronized(initLock) {

            // Пока грузили, голос могли сменить — проверяем результат, а не верим ему.
            repeat(2) {

                if (released) return false

                synchronized(engineLock) {
                    val current = tts
                    if (current != null) return true
                }

                val voice = voiceRepository.selectedVoice() ?: return false

                val myGeneration = generation

                val created = try {
                    createTts(voice)
                } catch (e: Throwable) {
                    android.util.Log.w("BRAT", "Piper init: ${e.message}")
                    null
                }

                synchronized(engineLock) {
                    if (!released && myGeneration == generation && tts == null) {
                        tts = created
                    } else {
                        created?.release()
                    }
                }

                if (created == null) return false
            }

            return isReady()
        }
    }

    private fun createTts(voice: VoiceRepository.PiperVoice): OfflineTts {

        val configFromAssets = voice.bundled

        // espeak-ng-data ВСЕГДА с диска (absolute path): из assets путь даёт exit(-1) в sherpa.
        val espeakDir = voiceRepository.ensureEspeakData()

        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = if (configFromAssets) voice.modelPath else voiceRepository.modelFile(voice).absolutePath,
                    tokens = if (configFromAssets) voice.tokensPath else voiceRepository.tokensFile(voice).absolutePath,
                    dataDir = espeakDir.absolutePath
                ),
                // 2 потока давали 13,5 с синтеза на 115 символов. Берём половину ядер
                // (минимум 2, максимум 4): синтез в 2–3 раза быстрее.
                numThreads = (Runtime.getRuntime().availableProcessors() / 2)
                    .coerceIn(2, 4),
                provider = "cpu"
            ),
            maxNumSentences = 1,
            silenceScale = 0.2f
        )

        return if (configFromAssets) {
            // Голос в APK: модель и токены читаем из assets, espeak-данные — с диска.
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

        // Движок и флаг busy берём одной операцией: switchVoice() не отпустит
        // движок между чтением ссылки и началом синтеза.
        val engine = synchronized(engineLock) {
            val current = tts
            busy = current != null
            current
        }

        if (engine == null) {
            // Голос уже сменили/прибрали — реплика тихо пропадает, ждущий не зависнет.
            onSpeakDone()
            return
        }

        val ticket = utterance

        try {

            val startedAt = System.currentTimeMillis()

            val audio = engine.generate(text = text, sid = 0, speed = 1.0f)

            // Пока шёл синтез, пришёл stop()/замена — устаревшую реплику не играем.
            if (ticket == utterance && !released && audio.samples.isNotEmpty()) {

                play(audio.samples, audio.sampleRate)

                android.util.Log.w(
                    "BRAT",
                    "tts: ${text.length} символов, синтез ${System.currentTimeMillis() - startedAt} мс, " +
                        "${audio.samples.size * 1000 / audio.sampleRate} мс звука"
                )
            }

        } finally {

            synchronized(engineLock) {
                busy = false
                // Ждущий освобождения движок: worker вышел из generate — можно.
                retire?.let { waiting ->
                    retire = null
                    waiting.release()
                }
            }

            onSpeakDone()
        }
    }

    override fun stopNow() {

        // Синтез прервать нельзя — но его результат уже никому не нужен.
        utterance++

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

        // Буфер НЕ больше нескольких сотен мс: иначе write() копирует весь клип
        // мгновенно, не ждёт воспроизведения — и stop()/release() в finally
        // обрезают звук через ~15 мс после старта (голос «не звучал»).
        val minBuffer = try {
            AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        } catch (e: Exception) {
            4096
        }
        val bufferBytes = maxOf(8192, if (minBuffer > 0) minBuffer else 4096)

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
            .setBufferSizeInBytes(bufferBytes)
            .build()

        player = track

        try {
            track.play()

            var offset = 0
            while (offset < pcm.size && !released && player === track) {
                val written = track.write(pcm, offset, minOf(2048, pcm.size - offset))
                if (written <= 0) break
                offset += written
            }

            // write() вернулся — данные в буфере, но ещё не проиграны. Ждём, пока
            // голова воспроизведения дойдёт до конца (или stopNow() снаружи).
            val totalFrames = pcm.size
            val deadline = System.currentTimeMillis() + totalFrames * 1000L / sampleRate + 1500L
            while (!released && player === track && System.currentTimeMillis() < deadline) {
                if (track.playbackHeadPosition >= totalFrames) break
                Thread.sleep(20)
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

            // Отпускает только владелец (этот поток): stopNow() лишь просит остановку.
            track.release()
            if (player === track) player = null
        }
    }

    fun release() {

        released = true
        stop()
        generation++
        synchronized(engineLock) {
            val old = tts
            tts = null
            if (busy) {
                // Worker внутри generate(): отпустит в speakNow/finally.
                retire = old ?: retire
            } else {
                old?.release()
            }
        }
    }

    // Проверка готовности голоса без загрузки модели.
    fun voiceInstalled(): Boolean = voiceRepository.selectedVoice()?.let {
        voiceRepository.isInstalled(it)
    } ?: false

    fun sampleDir(): File = voiceRepository.selectedVoice()?.let { voiceRepository.voiceDir(it) }
        ?: File(context.filesDir, "piper")
}
