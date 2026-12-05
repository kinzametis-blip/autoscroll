package id.kinzametis.autoscroll

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

private enum class CapturePlace { TARGET, HOME, TEST }
private data class CaptureRegion(
    val epoch: Long,
    val place: CapturePlace? = null,
    val window: VisibleTarget? = null,
)
private data class Utterance(val region: CaptureRegion, val id: Long, val attempt: Long, val endedAt: Long, val samples: FloatArray)

class VoiceListeningService : Service() {
    companion object {
        private const val CHANNEL = "voice_session"
        private const val NOTIFICATION_ID = 40
        private const val ACTION_START = "id.kinzametis.autoscroll.START"
        private const val ACTION_STOP = "id.kinzametis.autoscroll.STOP"
        private const val EXTRA_SESSION = "session"
        private var instance: VoiceListeningService? = null

        internal fun startFromVisibleActivity(context: Context, testing: Boolean) {
            if (!RuntimeState.homeFocused || !hasMicPermission(context) ||
                !notificationsEnabled(context) || ScrollAccessibilityService.current == null
            ) return
            val id = RuntimeState.reserve(testing) ?: return
            try {
                ContextCompat.startForegroundService(
                    context, Intent(context, VoiceListeningService::class.java)
                        .setAction(ACTION_START).putExtra(EXTRA_SESSION, id),
                )
            } catch (error: RuntimeException) {
                DiagnosticStore.add("foreground_start " + error.javaClass.simpleName)
                RuntimeState.finish(id, R.string.start_error)
            }
        }

        internal fun requestStop() {
            val id = RuntimeState.status.value.id ?: return
            val service = instance
            if (service?.sessionId == id) service.stopSession()
            else RuntimeState.update(id) { it.copy(phase = SessionPhase.STOPPING, level = 0f) }
        }

        internal fun hasMicPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        internal fun notificationsEnabled(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val region = MutableStateFlow(CaptureRegion(0))
    private val utteranceSequence = AtomicLong()
    private var captureAttempt = 0L
    private val commands = CommandGate()
    private val gestures = Channel<Unit>(Channel.CONFLATED)
    private var sessionJob: Job? = null
    private var sessionId: Long? = null
    private var stopping = false
    private var stopReason: Int? = null
    private var receiverRegistered = false
    private var destroyed = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) stopSession(R.string.screen_off)
        }
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        ContextCompat.registerReceiver(
            this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(EXTRA_SESSION, -1L)
        val requested = RuntimeState.status.value
        when (intent?.action) {
            ACTION_START -> if (sessionId == null && id == requested.id && id != null) begin(id, requested)
            ACTION_STOP -> if (id == sessionId && id != null) stopSession()
        }
        if (sessionId == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun begin(id: Long, requested: SessionStatus) {
        sessionId = id
        stopping = false
        stopReason = null
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification(requested),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
            )
        } catch (error: RuntimeException) {
            DiagnosticStore.add("foreground_promotion " + error.javaClass.simpleName)
            finishSession(id, R.string.start_error)
            return
        }
        if (requested.phase == SessionPhase.STOPPING) {
            finishSession(id, null)
            return
        }
        if (!screenUnlocked() || !RuntimeState.homeFocused) {
            finishSession(id, R.string.start_error)
            return
        }
        sessionJob = scope.launch { runSession(id, requested.testing) }
    }

