package id.kinzametis.autoscroll

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class SessionPhase(@param:StringRes val label: Int) {
    IDLE(R.string.idle), STARTING(R.string.starting), LISTENING(R.string.listening),
    WAITING(R.string.waiting), TESTING(R.string.test_listening), PAUSED(R.string.paused),
    RECOVERING(R.string.recovering), STOPPING(R.string.stopping), ERROR(R.string.error),
}

internal data class SessionStatus(
    val id: Long? = null,
    val phase: SessionPhase = SessionPhase.IDLE,
    val testing: Boolean = false,
    val engineLoaded: Boolean = false,
    val level: Float = 0f,
    val lastCommand: VoiceCommand? = null,
    @param:StringRes val reason: Int? = null,
) {
    val micActive get() = phase in setOf(SessionPhase.LISTENING, SessionPhase.WAITING, SessionPhase.TESTING)
}

internal object RuntimeState {
    private val generation = SessionGeneration()
    private val _status = MutableStateFlow(SessionStatus())
    val status = _status.asStateFlow()
    var homeFocused = false
    var fakeFeed = false

    // Session ownership and UI changes are serialized by the main looper.
    fun reserve(testing: Boolean): Long? {
        val id = generation.start() ?: return null
        _status.value = SessionStatus(id, SessionPhase.STARTING, testing)
        DiagnosticStore.add(if (testing) "test_request" else "start_request")
        return id
    }

    fun update(id: Long, update: (SessionStatus) -> SessionStatus) {
        val previous = _status.value
        if (previous.id == id) _status.value = update(previous)
    }

    fun finish(id: Long, @StringRes reason: Int? = null) {
        if (!generation.stop(id)) return
        val last = _status.value.lastCommand
        val phase = if (reason != null && reason != R.string.screen_off) SessionPhase.ERROR else SessionPhase.IDLE
        _status.value = SessionStatus(phase = phase, lastCommand = last, reason = reason)
        DiagnosticStore.add("session_end " + (reason?.let { "code=$it" } ?: "stop"))
    }
}

internal object DiagnosticStore {
    private val _entries = MutableStateFlow<List<String>>(emptyList())
    val entries = _entries.asStateFlow()

    @Synchronized
    fun add(code: String) {
        _entries.value = (_entries.value + "${System.currentTimeMillis()}  $code").takeLast(60)
    }

    @Synchronized
    fun clear() { _entries.value = emptyList() }

    fun report() = "AutoScroll ${BuildConfig.VERSION_NAME} · Android API ${Build.VERSION.SDK_INT}\n" +
        entries.value.joinToString("\n")
}

internal class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("autoscroll_preferences", Context.MODE_PRIVATE)

    var disclosureSeen: Boolean
        get() = prefs.getBoolean("disclosure_seen", false)
        set(value) { prefs.edit { putBoolean("disclosure_seen", value) } }
}
