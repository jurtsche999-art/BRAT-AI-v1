package com.bratai.assistant.speech.sherpa

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.bratai.assistant.speech.HotwordsProvider
import com.bratai.assistant.speech.SpeechEngine
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
import com.k2fsa.sherpa.onnx.OnlineNeMoCtcModelConfig
import com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineStream
import com.bratai.assistant.speech.sherpa.ModelOnnx
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

// Потоковое распознавание на Sherpa-ONNX (zipformer-small-ru) с hotwords.
// Один сеанс = один startListening; Activity решает, перезапускать ли цикл.
class SherpaRecognizerEngine(private val context: Context) : SpeechEngine {

    companion object {

        const val SAMPLE_RATE = 16000
        const val PARTIAL_INTERVAL_MS = 100L
        const val HOTWORDS_SCORE = 1.5f
        const val HOTWORDS_CACHE = "hotwords.txt"
        const val BPE_VOCAB_ASSET = "bpe_vocab.txt"
        const val BPE_VOCAB_CACHE = "bpe.vocab"

        // Правило 1 из промта: две паузы по 0.6 с — конец фразы.
        fun endpointConfig(): EndpointConfig = EndpointConfig(
            rule1 = EndpointRule(false, 0.6f, 0.0f),
            rule2 = EndpointRule(true, 0.6f, 0.0f),
            rule3 = EndpointRule(false, 0.0f, 20.0f)
        )
    }

    private var recognizer: OnlineRecognizer? = null

    // Offline-распознаватель (T-one / GigaAM) живёт отдельно от streaming.
    private var offlineRecognizer: OfflineRecognizer? = null
    private var offlineMode = false

    // Текущий сеанс. Поток-работник держит свой маркер: если после
    // «тап → стоп → тап за 200 мс» поднялся новый сеанс, старый поток видит
    // чужой маркер и выходит, а не крутится с освобождённым микрофоном.
    private var session: Any? = null

    private var worker: Thread? = null

    @Volatile private var running = false

    @Volatile private var released = false

    private var loader: Thread? = null

    private var recorder: AudioRecord? = null

    private val modelDir: File
        get() = SherpaModelManager(context).modelDir()

    override fun isAvailable(): Boolean {

        val dir = modelDir
        val tokens = File(dir, "tokens.txt").isFile

        if (!tokens) return false

        // zipformer (три файла) или одиночный onnx (T-one/GigaAM).
        val transducer = File(dir, "encoder.onnx").isFile &&
            File(dir, "decoder.onnx").isFile &&
            File(dir, "joiner.onnx").isFile

        if (transducer) return true

        return ModelZip.singleOnnx(dir) != null
    }

