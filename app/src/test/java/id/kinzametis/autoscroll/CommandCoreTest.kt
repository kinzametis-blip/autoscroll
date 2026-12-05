package id.kinzametis.autoscroll

import org.junit.Assert.*
import org.junit.Test

class CommandCoreTest {
    @Test fun exactBilingualCommands() {
        val parser = CommandParser()
        listOf("next", "lanjut", "berikutnya").forEach {
            assertEquals(VoiceCommand.NEXT, parser.parse(it))
        }
        listOf("previous", "sebelumnya", "back").forEach {
            assertEquals(VoiceCommand.PREVIOUS, parser.parse(it))
        }
        assertEquals(VoiceCommand.STOP, parser.parse(" \"STOP   listening!\""))
        assertEquals(VoiceCommand.STOP, parser.parse("Berhenti\tmendengarkan."))
        assertEquals(VoiceCommand.PREVIOUS, parser.parse("… SEBELUMNYA?! "))
    }

    @Test fun rejectsOrdinarySpeechAmbiguityAndSubstrings() {
        val parser = CommandParser()
        listOf("", "(noise)", "nextdoor", "next next", "what happens next?", "nggak lanjut", "next or back",
            "next, lanjut", "previously", "background", "stop", "berhenti", "go back").forEach {
            assertNull(it, parser.parse(it))
        }
    }

    @Test fun fallbackAcceptsOnlyExactIndonesianPhrases() {
        val parser = CommandParser()
        assertNull(parser.parseIndonesian("next"))
        assertNull(parser.parseIndonesian("nanti lanjut lagi"))
        assertEquals(VoiceCommand.NEXT, parser.parseIndonesian("Lanjut!"))
        assertEquals(VoiceCommand.PREVIOUS, parser.parseIndonesian("Sebelumnya"))
        assertEquals(VoiceCommand.STOP, parser.parseIndonesian("Berhenti mendengarkan"))
    }

    @Test fun dropsPartialAndDuplicateAndAllowsTwoSeparatedCommands() {
        val gate = CommandGate()
        val first = event(1, 100)
        assertFalse(gate.offer(first.copy(final = false), 11, 2, 130))
        assertTrue(gate.offer(first, 11, 2, 140))
        assertEquals(first, gate.poll(11, 2, 140))
        assertFalse(gate.offer(first, 11, 2, 230))
        val second = event(2, 565)
        assertTrue(gate.offer(second, 11, 2, 575))
        assertEquals(second, gate.poll(11, 2, 575))
        assertNull(gate.poll(11, 2, 900))
    }

    @Test fun cooldownAndAlternatingCommands() {
        val gate = CommandGate()
        val first = event(1, 100)
        assertTrue(gate.offer(first, 11, 2, 200))
        assertEquals(first, gate.poll(11, 2, 200))
        assertTrue(gate.offer(event(2, 240), 11, 2, 290))
        assertNull(gate.poll(11, 2, 290))
        val previous = event(3, 675).copy(command = VoiceCommand.PREVIOUS)
        assertTrue(gate.offer(previous, 11, 2, 700))
        assertEquals(previous, gate.poll(11, 2, 700))
    }

    @Test fun queueIsBoundedAndStopClearsItImmediately() {
        val gate = CommandGate()
        assertTrue(gate.offer(event(1, 120), 11, 2, 140))
        assertTrue(gate.offer(event(2, 500), 11, 2, 530))
        assertFalse(gate.offer(event(3, 850), 11, 2, 900))
        val stop = event(4, 950).copy(command = VoiceCommand.STOP)
        assertTrue(gate.offer(stop, 11, 2, 1000))
        assertNull(gate.poll(11, 2, 1020))
    }

    @Test fun expiresQueuedCommandsAndRejectsOldSessionsAndWindows() {
        val gate = CommandGate()
        assertTrue(gate.offer(event(1, 100), 11, 2, 120))
        assertNull(gate.poll(11, 2, 1_751))
        assertFalse(gate.offer(event(2, 3_000), 12, 2, 3_010))
        assertFalse(gate.offer(event(2, 3_000), 11, 3, 3_010))
        assertTrue(gate.offer(event(2, 3_000), 11, 2, 3_010))
        assertNull(gate.poll(11, 3, 3_015))
    }

