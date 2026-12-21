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

        // Правило 1 из промта: две паузы по 0.6 с — конец фразы.
        fun endpointConfig(): EndpointConfig = EndpointConfig(
            rule1 = EndpointRule(false, 0.6f, 0.0f),
            rule2 = EndpointRule(true, 0.6f, 0.0f),
            rule3 = EndpointRule(false, 0.0f, 20.0f)
        )
    }

    private var recognizer: OnlineRecognizer? = null
    private var stream: OnlineStream? = null

    private var worker: Thread? = null

    @Volatile private var running = false

    private var recorder: AudioRecord? = null

    private val modelDir: File
        get() = SherpaModelManager(context).modelDir()

    override fun isAvailable(): Boolean {

        val dir = modelDir

        return File(dir, "encoder.onnx").isFile &&
            File(dir, "decoder.onnx").isFile &&
            File(dir, "joiner.onnx").isFile &&
            File(dir, "tokens.txt").isFile
    }

    // Готовит движок. true — можно слушать.
    fun loadModel(): Boolean {

        if (recognizer != null) return true
        if (!isAvailable()) return false

        val dir = modelDir

        val modelConfig = OnlineModelConfig(
            transducer = OnlineTransducerModelConfig(
                encoder = File(dir, "encoder.onnx").absolutePath,
                decoder = File(dir, "decoder.onnx").absolutePath,
                joiner = File(dir, "joiner.onnx").absolutePath
            ),
            tokens = File(dir, "tokens.txt").absolutePath,
            numThreads = 2,
            modelType = "zipformer"
        )

        val config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(SAMPLE_RATE, 80, 0.0f),
            modelConfig = modelConfig,
            endpointConfig = endpointConfig(),
            enableEndpoint = true,
            // hotwords живут только в modified_beam_search (проверено по исходникам sherpa)
            decodingMethod = "modified_beam_search",
            maxActivePaths = 4,
            hotwordsFile = hotwordsFile().absolutePath,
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

    fun releaseModel() {

        stop()
        recognizer?.release()
        recognizer = null
    }

    @SuppressLint("MissingPermission")
    override fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        if (running) return

        if (!loadModel()) {
            onError("локальная модель не скачана")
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

        val session = engine.createStream()
        stream = session
        recorder = record
        running = true

        worker = Thread({

            var lastPartialAt = 0L
            var delivered = ""

            val samples = ShortArray(bufferSize / 2)

            try {
                record.startRecording()

                while (running) {

                    val read = record.read(samples, 0, samples.size)
                    if (read <= 0) continue

                    val floats = FloatArray(read) { samples[it] / 32768.0f }

                    session.acceptWaveform(floats, SAMPLE_RATE)

                    while (engine.isReady(session)) {
                        engine.decode(session)
                    }

                    val text = engine.getResult(session).text

                    if (engine.isEndpoint(session)) {

                        if (text.isNotBlank() && text != delivered) {
                            delivered = text
                            onFinal(text.trim())
                        }

                        engine.reset(session)

                    } else if (text.isNotBlank() && text != delivered) {

                        val now = System.currentTimeMillis()
                        if (now - lastPartialAt >= PARTIAL_INTERVAL_MS) {
                            lastPartialAt = now
                            onPartial(text.trim())
                        }
                    }
                }

                // Остаток фразы при ручной остановке.
                val tail = engine.getResult(session).text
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

                // Поток сам отпускает поток распознавания: освобождать его снаружи,
                // пока worker ещё внутри acceptWaveform, — гонка с падением натива.
                session.release()
                if (stream === session) stream = null
            }
        }, "brat-sherpa-stt")

        worker?.start()
    }

    override fun stop() {

        running = false

        val record = recorder

        try {
            if (record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        } catch (e: Exception) {
            android.util.Log.w("BRAT", "остановка записи: ${e.message}")
        }

        val thread = worker
        worker = null

        // Ждём поток, но не дольше 1,5 с: он сам отпустит stream в finally.
        try {
            thread?.join(1500)
        } catch (e: InterruptedException) {
            android.util.Log.w("BRAT", "ожидание потока: ${e.message}")
        }

        record?.release()
        recorder = null
    }
}