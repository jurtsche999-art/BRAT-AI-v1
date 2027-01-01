package com.bratai.assistant.speech.sherpa

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.bratai.assistant.speech.SpeechEngine
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

// Распознавание: одна вшитая модель GigaAM-v3 + Silero VAD (задание 01.01.27).
//
// Схема одна, без вариантов:
//   микрофон 16 кГц → Silero VAD → накопление фразы до тишины → GigaAM (offline) → текст
//
// Всё в одном потоке по кадрам 100 мс: VAD кормим кадр, он говорит «речь/тишина»,
// при тишине закрываем фразу и распознаём её целиком (модель offline — так и надо).
//
// Модель копируется из assets в filesDir при первом запуске (в фоне), после этого
// лежит готовой. Нет файла — «Модель не загружена», микрофон не запускается.
//
// Что убрано по заданию: zipformer, hotwords, bpe_vocab, t-one, скачивание моделей,
// два варианта распознавателя, ANR-загрузка на главном потоке.
class SherpaRecognizerEngine(private val context: Context) : SpeechEngine {

    companion object {

        const val SAMPLE_RATE = 16000

        // Кадр записи: 100 мс. VAD silero ждёт окно 512 семплов, отдаём ему каждый кадр.
        const val FRAME_MS = 100

        // Пауза после речи закрывает фразу.
        const val SILENCE_MS = 600

        // Дольше этого одну фразу не держим (защита памяти).
        const val MAX_PHRASE_MS = 20_000
    }

    private var recognizer: OfflineRecognizer? = null
    private var vad: Vad? = null

    private var session: Any? = null
    private var worker: Thread? = null

    @Volatile private var running = false
    @Volatile private var released = false

    // Один флаг загрузки: повторный тап не начинает вторую.
    @Volatile private var loading = false

    @Volatile private var loadStartedAt = 0L
    @Volatile private var loadError = ""

    private var loader: Thread? = null
    private var recorder: AudioRecord? = null

    // Папка модели: files/models/gigaam (скачивается по кнопке, задание 01.01.27).
    private fun modelDir(): File = File(File(context.filesDir, "models"), GigaModel.DIR)

    override fun isAvailable(): Boolean = GigaModel.isReady(modelDir())

    // Путь к модели — для журнала и сообщений.
    fun modelPath(): String = GigaModel.onnxPath(modelDir())

    // Папка модели (нужна экрану настроек для скачивания/удаления).
    fun modelFolder(): File = modelDir()

    fun isLoading(): Boolean = loading

    // Кнопка в настройках должна ждать, пока идёт загрузка или распаковка.
    fun isLoaderBusy(): Boolean = loading

    fun loadError(): String = loadError

    fun isLoaded(): Boolean = recognizer != null

