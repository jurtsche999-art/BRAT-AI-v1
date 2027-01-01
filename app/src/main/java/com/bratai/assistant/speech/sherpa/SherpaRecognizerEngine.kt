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
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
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

    // Настройки: какой вариант распознавателя выбран (с hotwords / без).
    private val settings get() = context.getSharedPreferences("brat_settings", Context.MODE_PRIVATE)

    private var recognizer: OnlineRecognizer? = null

    // Offline-распознаватель (GigaAM) живёт отдельно от streaming.
    private var offlineRecognizer: OfflineRecognizer? = null
    private var offlineMode = false

    // t-one — отдельный ONLINE-распознаватель: у него своя частота (8000),
    // fp16-состояние и подкачка краёв фразы нулями.
    private var toneRecognizer: OnlineRecognizer? = null
    private var toneMode = false

    // Текущий сеанс. Поток-работник держит свой маркер: если после
    // «тап → стоп → тап за 200 мс» поднялся новый сеанс, старый поток видит
    // чужой маркер и выходит, а не крутится с освобождённым микрофоном.
    private var session: Any? = null

    private var worker: Thread? = null

    @Volatile private var running = false

    // Для сравнения моделей: момент начала записи и модели — чтобы журнал
    // показывал «сколько миллисекунд от начала фразы до распознанного текста».
    @Volatile private var listenStartedAt = 0L
    @Volatile private var loadedKind = "none"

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
    // Загрузка одиночной модели (t-one / GigaAM).
    //
    // Тип решает SingleModel по метаданным ONNX (см. его комментарий):
    //   t-one         → ONLINE t-one CTC (только там он существует; offline
    //                   nemo_ctc требует vocab_size и зовёт exit(255))
    //   gigaam / nemo → OFFLINE nemo_ctc (vocab_size + subsampling_factor есть)
    //   без метаданных → мягкий отказ, sherpa не зовём (иначе молчаливая смерть)
    private fun loadOfflineModel(dir: File, model: File): Boolean {

        android.util.Log.w(
            "BRAT", "stt: одиночная модель ${model.name} в папке ${dir.name}"
        )

        val tokens = SingleModel.tokensFile(dir)

        if (tokens == null) {
            android.util.Log.w("BRAT", "Модель не подошла: нет tokens*.txt")
            return false
        }

        val keys = ModelOnnx.keys(model)

        val opsets = ModelOnnx.opsets(model)

        android.util.Log.w(
            "BRAT", "stt: opset модели: " +
                (if (opsets.isEmpty()) "нет" else opsets.joinToString(", ") { "${it.domain}=${it.version}" }) +
                "; метаданные: " + (if (keys.isEmpty()) "нет" else keys.sorted().joinToString(", "))
        )

        val decision = SingleModel.decide(model)

        // model_type печатаем ОДНОЙ строкой вместе с веткой (задание 01.01.27):
        // stt: model_type=t-one → ветка=tone, hotwords выключены
        val modelType = ModelOnnx.value(model, ModelOnnx.KEY_MODEL_TYPE)

        android.util.Log.w(
            "BRAT", SingleModel.branchLine(modelType, decision.kind) +
                if (decision.supported) "" else " — " + decision.reason
        )

        if (!decision.supported) {
            android.util.Log.w("BRAT", "Модель не подошла: " + decision.reason)
            return false
        }

        return when (decision.kind) {
            SingleModel.Kind.TONE_ONLINE -> loadToneOnline(dir, model, tokens)
            SingleModel.Kind.NEMO_OFFLINE -> loadNemoOffline(tokens, model)
            SingleModel.Kind.UNSUPPORTED -> false
        }
    }

    // t-one: streaming-распознаватель с fp16-состоянием (online-t-one-ctc-model.cc).
    // Отдельный экземпляр OnlineRecognizer, чтобы zipformer не мешал.
    @Synchronized
    private fun loadToneOnline(dir: File, model: File, tokens: File): Boolean {

        val sampleRate = sampleRateFromMetadata(model)

        toneRecognizer = try {
            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate, 80, 0.0f),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(),
                    paraformer = OnlineParaformerModelConfig(),
                    zipformer2Ctc = OnlineZipformer2CtcModelConfig(),
                    neMoCtc = OnlineNeMoCtcModelConfig(),
                    // Имя поля в Kotlin-обёртке sherpa — toneCtc (не t_one_ctc: так называется
                    // флаг в C++). См. OnlineModelConfig.kt AAR 1.12.13.
                    toneCtc = OnlineToneCtcModelConfig(model = model.absolutePath),
                    tokens = tokens.absolutePath,
                    numThreads = 2,
                    debug = true,
                    // t_one_ctc есть в списке типов только у online-распознавателя
                    // (online-model-config.cc: t_one_ctc.Register) — задаём, чтобы
                    // sherpa не определяла тип по файлу и не звала exit(255).
                    modelType = "t_one_ctc",
                    modelingUnit = "cjkchar",
                    bpeVocab = ""
                ),
                endpointConfig = endpointConfig(),
                enableEndpoint = true,
                decodingMethod = "greedy_search"
            )
            // assetManager = null → файлы читаются с диска
            OnlineRecognizer(config = config)
        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "Модель не подошла: t-one ${e.message}")
            null
        }

        toneMode = toneRecognizer != null

        if (!toneMode) {
            android.util.Log.w("BRAT", "Модель не подошла: t-one не открылась")
        } else {
            android.util.Log.w("BRAT", "stt: t-one онлайн поднят, sample_rate=$sampleRate")
        }

        return toneMode
    }

    // GigaAM через offline nemo_ctc: vocab_size и subsampling_factor прочитаны
    // заранее, поэтому sherpa exit(255) не сделает.
    @Synchronized
    private fun loadNemoOffline(tokens: File, model: File): Boolean {

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(SAMPLE_RATE, 80, 0.0f),
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(),
                paraformer = OfflineParaformerModelConfig(),
                whisper = com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig(),
                fireRedAsr = com.k2fsa.sherpa.onnx.OfflineFireRedAsrModelConfig(),
                moonshine = com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig(),
                // Путь к модели ОБЯЗАТЕЛЕН: пустой конфиг давал «Please provide a model».
                nemo = OfflineNemoEncDecCtcModelConfig(model = model.absolutePath),
                senseVoice = com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig(),
                tokens = tokens.absolutePath,
                numThreads = 2,
                debug = false,
                modelType = "nemo_ctc"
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
        } else {
            android.util.Log.w("BRAT", "stt: gigaam/nemo offline поднята")
        }

        return offlineMode
    }

    // Частота из метаданных t-one (в официальной модели 8000, а не 16000).
    // Микрофон отдаёт 16000: частоту передаём и в FeatureConfig, и в acceptWaveform —
    // sherpa ресемплит сама.
    private fun sampleRateFromMetadata(model: File): Int {

        val value = ModelOnnx.value(model, ModelOnnx.KEY_SAMPLE_RATE).trim().toIntOrNull() ?: 0
        return if (value in 4000..48000) value else 8000
    }

    // t-one: streaming CTC, fp16-состояние. Перед речью sherpa ждёт 300 мс нулей,
    // после речи — 600 мс и прокрутку декодера до конца
    // (пример sherpa: StreamingDecodeFileToneCtc.java).
    @SuppressLint("MissingPermission")
    private fun startListeningTone(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        val engine = toneRecognizer ?: run {
            onError("движок распознавания не поднялся")
            return
        }

        val modelFile = SingleModel.singleOnnx(modelDir)
        val sampleRate = if (modelFile != null) sampleRateFromMetadata(modelFile) else 8000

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
            android.util.Log.w("BRAT", "createStream t-one: ${e.message}")
            record.release()
            onError("распознаватель не открылся")
            return
        }

        // Левый край: 300 мс тишины, иначе первый кадр теряется.
        sessionStream.acceptWaveform(SingleModel.toneLeftPadding(sampleRate), sampleRate)

        val token = Any()
        session = token
        recorder = record
        running = true
        listenStartedAt = System.currentTimeMillis()

        worker = Thread({

            var lastPartialAt = 0L
            var delivered = ""
            val samples = ShortArray(bufferSize / 2)

            try {
                record.startRecording()

                while (running && session === token) {

                    val read = record.read(samples, 0, samples.size)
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

                    if (text.isNotBlank() && text != delivered) {
                        val now = System.currentTimeMillis()
                        if (now - lastPartialAt >= PARTIAL_INTERVAL_MS) {
                            lastPartialAt = now
                            delivered = text
                            onPartial(text.trim())
                        }
                    }
                }

                // Правый край: 600 мс нулей и прокрутка декодера до конца.
                sessionStream.acceptWaveform(SingleModel.toneRightPadding(sampleRate), sampleRate)

                while (engine.isReady(sessionStream)) {
                    engine.decode(sessionStream)
                }

                val tail = engine.getResult(sessionStream).text.trim()

                android.util.Log.w(
                    "BRAT", "stt: время распознавания ${System.currentTimeMillis() - listenStartedAt} мс " +
                        "(t-one, '${tail.take(40)}')"
                )

                if (tail.isNotEmpty() && tail != delivered) {
                    onFinal(tail)
                }
                // Пустой результат — не ошибка: приложение само скажет «не расслышал»,
                // а пометка «распознавание прервалось» путала владельца.

            } catch (e: Exception) {
                android.util.Log.w("BRAT", "t-one: ${e.message}")
                onError("распознавание прервалось")
            } finally {
                runCatching { record.stop() }
                runCatching { record.release() }
                sessionStream.release()
                if (session === token) {
                    session = null
                    running = false
                }
            }
        }, "brat-sherpa-tone")

        worker?.start()
    }

    // Вариант распознавателя: «hotwords» или «plain» (после отказа горячих слов).
    fun variantName(): String =
        SafeSherpa.variant(settings.getString(SafeSherpa.KEY_VARIANT, null))

    // Вернуть попытку с hotwords (например, после обновления словаря).
    fun resetVariant() {
        settings.edit().putString(SafeSherpa.KEY_VARIANT, SafeSherpa.VARIANT_HOTWORDS).apply()
    }

    // Движок уже поднят (можно слушать без ожидания).
    fun isLoaded(): Boolean = recognizer != null || offlineRecognizer != null || toneRecognizer != null

    // Готовит движок (блокирует на время создания onnx-сессии, 1–3 с).
    // Для экранов, где UI готов подождать; для старта Activity — loadModelAsync.
    @Synchronized
    fun loadModel(): Boolean {

        if (isLoaded()) return true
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

        // Вариант распознавателя: с hotwords или без (см. SafeSherpa).
        // Без hotwords zipformer работает так же, но не падает от «горячих слов».
        val variant = SafeSherpa.variant(settings.getString(SafeSherpa.KEY_VARIANT, null))
        val withHotwords = useHotwords && variant == SafeSherpa.VARIANT_HOTWORDS

        android.util.Log.w(
            "BRAT", "stt: вариант=$variant, bpe_vocab=${bpeVocab.isFile}, " +
                "hotwords=${if (withHotwords) hotwordsFile().length() else 0} байт"
        )

        // Одиночный onnx (t-one / GigaAM): тип решает SingleModel по метаданным —
        // t-one только в streaming-распознавателе, gigaam в offline nemo_ctc.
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
            modelingUnit = if (withHotwords) "bpe" else "cjkchar",
            bpeVocab = if (withHotwords) bpeVocab.absolutePath else ""
        )

        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(SAMPLE_RATE, 80, 0.0f),
            modelConfig = modelConfig,
            endpointConfig = endpointConfig(),
            enableEndpoint = true,
            // hotwords живут только в modified_beam_search (проверено по исходникам sherpa)
            decodingMethod = "modified_beam_search",
            maxActivePaths = 4,
            hotwordsFile = if (withHotwords) hotwordsFile().absolutePath else "",
            hotwordsScore = HOTWORDS_SCORE
        )

        // 1. Выбранный вариант (обычно с hotwords).
        val loaded = try {
            // assetManager = null → модель читается с диска (filesDir)
            OnlineRecognizer(config = config)
        } catch (e: Throwable) {
            android.util.Log.w("BRAT", "Sherpa не поднялся (вариант=$variant): ${e.message}")
            null
        }

        // 2. Не поднялся — повторяем БЕЗ hotwords: это режим не может упасть на
        //    кодировке горячих слов. Выбор запоминаем, чтобы впредь грузить сразу его.
        recognizer = loaded ?: run {

            if (!withHotwords) return@run null

            android.util.Log.w("BRAT", "stt: hotwords не подошли — вариант без hotwords")
            settings.edit().putString(SafeSherpa.KEY_VARIANT, SafeSherpa.VARIANT_PLAIN).apply()

            try {
                val plain = config.copy(
                    modelConfig = config.modelConfig.copy(
                        modelingUnit = "cjkchar",
                        bpeVocab = ""
                    ),
                    hotwordsFile = "",
                    hotwordsScore = 0.0f
                )
                OnlineRecognizer(config = plain)
            } catch (e: Throwable) {
                android.util.Log.w("BRAT", "Sherpa не поднялся без hotwords: ${e.message}")
                null
            }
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

        toneRecognizer?.release()
        toneRecognizer = null
        toneMode = false
    }

    @SuppressLint("MissingPermission")
    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        if (running) return

        // t-one поднимается отдельной веткой: свой распознаватель, частота и паддинги.
        if (toneMode) {
            startListeningTone(onPartial, onFinal, onError)
            return
        }

        // Загрузка модели НИКОГДА на UI-потоке: 137 МБ onnx поднимаются секунды, а
        // на главном потоке это ANR (задание 01.01.27). Если движок не поднят —
        // грузим в фоне и стартуем после готовности.
        if (!loadModelAsyncInternal(onPartial, onFinal, onError)) return

        // Offline-модель (GigaAM): пишем звук и распознаём по остановке.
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
        listenStartedAt = System.currentTimeMillis()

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

                android.util.Log.w(
                    "BRAT", "stt: время распознавания ${System.currentTimeMillis() - listenStartedAt} мс " +
                        "(zipformer, '${tail.take(40)}')"
                )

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

    // Неблокирующая подготовка движка: true — можно запускать сразу,
    // false — загрузка идёт в фоне, старт произойдёт из колбэка.
    private fun loadModelAsyncInternal(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ): Boolean {

        if (isLoaded()) return true

        if (released || !isAvailable()) {
            onError(if (isAvailable()) "движок распознавания не поднялся" else "локальная модель не скачана")
            return false
        }

        loadModelAsync { ready ->
            if (!ready) {
                onError("движок распознавания не поднялся")
            } else {
                startListening(onPartial, onFinal, onError)
            }
        }

        return false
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
        listenStartedAt = System.currentTimeMillis()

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

                        android.util.Log.w(
                            "BRAT", "stt: время распознавания ${System.currentTimeMillis() - listenStartedAt} мс " +
                                "(gigaam/nemo, '${text.take(40)}')"
                        )

                        if (text.isNotEmpty()) onFinal(text)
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
