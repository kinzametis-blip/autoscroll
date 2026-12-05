package id.kinzametis.autoscroll

import java.util.Locale

internal enum class VoiceCommand(val label: Int) {
    NEXT(R.string.next_action), PREVIOUS(R.string.previous_action), STOP(R.string.stop_action)
}

internal class CommandParser {
    private val indonesian = mapOf(
        "lanjut" to VoiceCommand.NEXT, "berikutnya" to VoiceCommand.NEXT,
        "sebelumnya" to VoiceCommand.PREVIOUS, "berhenti mendengarkan" to VoiceCommand.STOP,
    )
    private val commands = indonesian + mapOf(
        "next" to VoiceCommand.NEXT,
        "previous" to VoiceCommand.PREVIOUS, "back" to VoiceCommand.PREVIOUS,
        "stop listening" to VoiceCommand.STOP,
    )
    private val space = Regex("\\s+")

    fun parse(text: String): VoiceCommand? = commands[normalize(text)]

    fun parseIndonesian(text: String): VoiceCommand? = indonesian[normalize(text)]

    private fun normalize(text: String): String = text.lowercase(Locale.ROOT)
        .trim { it.isWhitespace() || it in ".,!?;:…\"'“”‘’" }
        .replace(space, " ")
}

internal data class CommandEvent(
    val session: Long,
    val region: Long,
    val utterance: Long,
    val endedAt: Long,
    val command: VoiceCommand,
    val final: Boolean = true,
)

internal class CommandGate(private val cooldownMs: Long = 360, private val ttlMs: Long = 1_650) {
    private val queue = ArrayDeque<CommandEvent>(2)
    private var lastUtterance = 0L
    private var lastSwipeAt: Long? = null

    fun offer(event: CommandEvent, session: Long, region: Long, now: Long): Boolean {
        if (!event.final || !isCurrent(event, session, region, now) || event.utterance <= lastUtterance) return false
        lastUtterance = event.utterance
        if (event.command == VoiceCommand.STOP) {
            clear()
            return true
        }
        if (queue.size == 2) return false
        queue.addLast(event)
        return true
    }

    fun poll(session: Long, region: Long, now: Long): CommandEvent? {
        while (queue.isNotEmpty()) {
            val event = queue.removeFirst()
            if (!isCurrent(event, session, region, now)) continue
            if (lastSwipeAt?.let { now - it < cooldownMs } == true) continue
            lastSwipeAt = now
            return event
        }
        return null
    }

    fun clear() = queue.clear()

    private fun isCurrent(event: CommandEvent, session: Long, region: Long, now: Long) =
        event.session == session && event.region == region && now - event.endedAt in 0..ttlMs
}

internal object TargetPackages {
    val tiktok = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
    fun supports(name: String, fakeTarget: String? = null) = name in tiktok || name == fakeTarget
}

internal data class SafeBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

internal data class Swipe(val x: Float, val startY: Float, val endY: Float) {
    companion object {
        fun within(bounds: SafeBounds, command: VoiceCommand): Swipe? {
            if (bounds.width < 160 || bounds.height < 240 || command == VoiceCommand.STOP) return null
            val upper = bounds.top + bounds.height * 0.25f
            val lower = bounds.top + bounds.height * 0.78f
            val x = bounds.left + bounds.width * 0.5f
            return if (command == VoiceCommand.NEXT) Swipe(x, lower, upper) else Swipe(x, upper, lower)
        }
    }
}

internal class RetrySchedule {
    private val backoffs = listOf(500L, 1_000L, 2_000L, 4_000L)
    private var attempt = 0
    fun nextDelay(): Long? = backoffs.getOrNull(attempt++)
    fun reset() { attempt = 0 }
}

internal class SessionGeneration {
    private var last = 0L
    var active: Long? = null
        private set

    fun start(): Long? {
        if (active != null) return null
        return (++last).also { active = it }
    }

    fun stop(id: Long): Boolean {
        if (active != id) return false
        active = null
        return true
    }
}

internal enum class WindowRole { APP, IME, OTHER }

internal data class WindowFrame(
    val id: Int,
    val role: WindowRole,
    val focused: Boolean,
    val active: Boolean,
    val bounds: SafeBounds,
)

internal object WindowGuard {
    fun candidate(windows: List<WindowFrame>, safe: SafeBounds, unlocked: Boolean): WindowFrame? {
        if (!unlocked || windows.any { it.role == WindowRole.IME }) return null
        val app = windows.singleOrNull { it.role == WindowRole.APP } ?: return null
        if (!app.focused || !app.active) return null
        val tolerance = (minOf(safe.width, safe.height) * 0.045f).toInt()
        if (app.bounds.left > safe.left + tolerance || app.bounds.top > safe.top + tolerance ||
            app.bounds.right < safe.right - tolerance || app.bounds.bottom < safe.bottom - tolerance
        ) return null

        val swipe = Swipe.within(safe, VoiceCommand.NEXT) ?: return null
        val covered = windows.takeWhile { it.id != app.id }.any { window ->
            val bounds = window.bounds
            window.focused || (swipe.x >= bounds.left && swipe.x < bounds.right &&
                swipe.startY > bounds.top && swipe.endY < bounds.bottom)
        }
        return app.takeUnless { covered }
    }
}