    // Готовит модель и VAD. Никогда на главном потоке: вызывать через loadModelAsync.
    @Synchronized
    private fun loadModelInternal(): Boolean {

        if (recognizer != null) return true
        if (released) return false

        val dir = modelDir()

        if (!GigaModel.isReady(dir)) {
            loadError = "Модель не загружена"
            android.util.Log.w("BRAT", "stt: модели нет (${dir.absolutePath})")
            return false
        }

        android.util.Log.w("BRAT", GigaModel.logLine(dir))

        // Проверка ДО sherpa: «сырой» файл из HF (ai.onnx.ml = 5) валит процесс
        // в нативном коде, Kotlin-catch его не ловит (tombstone_06).
        val reject = ModelCheck.rejectReason(File(dir, GigaModel.ONNX))

        if (reject.isNotEmpty()) {
            loadError = "Модель не подошла: " + reject
            android.util.Log.w("BRAT", "stt: " + loadError)
            return false
        }

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(),
                paraformer = OfflineParaformerModelConfig(),
                // nemo_ctc: sherpa читает vocab_size, subsampling_factor, is_giga_am.
                nemo = OfflineNemoEncDecCtcModelConfig(
                    model = GigaModel.onnxPath(dir)
                ),
                tokens = GigaModel.tokensPath(dir),
                numThreads = 2,
                debug = false,
                modelType = "nemo_ctc",
                // hotwords выключены: у offline-модели граф не строится.
                modelingUnit = "cjkchar",
                bpeVocab = ""
            ),
            decodingMethod = "greedy_search"
        )

        recognizer = try {
            OfflineRecognizer(assetManager = null, config = config)
        } catch (e: Throwable) {
            loadError = "Модель не открылась: ${e.message ?: e.javaClass.simpleName}"
            android.util.Log.w("BRAT", loadError)
            null
        }

        if (recognizer == null) return false

        vad = createVad(dir, GigaModel.VAD)

        return true
    }

    // VAD: тот же silero_vad.onnx, но в файле рядом с моделью.
    private fun createVad(dir: File, name: String): Vad? = try {

        val file = File(dir, name)

        if (!file.isFile) {
            android.util.Log.w("BRAT", "stt: VAD не найден (${file.absolutePath}), работаю по паузам")
            null
        } else {
            Vad(
                assetManager = null,
                config = VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = file.absolutePath,
                        threshold = 0.5f,
                        minSilenceDuration = SILENCE_MS / 1000f,
                        minSpeechDuration = 0.25f,
                        windowSize = 512,
                        maxSpeechDuration = MAX_PHRASE_MS / 1000f
                    ),
                    sampleRate = SAMPLE_RATE,
                    numThreads = 1,
                    debug = false
                )
            )
        }
    } catch (e: Throwable) {
        android.util.Log.w("BRAT", "stt: VAD не поднялся: ${e.message}, работаю по паузам")
        null
    }

    // Фоновая загрузка с прогрессом по времени и лимитом 90 с.
    // onProgress вызывается каждые 2 с: «Загружаю модель (305 МБ)… N с».
    fun loadModelAsync(onReady: (Boolean) -> Unit) {

        if (recognizer != null) {
            Thread({ onReady(true) }, "brat-model-ready").start()
            return
        }

        synchronized(this) {
            if (loading) {
                // Уже грузим: не начинаем вторую, просто ждём.
                Thread({ onReady(isLoaded()) }, "brat-model-wait").start()
                return
            }
            loading = true
            loadStartedAt = System.currentTimeMillis()
        }

        Thread({

            val watchdog = Thread({
                while (loading) {
                    if (System.currentTimeMillis() - loadStartedAt > GigaModel.LOAD_TIMEOUT_MS) {
                        loadError = "Модель не загрузилась за 90 с"
                        loading = false
                        break
                    }
                    Thread.sleep(500)
                }
            }, "brat-model-watchdog").apply { isDaemon = true; start() }

            val ready = try {
                if (System.currentTimeMillis() - loadStartedAt > GigaModel.LOAD_TIMEOUT_MS) false
                else loadModelInternal()
            } catch (e: Throwable) {
                loadError = "Модель не загрузилась: ${e.message}"
                android.util.Log.w("BRAT", loadError)
                false
            }

            loading = false

            try {
                onReady(ready)
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "колбэк загрузки: ${e.message}")
            }

        }, "brat-model-load").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun releaseModel() {

        released = true
        stop()

        recognizer?.release()
        recognizer = null

        vad?.release()
        vad = null
    }

    @SuppressLint("MissingPermission")
    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        if (running) return

        // Загрузка — только в фоне. Если модель ещё не поднята, стартуем после готовности.
        if (!isLoaded()) {

            if (loading) {
                onError("Загружаю модель…")
                return
            }

            if (!isAvailable()) {
                onError("Модель не загружена")
                return
            }

            onPartial("Загружаю модель…")

            loadModelAsync { ready ->
                if (!ready) onError(loadError.ifEmpty { "Модель не загрузилась" })
                else startListening(onPartial, onFinal, onError)
            }

            return
        }

        val engine = recognizer ?: run {
            onError("Модель не загружена")
            return
        }

        val frameSize = SAMPLE_RATE * FRAME_MS / 1000

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        if (minBuffer <= 0) {
            onError("микрофон недоступен")
            return
        }

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, frameSize * 4)
            )
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "AudioRecord: ${e.message}")
            onError("микрофон недоступен")
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError("микрофон занят")
            return
        }

        val token = Any()
        session = token
        recorder = record
        running = true

        worker = Thread({

            val shortBuffer = ShortArray(frameSize)
            val phrase = ArrayList<Float>()
            var speech = false
            var silenceFrames = 0
            var phraseStartedAt = System.currentTimeMillis()

            try {
                record.startRecording()
                val vadEngine = vad

                while (running && session === token) {

                    val read = record.read(shortBuffer, 0, frameSize)
                    if (read <= 0) {
                        Thread.sleep(10)
                        continue
                    }

                    val floats = FloatArray(read) { shortBuffer[it] / 32768.0f }

                    if (vadEngine == null) {
                        // Без VAD: копим и решаем по ручной остановке (stopListening).
                        phrase.addAll(floats.toList())
                        continue
                    }

                    vadEngine.acceptWaveform(floats)

                    while (!vadEngine.empty()) {
                        val segment = vadEngine.front()
                        phrase.addAll(segment.samples.toList())
                        vadEngine.pop()
                        speech = true
                    }

                    val isSpeech = vadEngine.isSpeechDetected()

                    if (speech) {

                        // Речь уже была: тишина копится во фразе, чтобы модель видела паузу.
                        if (!isSpeech) {
                            phrase.addAll(floats.toList())
                            silenceFrames++
                        } else {
                            silenceFrames = 0
                        }

                        val longSilence = silenceFrames * FRAME_MS >= SILENCE_MS
                        val tooLong = System.currentTimeMillis() - phraseStartedAt > MAX_PHRASE_MS

                        if ((longSilence && phrase.isNotEmpty()) || tooLong) {
                            recognizePhrase(engine, phrase, onFinal, onError)
                            phrase.clear()
                            speech = false
                            silenceFrames = 0
                            phraseStartedAt = System.currentTimeMillis()
                            vadEngine.reset()
                        }
                    }
                }

                // Ручная остановка: остаток фразы тоже распознаём.
                if (phrase.size > SAMPLE_RATE / 2) {
                    recognizePhrase(engine, phrase, onFinal, onError)
                }

            } catch (e: Exception) {
                android.util.Log.w("BRAT", "распознавание: ${e.message}")
                onError("распознавание прервалось")
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
                if (session === token) {
                    session = null
                    running = false
                }
            }

        }, "brat-gigaam-stt").apply { isDaemon = true; start() }
    }

    // Фраза → GigaAM → текст. Время пишем в журнал: «стт: фраза N мс, распознавание M мс».
    private fun recognizePhrase(
        engine: OfflineRecognizer,
        samples: List<Float>,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        val phraseMs = samples.size * 1000L / SAMPLE_RATE
        val startedAt = System.currentTimeMillis()

        try {
            val stream = engine.createStream()
            stream.acceptWaveform(samples.toFloatArray(), SAMPLE_RATE)
            engine.decode(stream)
            val text = engine.getResult(stream).text.trim()
            stream.release()

            val elapsed = System.currentTimeMillis() - startedAt

            android.util.Log.w(
                "BRAT", "stt: фраза $phraseMs мс, распознавание $elapsed мс → \"${text.take(60)}\""
            )

            if (text.isNotEmpty()) onFinal(text)

        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "распознавание фразы: ${e.message}")
            onError("распознавание прервалось")
        }
    }

    override fun stop() {

        running = false
        session = null

        val record = recorder
        recorder = null

        try {
            if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "остановка записи: ${e.message}")
        }

        val thread = worker
        worker = null

        try {
            thread?.join(1500)
        } catch (e: InterruptedException) {
            android.util.Log.w("BRAT", "ожидание потока: ${e.message}")
        }

        if (thread?.isAlive != true) {
            runCatching { record?.release() }
        }
    }
}