    private suspend fun runSession(id: Long, testing: Boolean) {
        var engine: SpeechEngine? = null
        var loaded = false
        val audio = Channel<Utterance>(
            capacity = 2,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
            onUndeliveredElement = {
                it.samples.fill(0f)
                DiagnosticStore.add("buffer_discard")
            },
        )
        var failure: Int? = null
        try {
            coroutineScope {
                launch {
                    RuntimeState.status.distinctUntilChangedBy { it.phase to it.lastCommand }.collect {
                        if (it.id == id) getSystemService(NotificationManager::class.java)
                            .notify(NOTIFICATION_ID, notification(it))
                    }
                }
                // Native initialization cannot be interrupted. Retain ownership even if
                // the user presses Stop during construction, then release in finally.
                withContext(Dispatchers.Default + NonCancellable) {
                    engine = OfflineSpeechEngine(assets)
                }
                val recognizer = checkNotNull(engine)
                loaded = true
                RuntimeState.update(id) { it.copy(engineLoaded = true) }
                DiagnosticStore.add("engine_ready")

                launch {
                    while (isActive) {
                        refreshRegion(id, testing)
                        delay(350)
                    }
                }
                launch {
                    ScrollAccessibilityService.revision.collect { refreshRegion(id, testing) }
                }
                launch {
                    region.collectLatest { active ->
                        if (active.place != null) capture(id, active, audio)
                    }
                }
                launch { for (ignored in gestures) dispatchPending(id) }
                for (utterance in audio) {
                    val result = try {
                        if (!utteranceIsCurrent(id, utterance)) continue
                        withContext(Dispatchers.Default) { recognizer.recognize(utterance.samples) }
                    } finally {
                        utterance.samples.fill(0f)
                    }
                    if (result != null && utteranceIsCurrent(id, utterance)) onCommand(id, utterance, result)
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: LinkageError) {
            failure = R.string.engine_error
            DiagnosticStore.add("native_link " + error.javaClass.simpleName)
        } catch (_: OutOfMemoryError) {
            failure = R.string.memory_error
            DiagnosticStore.add("engine_memory")
        } catch (error: Exception) {
            failure = if (loaded) R.string.capture_error else R.string.engine_error
            DiagnosticStore.add("session_error " + error.javaClass.simpleName)
        } finally {
            audio.cancel()
            commands.clear()
            withContext(NonCancellable) {
                try {
                    withContext(Dispatchers.Default) { engine?.close() }
                } finally {
                    finishSession(id, stopReason ?: failure)
                }
            }
        }
    }

    private fun refreshRegion(id: Long, testing: Boolean) {
        if (!sessionActive(id)) return
        if (!screenUnlocked()) {
            stopSession(R.string.screen_off)
            return
        }
        if (!hasMicPermission(this)) {
            stopSession(R.string.mic_permission_error)
            return
        }
        if (!notificationsEnabled(this)) {
            stopSession(R.string.notification_error)
            return
        }
        val service = ScrollAccessibilityService.current
        if (service == null) {
            stopSession(R.string.accessibility_error)
            return
        }
        val target = service.visibleTarget(allowHome = RuntimeState.homeFocused)
        val fakeFeed = BuildConfig.FAKE_TARGET && RuntimeState.fakeFeed
        val place = when {
            target?.packageName == packageName && RuntimeState.homeFocused && testing -> CapturePlace.TEST
            target?.packageName == packageName && RuntimeState.homeFocused && fakeFeed -> CapturePlace.TARGET
            target?.packageName == packageName && RuntimeState.homeFocused -> CapturePlace.HOME
            target != null && !testing -> CapturePlace.TARGET
            else -> null
        }
        val window = target.takeIf { place != null }
        val previous = region.value
        if (previous.place == place && previous.window == window &&
            RuntimeState.status.value.phase != SessionPhase.STARTING
        ) return
        region.value = CaptureRegion(previous.epoch + 1, place, window)
        commands.clear()
        val phase = if (place == null) SessionPhase.PAUSED else SessionPhase.RECOVERING
        RuntimeState.update(id) { it.copy(phase = phase, level = 0f) }
        DiagnosticStore.add("region " + (place?.name ?: "PAUSED"))
    }

    private suspend fun capture(id: Long, active: CaptureRegion, audio: Channel<Utterance>) {
        val retry = RetrySchedule()
        while (region.value == active && sessionActive(id)) {
            val started = SystemClock.elapsedRealtime()
            val attempt = ++captureAttempt
            val failure = try {
                withContext(Dispatchers.IO) {
                    VoiceActivityGate(assets).use { gate ->
                        AudioCapture().run(
                            gate = gate,
                            canCapture = { region.value == active },
                            opened = { scope.launch { micOpened(id, active, attempt) } },
                            onLevel = { level ->
                                scope.launch {
                                    if (region.value == active && captureAttempt == attempt && sessionActive(id)) {
                                        RuntimeState.update(id) { it.copy(level = level) }
                                    }
                                }
                            },
                            onSegment = { samples ->
                                val segment = Utterance(active, utteranceSequence.incrementAndGet(), attempt,
                                    SystemClock.elapsedRealtime(), samples)
                                if (!audio.trySend(segment).isSuccess) samples.fill(0f)
                            },
                        )
                    }
                }
                return
            } catch (error: CaptureException) {
                error.code
            } catch (_: SecurityException) {
                if (!hasMicPermission(this)) {
                    stopSession(R.string.mic_permission_error)
                    return
                }
                "audio_security"
            } catch (_: IllegalStateException) {
                "audio_invalid_state"
            } catch (_: UnsupportedOperationException) {
                "audio_unsupported"
            }
            if (!sessionActive(id) || region.value != active) return
            captureAttempt++
            DiagnosticStore.add("capture $failure")
            commands.clear()
            if (SystemClock.elapsedRealtime() - started >= 8_000) retry.reset()
            val wait = retry.nextDelay()
            if (wait == null) {
                stopSession(R.string.capture_error)
                return
            }
            RuntimeState.update(id) { it.copy(phase = SessionPhase.RECOVERING, level = 0f) }
            delay(wait)
        }
    }

    private fun micOpened(id: Long, active: CaptureRegion, attempt: Long) {
        if (region.value != active || captureAttempt != attempt || !sessionActive(id)) return
        val phase = when (active.place) {
            CapturePlace.TEST -> SessionPhase.TESTING
            CapturePlace.HOME -> SessionPhase.WAITING
            CapturePlace.TARGET -> SessionPhase.LISTENING
            null -> return
        }
        RuntimeState.update(id) { it.copy(phase = phase) }
        DiagnosticStore.add("mic_open")
    }

    private fun utteranceIsCurrent(id: Long, utterance: Utterance): Boolean =
        sessionActive(id) && RuntimeState.status.value.micActive && region.value == utterance.region &&
            captureAttempt == utterance.attempt && SystemClock.elapsedRealtime() - utterance.endedAt in 0..1_650

    private fun onCommand(id: Long, utterance: Utterance, command: VoiceCommand) {
        val active = region.value
        if (active.place == CapturePlace.HOME && command != VoiceCommand.STOP) return
        val now = SystemClock.elapsedRealtime()
        val event = CommandEvent(id, active.epoch, utterance.id, utterance.endedAt, command)
        if (!commands.offer(event, id, active.epoch, now)) return
        RuntimeState.update(id) { it.copy(lastCommand = command) }
        DiagnosticStore.add("command " + command.name)
        when {
            command == VoiceCommand.STOP -> stopSession()
            active.place == CapturePlace.TEST -> commands.clear()
            else -> gestures.trySend(Unit)
        }
    }

    private suspend fun dispatchPending(id: Long) {
        while (sessionActive(id)) {
            val active = region.value
            val target = active.window ?: return
            val event = commands.poll(id, active.epoch, SystemClock.elapsedRealtime()) ?: return
            val service = ScrollAccessibilityService.current ?: return
            val result = service.swipe(target, event.command) {
                sessionActive(id) && active == region.value && RuntimeState.status.value.micActive &&
                    active.place == CapturePlace.TARGET && hasMicPermission(this) && screenUnlocked() &&
                    notificationsEnabled(this) &&
                    SystemClock.elapsedRealtime() - event.endedAt in 0..1_650
            }
            DiagnosticStore.add("gesture $result delay_ms=${SystemClock.elapsedRealtime() - event.endedAt}")
        }
    }

    private fun screenUnlocked(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun sessionActive(id: Long) = sessionId == id && !stopping && !destroyed

    private fun stopSession(reason: Int? = null) {
        val id = sessionId ?: return
        if (stopping) return
        stopping = true
        stopReason = reason
        commands.clear()
        region.value = CaptureRegion(region.value.epoch + 1)
        RuntimeState.update(id) { it.copy(phase = SessionPhase.STOPPING, level = 0f) }
        val job = sessionJob
        if (job == null) finishSession(id, reason) else job.cancel()
    }

    private fun finishSession(id: Long, reason: Int?) {
        if (sessionId != id) return
        sessionJob = null
        sessionId = null
        RuntimeState.finish(id, reason)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (!destroyed) stopSelf()
    }

    private fun notification(status: SessionStatus): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, status.id?.toInt() ?: 0,
            Intent(this, VoiceListeningService::class.java).setAction(ACTION_STOP)
                .putExtra(EXTRA_SESSION, status.id ?: -1L),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stateText = getString(status.phase.label)
        val detail = status.lastCommand?.let { getString(R.string.notification_command, stateText, getString(it.label)) }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(detail ?: stateText)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.open_app), open)
            .addAction(0, getString(R.string.stop), stop)
            .build()
    }

    override fun onDestroy() {
        destroyed = true
        if (instance === this) instance = null
        stopSession()
        if (receiverRegistered) unregisterReceiver(screenReceiver)
        scope.cancel()
        super.onDestroy()
    }
}
