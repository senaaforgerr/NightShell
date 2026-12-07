package dev.nightshell.terminal.ui.screens.terminal

import android.content.res.Configuration
import android.content.res.Resources
import android.media.MediaPlayer
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.blankj.utilcode.util.ClipboardUtils
import com.blankj.utilcode.util.KeyboardUtils
import dev.nightshell.libcommons.child
import dev.nightshell.settings.Settings
import dev.nightshell.terminal.discord.DiscordPresenceController
import dev.nightshell.terminal.discord.TerminalCommandObserver
import dev.nightshell.terminal.service.SessionService
import dev.nightshell.terminal.ui.activities.terminal.MainActivity
import dev.nightshell.terminal.ui.screens.terminal.virtualkeys.SpecialButton
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.lang.ref.WeakReference

class TerminalBackEnd(
    activity: MainActivity,
    private val sessionBinder: SessionService.SessionBinder? = null
) : TerminalViewClient, TerminalSessionClient {

    private val activityRef = WeakReference(activity)
    private val terminal: TerminalView? get() = TerminalUtils.activeView

    private val terminalViewModel: TerminalViewModel?
        get() = activityRef.get()?.let { ViewModelProvider(it)[TerminalViewModel::class.java] }

    override fun onTextChanged(changedSession: TerminalSession) {
        val view = terminal ?: return
        if (view.mTermSession !== changedSession) return
        view.onScreenUpdated()
        if (DiscordPresenceController.isEnabled()) {
            TerminalCommandObserver.onTerminalOutput(view)
        }
    }

    override fun onTitleChanged(changedSession: TerminalSession) {}
    override fun onSessionFinished(finishedSession: TerminalSession) {
        TerminalCommandObserver.reset()
        sessionBinder?.markSessionFinished(finishedSession)
        terminal?.takeIf { it.mTermSession === finishedSession }?.onScreenUpdated()
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        ClipboardUtils.copyText("Terminal", text)
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val clip = ClipboardUtils.getText()?.toString() ?: return
        if (clip.trim().isNotEmpty()) {
            terminal?.mEmulator?.paste(clip)
        }
    }

    override fun onBell(session: TerminalSession) {
        if (!Settings.bell) return
        val activity = activityRef.get() ?: return

        activity.lifecycleScope.launch {
            val bellFile = activity.cacheDir.child("bell.oga")
            if (!bellFile.exists()) {
                withContext(Dispatchers.IO) {
                    activity.assets.open("bell.oga").use { input ->
                        FileOutputStream(bellFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }

            MediaPlayer().apply {
                setOnCompletionListener { it.release() }
            }.also { player ->
                try {
                    withContext(Dispatchers.IO) {
                        player.setDataSource(bellFile.absolutePath)
                        player.prepare()
                    }
                    player.start()
                } catch (e: Exception) {
                    player.release()
                    Log.w("NightShell", "Bell playback failed", e)
                }
            }
        }
    }

    override fun onColorsChanged(session: TerminalSession) {}
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int = TerminalEmulator.DEFAULT_TERMINAL_CURSOR_STYLE

    override fun logError(tag: String?, message: String?) { Log.e(tag ?: "Terminal", message ?: "") }
    override fun logWarn(tag: String?, message: String?) { Log.w(tag ?: "Terminal", message ?: "") }
    override fun logInfo(tag: String?, message: String?) { Log.i(tag ?: "Terminal", message ?: "") }
    override fun logDebug(tag: String?, message: String?) { Log.d(tag ?: "Terminal", message ?: "") }
    override fun logVerbose(tag: String?, message: String?) { Log.v(tag ?: "Terminal", message ?: "") }

    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) {
        Log.e(tag ?: "Terminal", message ?: "", e)
    }

    override fun logStackTrace(tag: String?, e: Exception?) {
        Log.e(tag ?: "Terminal", "Stack trace", e)
    }

    override fun onScale(scale: Float): Float {
        val fontScale = scale.coerceIn(11f, 45f)
        terminal?.setTextSize(fontScale.toInt())
        return fontScale
    }

    private val isHardwareKeyboardConnected: Boolean
        get() = Resources.getSystem().configuration.keyboard != Configuration.KEYBOARD_NOKEYS

    override fun onSingleTapUp(e: MotionEvent) {
        if (!(isHardwareKeyboardConnected && Settings.hide_soft_keyboard_if_hwd)) {
            showSoftInput()
        }
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = Settings.input_mode != 1
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = true
    override fun isTerminalViewSelected(): Boolean = terminal != null
    override fun copyModeChanged(copyMode: Boolean) {}

    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        val activity = activityRef.get() ?: return false
        if (KeyShortcutHandler.handle(keyCode, e, activity)) return true

        if (keyCode == KeyEvent.KEYCODE_ENTER && !session.isRunning) {
            val binder = activity.viewModel.sessionBinder ?: return false
            val service = binder.getService()
            val currentId = service.currentSession.value.first
            if (currentId.isBlank()) return false

            binder.terminateSession(currentId)
            if (service.sessionList.isEmpty()) {
                activity.finish()
            }
            return true
        }
        return false
    }

    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false

    override fun readControlKey(): Boolean =
        terminalViewModel?.virtualKeysView?.readSpecialButton(SpecialButton.CTRL, true) == true

    override fun readAltKey(): Boolean =
        terminalViewModel?.virtualKeysView?.readSpecialButton(SpecialButton.ALT, true) == true

    override fun readShiftKey(): Boolean =
        terminalViewModel?.virtualKeysView?.readSpecialButton(SpecialButton.SHIFT, true) == true

    override fun readFnKey(): Boolean =
        terminalViewModel?.virtualKeysView?.readSpecialButton(SpecialButton.FN, true) == true

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean = false

    override fun onEmulatorSet() {
        terminal?.setTerminalCursorBlinkerState(true, true)
    }

    private fun showSoftInput() {
        val view = terminal ?: return
        view.requestFocus()
        KeyboardUtils.showSoftInput(view)
    }
}