    // Загрузка одиночной offline-модели (T-one / GigaAM).
    @Synchronized
    // Загрузка одиночной offline-модели.
    //
    // Тип определяется по имени файла и метаданным (проверено на архивах владельца):
    //   t-one*.onnx   — метаданных нет вовсе → T-one CTC (tone_ctc)
    //   gigaam*.onnx  — нет vocab_size      → через nemo_ctc sherpa делает exit(255)
    //
    // sherpa при неподходящем типе зовёт exit(255) — процесс умирает молча,
    // поэтому проверяем сами и отказываем мягко.
    private fun loadOfflineModel(dir: File, model: File): Boolean {

        val name = model.name.lowercase()

        val isTone = name.startsWith("t-one") || name.startsWith("tone")

        android.util.Log.w(
            "BRAT", "stt: offline-модель ${model.name} в папке ${dir.name}, тип=" +
                if (isTone) "tone_ctc" else "nemo_ctc"
        )

        if (!isTone && !ModelOnnx.metadataHas(model, "vocab_size")) {
            android.util.Log.w(
                "BRAT",
                "stt: у ${model.name} нет vocab_size — nemo_ctc не подойдёт, модель пропущена"
            )
            return false
        }

        val tokens = dir.listFiles { f ->
            f.isFile && f.name.lowercase().contains("tokens") && f.name.endsWith(".txt")
        }?.firstOrNull()

        if (tokens == null) {
            android.util.Log.w("BRAT", "Модель не подошла: нет tokens*.txt")
            return false
        }

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(SAMPLE_RATE, 80, 0.0f),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(),
                paraformer = OfflineParaformerModelConfig(),
                whisper = com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig(),
                fireRedAsr = com.k2fsa.sherpa.onnx.OfflineFireRedAsrModelConfig(),
                moonshine = com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig(),
                // T-one в nemo-конфиг не подходит (нет словаря в метаданных).
                nemo = OfflineNemoEncDecCtcModelConfig(),
                senseVoice = com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig(),
                tokens = tokens.absolutePath,
                numThreads = 2,
                debug = false,
                modelType = if (isTone) "tone_ctc" else "nemo_ctc"
            ),
            decodingMethod = "greedy_search"
        )

        offlineRecognizer = try {
            // assetManager = null → файлы читаются с диска
            OfflineRecognizer(assetManager = null, config = config)
        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "Модель не подошла: ${e.message}")
            null
        }

        offlineMode = offlineRecognizer != null

        if (offlineRecognizer == null) {
            android.util.Log.w("BRAT", "Модель не подошла: ${model.name} не открылась")
        }

        return offlineMode
    }

    // Движок уже поднят (можно слушать без ожидания).
    fun isLoaded(): Boolean = recognizer != null || offlineRecognizer != null

    // Готовит движок (блокирует на время создания onnx-сессии, 1–3 с).
    // Для экранов, где UI готов подождать; для старта Activity — loadModelAsync.
    @Synchronized
    fun loadModel(): Boolean {

        if (recognizer != null) return true
        if (released) return false
        if (!isAvailable()) return false

        val dir = modelDir

        android.util.Log.w(
            "BRAT", "stt: папка=${dir.name}, файлы=" +
                (dir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()).toString()
        )

        // hotwords кодируются BPE-кусками tokens.txt: без modeling_unit="bpe" и
        // словаря sherpa делает _Exit(-1). simple-sentencepiece ждёт ТЕКСТОВЫЙ
        // vocab («кусок оценка» в строке) — protobuf bpe.model из репозитория модели
        // он не читает и молча зовёт exit(-1). Поэтому словарь лежит в assets
        // (bpe_vocab.txt, сгенерирован из bpe.model) и копируется в кэш.
        val bpeVocab = bpeVocabFile()
        val useHotwords = bpeVocab.isFile

        // Одиночный onnx (T-one / GigaAM) — OFFLINE-модель (NeMo EncDec CTC).
        // Раньше её гнали через OnlineRecognizer, и sherpa делала _Exit(-1):
        // приложение вылетало молча. Здесь — отдельный offline-распознаватель.
        val single = ModelZip.singleOnnx(dir)

        if (single != null && !File(dir, "encoder.onnx").isFile) {
            return loadOfflineModel(dir, single)
        }

        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = File(dir, "encoder.onnx").absolutePath,
                decoder = File(dir, "decoder.onnx").absolutePath,
                joiner = File(dir, "joiner.onnx").absolutePath
            ),
            tokens = File(dir, "tokens.txt").absolutePath,
            numThreads = 2,
            // Модель small-ru-vosk-2025-08-16 — zipformer2 (metadata: query_head_dims,
            // value_head_dims, num_heads). С "zipformer" sherpa берёт класс v1, ищет
            // attention_dims и делает _Exit(-1): процесс умирает молча, без краша.
            modelType = "zipformer2",
            modelingUnit = if (useHotwords) "bpe" else "cjkchar",
            bpeVocab = if (useHotwords) bpeVocab.absolutePath else ""
        )

        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(SAMPLE_RATE, 80, 0.0f),
            modelConfig = modelConfig,
            endpointConfig = endpointConfig(),
            enableEndpoint = true,
            // hotwords живут только в modified_beam_search (проверено по исходникам sherpa)
            decodingMethod = "modified_beam_search",
            maxActivePaths = 4,
            hotwordsFile = if (useHotwords) hotwordsFile().absolutePath else "",
            hotwordsScore = HOTWORDS_SCORE
        )

        recognizer = try {
            // assetManager = null → модель читается с диска (filesDir)
            OnlineRecognizer(config = config)
        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "Sherpa не поднялся: ${e.message}")
            null
        }

        return recognizer != null
    }

    // Фоновая загрузка: старт Activity и первый тап не ждут onnx-сессию.
    // Повторный вызов во время загрузки не плодит сессии: ждёт того же результата.
    fun loadModelAsync(onReady: (Boolean) -> Unit) {

        synchronized(this) {
            if (recognizer != null || released || !isAvailable()) {
                val ready = recognizer != null
                Thread({ onReady(ready) }, "brat-sherpa-load").start()
                return
            }
        }

        Thread({
            // Уже грузится — не создаём вторую onnx-сессию, ждём первую.
            synchronized(this) { loader }?.takeIf { it !== Thread.currentThread() }?.join(15_000)
            val ready = try {
                loadModel()
            } catch (e: Throwable) {
                android.util.Log.w("BRAT", "Sherpa фоном: ${e.message}")
                false
            }
            try {
                onReady(ready)
            } catch (e: Exception) {
                android.util.Log.w("BRAT", "колбэк загрузки: ${e.message}")
            }
        }, "brat-sherpa-load").apply {
            isDaemon = true
            synchronized(this@SherpaRecognizerEngine) { loader = this }
            start()
        }
    }

    // Текстовый BPE-словарь из assets — в кэш, движок читает файл с диска.
    private fun bpeVocabFile(): File {

        val target = File(context.cacheDir, BPE_VOCAB_CACHE)

        try {
            val text = context.assets.open(BPE_VOCAB_ASSET).bufferedReader().use { it.readText() }
            if (!target.isFile || target.readText() != text) {
                target.writeText(text)
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "bpe_vocab: ${e.message}")
        }

        return target
    }

    // hotwords из assets/hotwords.txt кладём в кэш: движок читает файл с диска.
    private fun hotwordsFile(): File {

        val target = File(context.cacheDir, HOTWORDS_CACHE)

        try {
            val text = context.assets.open("hotwords.txt").bufferedReader().use { it.readText() }
            val lines = HotwordsProvider.parse(text)

            if (!target.isFile || target.readText() != HotwordsProvider.text(lines)) {
                target.writeText(HotwordsProvider.text(lines))
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "hotwords.txt: ${e.message}")
        }

        return target
    }

    @Synchronized
    fun releaseModel() {

        released = true

        stop()

        recognizer?.release()
        recognizer = null

        offlineRecognizer?.release()
        offlineRecognizer = null
        offlineMode = false
    }

    @SuppressLint("MissingPermission")
    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        if (running) return

        if (!loadModel()) {
            onError(if (isAvailable()) "движок распознавания не поднялся" else "локальная модель не скачана")
            return
        }

        // Offline-модель (T-one / GigaAM): пишем звук и распознаём по остановке.
        if (offlineMode) {
            startListeningOffline(onPartial, onFinal, onError)
            return
        }

        val engine = recognizer ?: run {
            onError("движок распознавания не поднялся")
            return
        }

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )

        if (minBuffer <= 0) {
            onError("микрофон недоступен")
            return
        }

        val bufferSize = minBuffer * 2

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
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

        val sessionStream = try {
            engine.createStream()
        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "createStream: ${e.message}")
            record.release()
            onError("распознаватель не открылся")
            return
        }

        val token = Any()
        session = token
        recorder = record
        running = true

        worker = Thread({

            var lastPartialAt = 0L
            var delivered = ""

            val samples = ShortArray(bufferSize / 2)

            try {
                record.startRecording()

                while (running && session === token) {

                    val read = record.read(samples, 0, samples.size)
                    // После stop() снаружи read() отдаёт ошибку: не жгём ядро холостым циклом.
                    if (read <= 0) {
                        Thread.sleep(10)
                        continue
                    }

                    val floats = FloatArray(read) { samples[it] / 32768.0f }

                    sessionStream.acceptWaveform(floats, SAMPLE_RATE)

                    while (engine.isReady(sessionStream)) {
                        engine.decode(sessionStream)
                    }

                    val text = engine.getResult(sessionStream).text

                    if (engine.isEndpoint(sessionStream)) {

                        if (text.isNotBlank() && text != delivered) {
                            delivered = text
                            onFinal(text.trim())
                        }

                        engine.reset(sessionStream)

                    } else if (text.isNotBlank() && text != delivered) {

                        val now = System.currentTimeMillis()
                        if (now - lastPartialAt >= PARTIAL_INTERVAL_MS) {
                            lastPartialAt = now
                            onPartial(text.trim())
                        }
                    }
                }

                // Остаток фразы при ручной остановке.
                val tail = engine.getResult(sessionStream).text
                if (tail.isNotBlank() && tail != delivered) {
                    onFinal(tail.trim())
                }

            } catch (e: Exception) {
                android.util.Log.w("BRAT", "распознавание: ${e.message}")
                onError("распознавание прервалось")
            } finally {
                try {
                    record.stop()
                } catch (e: Exception) {
                    android.util.Log.w("BRAT", "stop: ${e.message}")
                }
                try {
                    record.release()
                } catch (e: Exception) {
                    android.util.Log.w("BRAT", "release: ${e.message}")
                }
                // Поток сам отпускает поток распознавания и микрофон: освобождать их
                // снаружи, пока worker ещё внутри acceptWaveform, — гонка с падением натива.
                sessionStream.release()
                // Сеанс умер сам (исключение), а не через stop(): снимаем флаг,
                // иначе следующий startListening молча откажет из-за running=true.
                if (session === token) {
                    session = null
                    running = false
                }
            }
        }, "brat-sherpa-stt")

        worker?.start()
    }

    // Запись звука для offline-модели: держим буфер и распознаём после stop().
    private var offlineBuffer: java.io.ByteArrayOutputStream? = null

    private fun startListeningOffline(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                AudioRecord.getMinBufferSize(
                    SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
                ) * 2
            )
        } catch (e: Exception) {
            onError("микрофон недоступен")
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            onError("микрофон занят")
            return
        }

        val buffer = java.io.ByteArrayOutputStream()
        offlineBuffer = buffer

        val token = Any()
        session = token
        recorder = record
        running = true

        onPartial("слушаю…")

        worker = Thread({

            val samples = ShortArray(1600)

            try {
                record.startRecording()

                while (running && session === token) {
                    val read = record.read(samples, 0, samples.size)
                    if (read <= 0) {
                        Thread.sleep(10)
                        continue
                    }

                    // Копим как PCM16: так не теряем точность и не растим память вдвое.
                    var i = 0
                    while (i < read) {
                        val value = samples[i].toInt()
                        buffer.write(value and 0xFF)
                        buffer.write((value shr 8) and 0xFF)
                        i++
                    }
                }

                // Распознаём накопленное одной сессией.
                val bytes = buffer.toByteArray()
                val floats = FloatArray(bytes.size / 2) { index ->
                    val lo = bytes[index * 2].toInt() and 0xFF
                    val hi = bytes[index * 2 + 1].toInt()
                    ((hi shl 8) or lo).toShort() / 32768.0f
                }

                if (floats.size > SAMPLE_RATE / 2) {

                    val stream = offlineRecognizer?.createStream()

                    if (stream != null) {
                        stream.acceptWaveform(floats, SAMPLE_RATE)
                        offlineRecognizer?.decode(stream)
                        val result = offlineRecognizer?.getResult(stream)
                        stream.release()

                        val text = result?.text?.trim().orEmpty()

                        if (text.isNotEmpty()) onFinal(text)
                        else onError("ничего не разобрал")
                    }
                }

            } catch (e: Exception) {
                android.util.Log.w("BRAT", "offline-распознавание: ${e.message}")
                onError("распознавание прервалось")
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
                offlineBuffer = null
                if (session === token) {
                    session = null
                    running = false
                }
            }
        }, "brat-sherpa-offline")

        worker?.start()
    }

    override fun stop() {

        running = false
        session = null

        val record = recorder
        recorder = null

        try {
            if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                // Снимает блокировку read() в worker — тот выходит по running=false.
                record.stop()
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "остановка записи: ${e.message}")
        }

        val thread = worker
        worker = null

        // Ждём поток, но не дольше 1,5 с: дальше он сам отпустит микрофон в finally.
        try {
            thread?.join(1500)
        } catch (e: InterruptedException) {
            android.util.Log.w("BRAT", "ожидание потока: ${e.message}")
        }

        if (thread?.isAlive != true) {
            record?.release()
        }
    }
}
