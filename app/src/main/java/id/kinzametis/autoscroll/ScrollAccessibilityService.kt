package id.kinzametis.autoscroll

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.util.size
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal data class VisibleTarget(val packageName: String, val windowId: Int, val bounds: SafeBounds)

class ScrollAccessibilityService : AccessibilityService() {
    companion object {
        internal var current: ScrollAccessibilityService? = null
            private set
        internal val revision = MutableStateFlow(0L)

        internal fun refresh() { revision.value += 1 }
    }

    override fun onServiceConnected() {
        current = this
        refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        refresh()
    }

    override fun onInterrupt() {
        refresh()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (current === this) {
            current = null
            refresh()
        }
    }

    internal fun unlocked(): Boolean =
        getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    internal fun visibleTarget(allowHome: Boolean): VisibleTarget? {
        if (current !== this || !unlocked()) return null
        return try {
            val safe = displayBounds() ?: return null
            val liveWindows = defaultDisplayWindows() ?: return null
            try {
                val frames = liveWindows.map { window ->
                    val rect = Rect()
                    window.getBoundsInScreen(rect)
                    val role = when (window.type) {
                        AccessibilityWindowInfo.TYPE_APPLICATION -> WindowRole.APP
                        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> WindowRole.IME
                        else -> WindowRole.OTHER
                    }
                    WindowFrame(window.id, role, window.isFocused, window.isActive, rect.asSafeBounds())
                }
                val candidate = WindowGuard.candidate(frames, safe, unlocked = true) ?: return null
                val window = liveWindows.first { it.id == candidate.id }
                if (Build.VERSION.SDK_INT >= 33 && window.isInPictureInPictureMode) return null

                // Android requires the window-content capability for getWindows(). Only the
                // active application's package is read, without traversing the root.
                val root = window.root ?: return null
                val name = try {
                    root.packageName?.toString() ?: return null
                } finally {
                    @Suppress("DEPRECATION")
                    root.recycle()
                }
                if (!TargetPackages.supports(name) && !(allowHome && name == packageName)) return null
                VisibleTarget(name, candidate.id, safe)
            } finally {
                @Suppress("DEPRECATION")
                liveWindows.forEach(AccessibilityWindowInfo::recycle)
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    internal suspend fun swipe(
        target: VisibleTarget,
        command: VoiceCommand,
        stillValid: () -> Boolean,
    ): String {
        if (!stillValid() || visibleTarget(allowHome = BuildConfig.FAKE_TARGET && RuntimeState.fakeFeed) != target) {
            return "guard_blocked"
        }
        val swipe = Swipe.within(target.bounds, command) ?: return "invalid_bounds"
        val path = Path().apply { moveTo(swipe.x, swipe.startY); lineTo(swipe.x, swipe.endY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        return withTimeoutOrNull(1_100) {
            suspendCancellableCoroutine { continuation ->
                val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) {
                        if (continuation.isActive) continuation.resume("completed")
                    }

                    override fun onCancelled(gestureDescription: GestureDescription) {
                        if (continuation.isActive) continuation.resume("cancelled")
                    }
                }, null)
                if (!accepted && continuation.isActive) continuation.resume("rejected")
            }
        } ?: "timeout"
    }

    private fun defaultDisplayWindows(): List<AccessibilityWindowInfo>? {
        if (Build.VERSION.SDK_INT < 30) return windows
        val byDisplay = windowsOnAllDisplays
        if (byDisplay.size <= 1) return byDisplay[Display.DEFAULT_DISPLAY]
        @Suppress("DEPRECATION")
        for (i in 0 until byDisplay.size) byDisplay.valueAt(i).forEach(AccessibilityWindowInfo::recycle)
        return null
    }

    private fun displayBounds(): SafeBounds? {
        val wm = getSystemService(WindowManager::class.java)
        @Suppress("DEPRECATION")
        if (wm.defaultDisplay.displayId != Display.DEFAULT_DISPLAY) return null
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = wm.maximumWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            return SafeBounds(
                metrics.bounds.left + insets.left, metrics.bounds.top + insets.top,
                metrics.bounds.right - insets.right, metrics.bounds.bottom - insets.bottom,
            )
        }
        val size = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(size)
        val marginX = (size.x * 0.07f).toInt()
        val marginY = (size.y * 0.08f).toInt()
        return SafeBounds(marginX, marginY, size.x - marginX, size.y - marginY)
    }

    private fun Rect.asSafeBounds() = SafeBounds(left, top, right, bottom)
}
