package id.kinzametis.autoscroll

import android.content.res.AssetManager
import com.k2fsa.sherpa.onnx.OfflineDolphinModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlin.math.sqrt

internal const val SAMPLE_RATE = 16_000
internal const val FRAME_SIZE = 512

internal interface SpeechEngine : AutoCloseable {
    fun recognize(samples: FloatArray): VoiceCommand?
}

internal class OfflineSpeechEngine(assets: AssetManager) : SpeechEngine {
    private val parser = CommandParser()
    private val whisper: OfflineRecognizer
    private val dolphin: OfflineRecognizer

    init {
        listOf(
            "tiny-encoder.int8.onnx", "tiny-decoder.int8.onnx", "tiny-tokens.txt",
            "dolphin/model.int8.onnx", "dolphin/tokens.txt", "silero_vad.onnx",
        ).forEach { name -> assets.open(name).use { check(it.read() >= 0) } }
        whisper = OfflineRecognizer(
            assetManager = assets,
            config = OfflineRecognizerConfig(
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = "tiny-encoder.int8.onnx",
                        decoder = "tiny-decoder.int8.onnx",
                        language = "",
                    ),
                    tokens = "tiny-tokens.txt",
                    numThreads = 2,
                    modelType = "whisper",
                ),
            ),
        )
        var initialized = false
        try {
            dolphin = OfflineRecognizer(
                assetManager = assets,
                config = OfflineRecognizerConfig(
                    modelConfig = OfflineModelConfig(
                        dolphin = OfflineDolphinModelConfig(model = "dolphin/model.int8.onnx"),
                        tokens = "dolphin/tokens.txt",
                        numThreads = 2,
                        modelType = "dolphin",
                    ),
                ),
            )
            initialized = true
        } finally {
            if (!initialized) whisper.release()
        }
    }

    override fun recognize(samples: FloatArray): VoiceCommand? {
        if (!SpeechQuality.usable(samples)) return null
        return parser.parse(decode(whisper, samples))
            ?: parser.parseIndonesian(decode(dolphin, samples))
    }

    private fun decode(recognizer: OfflineRecognizer, samples: FloatArray): String {
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    override fun close() {
        try {
            dolphin.release()
        } finally {
            whisper.release()
        }
    }
}

internal class VoiceActivityGate(assets: AssetManager) : AutoCloseable {
    private val vad = Vad(
        assetManager = assets,
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "silero_vad.onnx",
                threshold = 0.42f,
                minSpeechDuration = 0.096f,
                minSilenceDuration = 0.27f,
                maxSpeechDuration = 5f,
                windowSize = FRAME_SIZE,
            ),
        ),
    )

    fun accept(frame: FloatArray, onSegment: (FloatArray) -> Unit) {
        vad.acceptWaveform(frame)
        while (!vad.empty()) {
            val segment = vad.front().samples
            vad.pop()
            onSegment(segment)
        }
    }

    override fun close() = vad.release()
}

internal object SpeechQuality {
    fun rms(samples: FloatArray): Float = sqrt(samples.sumOf { (it * it).toDouble() } / samples.size).toFloat()

    fun usable(samples: FloatArray): Boolean =
        samples.size in 2_560..56_000 && rms(samples) >= 0.003f &&
            samples.count { it <= -0.98f || it >= 0.98f } < samples.size / 8
}
