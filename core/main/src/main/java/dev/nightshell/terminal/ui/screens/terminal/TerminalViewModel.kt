package dev.nightshell.terminal.ui.screens.terminal

import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.ViewModel
import dev.nightshell.settings.Settings
import dev.nightshell.terminal.StartupTrace
import dev.nightshell.terminal.service.SessionService
import dev.nightshell.terminal.ui.activities.terminal.MainActivity
import dev.nightshell.terminal.ui.screens.settings.WorkingMode
import dev.nightshell.terminal.ui.screens.terminal.virtualkeys.VirtualKeysListener
import dev.nightshell.terminal.ui.screens.terminal.virtualkeys.VirtualKeysView
import com.termux.view.TerminalView
import java.lang.ref.WeakReference

class TerminalViewModel : ViewModel() {
    private var terminalViewRef = WeakReference<TerminalView>(null)
    private var virtualKeysViewRef = WeakReference<VirtualKeysView>(null)
    private var reportedFullyDrawn = false

    val terminalView: TerminalView? get() = terminalViewRef.get()
    val virtualKeysView: VirtualKeysView? get() = virtualKeysViewRef.get()

    fun setTerminalView(view: TerminalView?) { terminalViewRef = WeakReference(view) }
    fun setVirtualKeysView(view: VirtualKeysView?) { virtualKeysViewRef = WeakReference(view) }

    var bitmap by mutableStateOf<ImageBitmap?>(null)
    var wallAlpha by mutableFloatStateOf(Settings.wallTransparency)
    var backgroundBlur by mutableFloatStateOf(Settings.background_blur)

    var showToolbar by mutableStateOf(Settings.toolbar)
    var showVirtualKeys by mutableStateOf(Settings.virtualKeys)
    var showHorizontalToolbar by mutableStateOf(Settings.toolbar)

    fun setFont(typeface: Typeface) {
        TerminalUtils.typeface = typeface
        terminalView?.apply {
            setTypeface(typeface)
            onScreenUpdated()
        }
    }

    fun changeSession(context: Context, sessionBinder: SessionService.SessionBinder, sessionId: String) {
        if (sessionId.isBlank()) return
        val activity = context as? MainActivity ?: return
        val service = sessionBinder.getService()
        val client = TerminalBackEnd(activity, sessionBinder)

        val session = sessionBinder.getSession(sessionId) ?: run {
            val custom = if (sessionId == service.currentSession.value.first) service.currentCustomSession else null
            if (custom != null) {
                service.currentCustomSession = null
                sessionBinder.createSession(
                    sessionId,
                    client,
                    WorkingMode.UBUNTU,
                    MkSession.buildCustomPendingCommand(context, custom)
                )
            } else {
                sessionBinder.createSession(
                    sessionId,
                    client,
                    service.sessionList[sessionId] ?: service.currentSession.value.second
                )
            }
        }

        session.updateTerminalSessionClient(client)

        if (service.currentSession.value.first != sessionId) {
            service.currentSession.value =
                Pair(sessionId, service.sessionList[sessionId] ?: Settings.working_Mode)
        }

        val terminal = terminalView ?: return
        terminal.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        val attachStarted = SystemClock.uptimeMillis()
        terminal.attachSession(session)
        terminal.setTerminalViewClient(client)
        StartupTrace.markDuration("terminal_attach", attachStarted)

        terminal.post {
            val fgColor = TerminalUtils.getViewColor()
            val bgColor = TerminalUtils.getBackgroundColor()
            terminal.keepScreenOn = true
            terminal.requestFocus()
            terminal.isFocusableInTouchMode = true
            if (!reportedFullyDrawn) {
                reportedFullyDrawn = true
                activity.reportFullyDrawn()
                StartupTrace.markNow("terminal_visible")
            }

            terminal.mEmulator?.mColors?.mCurrentColors?.apply {
                set(256, fgColor)
                set(257, bgColor)
                set(258, fgColor)
            }
        }

        virtualKeysView?.apply {
            virtualKeysViewClient = terminal.mTermSession?.let { VirtualKeysListener(it) }
        }
    }

    fun restartSession(context: Context, sessionBinder: SessionService.SessionBinder, sessionId: String) {
        if (sessionId.isBlank()) return
        val activity = context as? MainActivity ?: return
        val client = TerminalBackEnd(activity, sessionBinder)
        if (sessionBinder.restartSession(sessionId, client) == null) return
        changeSession(context, sessionBinder, sessionId)
    }
}
