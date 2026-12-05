package id.kinzametis.autoscroll

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class LocalModelInstrumentedTest {
    @Test fun bundledNativeModelsOpenAndRejectSilence() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        OfflineSpeechEngine(context.assets).use { engine ->
            assertNull(engine.recognize(FloatArray(4_800)))
        }
        VoiceActivityGate(context.assets).use { vad ->
            var segments = 0
            repeat(100) { vad.accept(FloatArray(FRAME_SIZE)) { segments++ } }
            assertEquals(0, segments)
        }
    }

    @Test fun bundledModelsRecognizeSyntheticIsolatedEnglishAndIndonesian() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bytes = instrumentation.context.assets.open("bilingual-pair.pcm").use { it.readBytes() }
        val audio = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val frame = FloatArray(FRAME_SIZE)
        val commands = mutableListOf<VoiceCommand>()
        OfflineSpeechEngine(instrumentation.targetContext.assets).use { engine ->
            VoiceActivityGate(instrumentation.targetContext.assets).use { vad ->
                while (audio.remaining() >= frame.size) {
                    for (i in frame.indices) frame[i] = audio.get() / 32_768f
                    vad.accept(frame) { segment ->
                        engine.recognize(segment)?.let(commands::add)
                        segment.fill(0f)
                    }
                }
            }
        }
        assertEquals(listOf(VoiceCommand.NEXT, VoiceCommand.PREVIOUS), commands)
    }
}
