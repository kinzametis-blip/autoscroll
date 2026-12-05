package id.kinzametis.autoscroll

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Panel { GUIDE, DIAGNOSTICS }
private data class UserPermissions(val mic: Boolean = false, val notifications: Boolean = false)

class MainActivity : ComponentActivity() {
    private lateinit var settings: Settings
    private var permissions by mutableStateOf(UserPermissions())
    private var resumed = false
    private var micAttempted = false
    private var notificationAttempted = false
    private val requestMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshPermissions() }
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        settings = Settings(this)
        setContent {
            MaterialTheme(colorScheme = AutoScrollColors) {
                var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
                var disclosure by rememberSaveable { mutableStateOf(!settings.disclosureSeen) }
                var showFeed by remember { mutableStateOf(false) }
                val status by RuntimeState.status.collectAsStateWithLifecycle()
                val revision by ScrollAccessibilityService.revision.collectAsStateWithLifecycle()
                val accessibility = remember(revision) { ScrollAccessibilityService.current != null }
                val disclosureOK = !disclosure

                if (BuildConfig.FAKE_TARGET && showFeed) {
                    BackHandler { showFeed = false; setFakeFeed(false) }
                    DebugFeed { showFeed = false; setFakeFeed(false) }
                } else {
                    Dashboard(
                        status = status,
                        accessibility = accessibility,
                        permissions = permissions,
                        disclosed = disclosureOK,
                        openAccessibility = { openSettings(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        requestMicrophone = ::requestMicrophone,
                        requestNotification = ::requestNotification,
                        begin = { VoiceListeningService.startFromVisibleActivity(this, testing = false) },
                        stop = VoiceListeningService::requestStop,
                        openTikTok = ::openTikTok,
                        test = { VoiceListeningService.startFromVisibleActivity(this, testing = true) },
                        testFeed = if (BuildConfig.FAKE_TARGET) {
                            { showFeed = true; setFakeFeed(true) }
                        } else null,
                        openPanel = { panel = it },
                    )
                }
                if (disclosure) {
                    AlertDialog(
                        onDismissRequest = {},
                        title = { Text(stringResource(R.string.permission_setup)) },
                        text = { Text(stringResource(R.string.permission_intro)) },
                        confirmButton = {
                            TextButton(onClick = {
                                settings.disclosureSeen = true
                                disclosure = false
                            }) { Text(stringResource(R.string.acknowledge)) }
                        },
                    )
                }
                panel?.let { activePanel ->
                    AppPanel(
                        panel = activePanel,
                        close = { panel = null },
                        copied = ::copyDiagnostics,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateFocus()
        refreshPermissions()
    }

    override fun onPause() {
        resumed = false
        updateFocus()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        updateFocus()
    }

    override fun onDestroy() {
        if (RuntimeState.fakeFeed) setFakeFeed(false)
        super.onDestroy()
    }

    private fun setFakeFeed(active: Boolean) {
        RuntimeState.fakeFeed = active
        ScrollAccessibilityService.refresh()
    }

    private fun updateFocus() {
        RuntimeState.homeFocused = resumed && hasWindowFocus()
        ScrollAccessibilityService.refresh()
    }

    private fun refreshPermissions() {
        permissions = UserPermissions(
            VoiceListeningService.hasMicPermission(this),
            VoiceListeningService.notificationsEnabled(this),
        )
    }

    private fun requestMicrophone() {
        if (micAttempted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            openSettings(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        } else {
            micAttempted = true
            requestMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestNotification() {
        if (Build.VERSION.SDK_INT >= 33 &&
            (!notificationAttempted || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        ) {
            notificationAttempted = true
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            openSettings(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(AndroidSettings.ACTION_SETTINGS))
        }
    }

    private fun openTikTok() {
        if (RuntimeState.status.value.phase != SessionPhase.WAITING) return
        for (name in TargetPackages.tiktok) {
            val intent = packageManager.getLaunchIntentForPackage(name) ?: continue
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                continue
            }
        }
        Toast.makeText(this, R.string.target_missing, Toast.LENGTH_LONG).show()
    }

    private fun copyDiagnostics() {
        val clipboard = getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.diagnostics), DiagnosticStore.report()))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}

private val Ink = Color(0xFF171717)
private val Paper = Color(0xFFF7F5EB)
private val Lime = Color(0xFFC9F54D)
private val Yellow = Color(0xFFFFD65A)
private val Pink = Color(0xFFFF6B79)
private val Blue = Color(0xFF9EC5FF)
private val White = Color(0xFFFFFEF7)
private val Muted = Color(0xFFE5E1D5)
private val Frame = RoundedCornerShape(10.dp)
private val AutoScrollColors = lightColorScheme(
    primary = Ink, onPrimary = White, primaryContainer = Lime, onPrimaryContainer = Ink,
    background = Paper, onBackground = Ink, surface = White, onSurface = Ink, error = Color(0xFF9C1930),
)

@Composable
private fun Dashboard(
    status: SessionStatus,
    accessibility: Boolean,
    permissions: UserPermissions,
    disclosed: Boolean,
    openAccessibility: () -> Unit,
    requestMicrophone: () -> Unit,
    requestNotification: () -> Unit,
    begin: () -> Unit,
    stop: () -> Unit,
    openTikTok: () -> Unit,
    test: () -> Unit,
    testFeed: (() -> Unit)?,
    openPanel: (Panel) -> Unit,
) {
    val running = status.id != null
    val ready = disclosed && accessibility && permissions.mic && permissions.notifications
    Box(Modifier.fillMaxSize().background(Paper).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
                Text(stringResource(R.string.version_label, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
            }
            StatusCard(status, ready)
            Column(
                Modifier.fillMaxWidth().clip(Frame).background(White).border(2.dp, Ink, Frame)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(stringResource(R.string.permission_setup), Modifier.padding(top = 6.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                PermissionLine(R.string.accessibility, accessibility, disclosed, openAccessibility)
                Divider()
                PermissionLine(R.string.microphone, permissions.mic, disclosed, requestMicrophone)
                Divider()
                PermissionLine(R.string.notifications, permissions.notifications, disclosed, requestNotification)
                Divider()
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.offline_engine), Modifier.weight(1f))
                    Text(stringResource(if (status.engineLoaded) R.string.engine_loaded else R.string.bundled),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BlockButton(
                    stringResource(if (running) R.string.stop else R.string.begin),
                    if (running) Pink else Lime,
                    if (running) stop else begin,
                    enabled = if (running) status.phase != SessionPhase.STOPPING else ready,
                    modifier = Modifier.fillMaxWidth(),
                )
                BlockButton(
                    stringResource(R.string.open_target), Blue, openTikTok,
                    enabled = status.phase == SessionPhase.WAITING, modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(stringResource(R.string.command_help), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                CommandLine("↑", R.string.next_aliases, R.string.next_action)
                CommandLine("↓", R.string.previous_aliases, R.string.previous_action)
                CommandLine("×", R.string.stop_aliases, R.string.stop_action)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BlockButton(stringResource(R.string.test_voice), White, test, enabled = ready && !running)
                BlockButton(stringResource(R.string.guide), White, { openPanel(Panel.GUIDE) })
                BlockButton(stringResource(R.string.diagnostics), White, { openPanel(Panel.DIAGNOSTICS) })
                if (testFeed != null) {
                    BlockButton(stringResource(R.string.debug_feed), Blue, testFeed, enabled = status.phase == SessionPhase.WAITING)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StatusCard(status: SessionStatus, ready: Boolean) {
    val label = when {
        status.phase != SessionPhase.IDLE -> status.phase.label
        status.reason != null -> R.string.idle
        ready -> R.string.ready
        else -> R.string.permissions_required
    }
    val background = when {
        status.phase == SessionPhase.ERROR -> Pink
        status.micActive || ready && status.phase == SessionPhase.IDLE -> Lime
        else -> Yellow
    }
    val levelLabel = stringResource(R.string.audio_level)
    Column(
        Modifier.fillMaxWidth().clip(Frame).background(background).border(2.dp, Ink, Frame)
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            stringResource(label),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black,
        )
        status.reason?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        if (status.micActive) {
            LinearProgressIndicator(
                progress = { status.level },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = levelLabel },
                color = Ink, trackColor = Ink.copy(alpha = 0.17f),
            )
        }
        status.lastCommand?.let {
            Text(stringResource(R.string.last_command, stringResource(it.label)), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Divider() = HorizontalDivider(color = Ink.copy(alpha = .18f))

@Composable
private fun PermissionLine(title: Int, granted: Boolean, disclosed: Boolean, configure: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f))
        if (granted) Text(stringResource(R.string.active), fontWeight = FontWeight.Bold)
        else TextButton(onClick = configure, enabled = disclosed) { Text(stringResource(R.string.configure)) }
    }
}

@Composable
private fun CommandLine(symbol: String, phrase: Int, action: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(symbol, Modifier.widthIn(min = 24.dp), fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
        Column {
            Text(stringResource(phrase), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(action), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun BlockButton(
    label: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val pressOffset by animateDpAsState(if (pressed) 2.dp else 0.dp, label = "buttonPress")
    Box(modifier.padding(end = 3.dp, bottom = 3.dp), propagateMinConstraints = true) {
        if (enabled) Box(Modifier.matchParentSize().offset(3.dp, 3.dp).background(Ink, Frame))
        Box(
            Modifier.offset { IntOffset(pressOffset.roundToPx(), pressOffset.roundToPx()) }
                .heightIn(min = 48.dp).clip(Frame)
                .background(if (enabled) color else Muted).border(2.dp, Ink, Frame)
                .clickable(enabled = enabled, role = Role.Button, interactionSource = interactions, indication = null, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun AppPanel(
    panel: Panel,
    close: () -> Unit,
    copied: () -> Unit,
) {
    val title = when (panel) {
        Panel.GUIDE -> R.string.guide
        Panel.DIAGNOSTICS -> R.string.diagnostics
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(title), fontWeight = FontWeight.Black) },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (panel) {
                    Panel.GUIDE -> listOf(
                        R.string.guide_start, R.string.guide_stop, R.string.guide_test,
                        R.string.guide_audio, R.string.guide_restricted,
                    ).forEach { Text(stringResource(it)) }
                    Panel.DIAGNOSTICS -> {
                        val entries by DiagnosticStore.entries.collectAsStateWithLifecycle()
                        Text(
                            if (entries.isEmpty()) stringResource(R.string.no_diagnostics) else entries.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } },
        dismissButton = {
            if (panel == Panel.DIAGNOSTICS) {
                Row {
                    TextButton(onClick = copied) { Text(stringResource(R.string.copy)) }
                    TextButton(onClick = DiagnosticStore::clear) { Text(stringResource(R.string.clear)) }
                }
            }
        },
    )
}

@Composable
private fun DebugFeed(close: () -> Unit) {
    var next by rememberSaveable { mutableIntStateOf(0) }
    var previous by rememberSaveable { mutableIntStateOf(0) }
    var distance = 0f
    Surface(color = if ((next + previous) % 2 == 0) Blue else Lime) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { distance = 0f },
                    onDragEnd = {
                        if (distance < -60.dp.toPx()) next++
                        if (distance > 60.dp.toPx()) previous++
                    },
                    onVerticalDrag = { change, drag -> change.consume(); distance += drag },
                )
            },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.debug_feed), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                Text(stringResource(R.string.debug_feed_counts, next, previous))
                BlockButton(stringResource(R.string.close), White, close)
            }
        }
    }
}