    @Test fun windowSelectionFailsClosedOnLockShadeKeyboardOrSplitScreen() {
        val safe = SafeBounds(0, 60, 1080, 2310)
        val app = WindowFrame(1, WindowRole.APP, focused = true, active = true, safe)
        val status = WindowFrame(2, WindowRole.OTHER, false, false, SafeBounds(0, 0, 1080, 60))
        assertEquals(app, WindowGuard.candidate(listOf(status, app), safe, unlocked = true))
        val shade = status.copy(focused = true, bounds = SafeBounds(0, 0, 1080, 1300))
        assertNull(WindowGuard.candidate(listOf(shade, app), safe, unlocked = true))
        val overlay = shade.copy(focused = false)
        assertNull(WindowGuard.candidate(listOf(overlay, app), safe, unlocked = true))
        val keyboard = WindowFrame(3, WindowRole.IME, false, false, SafeBounds(0, 1800, 1080, 2310))
        assertNull(WindowGuard.candidate(listOf(keyboard, app), safe, unlocked = true))
        assertNull(WindowGuard.candidate(listOf(app), safe, unlocked = false))
        assertNull(WindowGuard.candidate(listOf(app, app.copy(id = 3)), safe, unlocked = true))
        assertNull(WindowGuard.candidate(listOf(app.copy(bounds = SafeBounds(0, 60, 540, 2310))), safe, true))
        assertNull(WindowGuard.candidate(listOf(app.copy(focused = false)), safe, true))
    }

    @Test fun packageAllowlistMatchesExactly() {
        assertTrue(TargetPackages.supports("com.zhiliaoapp.musically"))
        assertTrue(TargetPackages.supports("com.ss.android.ugc.trill"))
        assertFalse(TargetPackages.supports("com.zhiliaoapp.musically.go"))
        assertFalse(TargetPackages.supports("com.zhiliaoapp.musically.extra"))
        assertFalse(TargetPackages.supports("id.kinzametis.autoscroll"))
        assertTrue(TargetPackages.supports("debug.feed", fakeTarget = "debug.feed"))
    }

    @Test fun swipeDirectionRespectsRealUsableBoundsInBothOrientations() {
        listOf(SafeBounds(15, 75, 1080, 2280), SafeBounds(80, 25, 2200, 1050)).forEach {
            val next = checkNotNull(Swipe.within(it, VoiceCommand.NEXT))
            val previous = checkNotNull(Swipe.within(it, VoiceCommand.PREVIOUS))
            assertTrue(next.startY > next.endY)
            assertEquals(next.startY, previous.endY)
            assertEquals(next.endY, previous.startY)
            assertTrue(next.x > it.left && next.x < it.right)
            assertTrue(next.endY > it.top && next.startY < it.bottom)
            assertNull(Swipe.within(it, VoiceCommand.STOP))
        }
        assertNull(Swipe.within(SafeBounds(0, 0, 159, 1000), VoiceCommand.NEXT))
    }

    @Test fun recoveryBackoffIsBounded() {
        val retry = RetrySchedule()
        assertEquals(listOf(500L, 1_000L, 2_000L, 4_000L, null), List(5) { retry.nextDelay() })
        retry.reset()
        assertEquals(500L, retry.nextDelay())
    }

    @Test fun sessionOwnershipRejectsDuplicateStartAndStaleStop() {
        val state = SessionGeneration()
        val first = checkNotNull(state.start())
        assertNull(state.start())
        assertFalse(state.stop(first + 1))
        assertTrue(state.stop(first))
        val restart = checkNotNull(state.start())
        assertTrue(restart > first)
        assertFalse(state.stop(first))
        assertEquals(restart, state.active)
        assertTrue(state.stop(restart))
        assertNull(state.active)
    }

    @Test fun qualityGateRejectsSilenceClippingAndInvalidDuration() {
        assertFalse(SpeechQuality.usable(FloatArray(6_000)))
        assertFalse(SpeechQuality.usable(FloatArray(6_000) { 0.99f }))
        assertFalse(SpeechQuality.usable(FloatArray(1_200) { 0.05f }))
        assertFalse(SpeechQuality.usable(FloatArray(56_001) { 0.05f }))
        assertTrue(SpeechQuality.usable(FloatArray(6_000) { 0.05f }))
    }

    private fun event(index: Long, ended: Long) = CommandEvent(11, 2, index, ended, VoiceCommand.NEXT)
}
