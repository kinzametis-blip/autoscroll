package id.kinzametis.autoscroll

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal class CaptureException(val code: String) : Exception(code)

internal class AudioCapture {
    @SuppressLint("MissingPermission") // Permission is checked before promotion, capture, and every read; race is caught.
    suspend fun run(
        gate: VoiceActivityGate,
        canCapture: () -> Boolean,
        opened: () -> Unit,
        onLevel: (Float) -> Unit,
        onSegment: (FloatArray) -> Unit,
    ) {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) throw CaptureException("unsupported_format")
        val recorder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build(),
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 2, FRAME_SIZE * 8))
            .build()

        val raw = ShortArray(FRAME_SIZE)
        val floats = FloatArray(FRAME_SIZE)
        val silenced = AtomicBoolean(false)
        val callback = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                if (Build.VERSION.SDK_INT >= 29) {
                    silenced.set(configs.firstOrNull { it.clientAudioSessionId == recorder.audioSessionId }
                        ?.isClientSilenced == true)
                }
            }
        }

        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) throw CaptureException("invalid_audio_record")
            if (Build.VERSION.SDK_INT >= 29) {
                recorder.registerAudioRecordingCallback(Executor { it.run() }, callback)
            }
            if (!canCapture()) return
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw CaptureException("recording_inactive")
            }
            if (Build.VERSION.SDK_INT >= 29 && recorder.activeRecordingConfiguration?.isClientSilenced == true) {
                throw CaptureException("mic_silenced")
            }

            var offset = 0
            var zeroFrames = 0
            var emptyReads = 0
            var lastLevelAt = 0L
            var reportedOpen = false
            while (currentCoroutineContext().isActive && canCapture()) {
                val count = recorder.read(raw, offset, FRAME_SIZE - offset, AudioRecord.READ_BLOCKING)
                if (count < 0) throw CaptureException("audio_read_$count")
                if (count == 0) {
                    if (++emptyReads == 4) throw CaptureException("audio_empty_read")
                    kotlinx.coroutines.delay(20)
                    continue
                }
                emptyReads = 0
                if (silenced.get()) throw CaptureException("mic_silenced")
                offset += count
                if (offset != FRAME_SIZE) continue
                offset = 0
                zeroFrames = if (raw.all { it == 0.toShort() }) zeroFrames + 1 else 0
                if (zeroFrames >= 47) throw CaptureException("mic_no_samples")
                if (!reportedOpen && zeroFrames == 0) {
                    opened()
                    reportedOpen = true
                }
                if (!canCapture()) break
                for (i in raw.indices) floats[i] = raw[i] / 32_768f
                gate.accept(floats, onSegment)
                val now = SystemClock.elapsedRealtime()
                if (reportedOpen && now - lastLevelAt >= 130) {
                    onLevel((SpeechQuality.rms(floats) * 10).coerceIn(0f, 1f))
                    lastLevelAt = now
                }
            }
        } finally {
            try {
                if (Build.VERSION.SDK_INT >= 29) recorder.unregisterAudioRecordingCallback(callback)
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } catch (_: IllegalStateException) {
                DiagnosticStore.add("audio_cleanup_state")
            } finally {
                recorder.release()
                raw.fill(0)
                floats.fill(0f)
            }
        }
    }
}
