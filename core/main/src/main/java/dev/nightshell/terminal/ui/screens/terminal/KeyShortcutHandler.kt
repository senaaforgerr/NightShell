package dev.nightshell.terminal.ui.screens.terminal

import android.view.KeyEvent
import androidx.lifecycle.ViewModelProvider
import com.blankj.utilcode.util.ClipboardUtils
import dev.nightshell.settings.Settings
import dev.nightshell.terminal.ui.activities.terminal.MainActivity

object KeyShortcutHandler {

    fun handle(keyCode: Int, event: KeyEvent, activity: MainActivity): Boolean {
        if (!Settings.shortcuts_enabled) return false

        for (action in ShortcutAction.entries) {
            val binding = Settings.getShortcutBinding(action)
            if (binding.matches(event)) {
                return dispatch(action, activity)
            }
        }
        return false
    }

    private fun dispatch(action: ShortcutAction, activity: MainActivity): Boolean {
        val terminalViewModel = ViewModelProvider(activity)[TerminalViewModel::class.java]

        return when (action) {
            ShortcutAction.PASTE -> handlePaste(terminalViewModel)
            ShortcutAction.NEW_SESSION -> handleNewSession(activity, terminalViewModel)
            ShortcutAction.CLOSE_SESSION -> handleCloseSession(activity)
            ShortcutAction.SWITCH_SESSION_PREV -> handleSwitchSession(activity, terminalViewModel, forward = false)
            ShortcutAction.SWITCH_SESSION_NEXT -> handleSwitchSession(activity, terminalViewModel, forward = true)
        }
    }

    private fun handlePaste(viewModel: TerminalViewModel): Boolean {
        val clip = ClipboardUtils.getText()?.toString() ?: return true
        if (clip.trim().isNotEmpty()) {
            viewModel.terminalView?.mEmulator?.paste(clip)
        }
        return true
    }

    private fun handleNewSession(activity: MainActivity, viewModel: TerminalViewModel): Boolean {
        val binder = activity.viewModel.sessionBinder ?: return true
        val sessionId = binder.nextSessionId()
        binder.createSession(sessionId, TerminalBackEnd(activity, binder), Settings.working_Mode)
        viewModel.changeSession(activity, binder, sessionId)
        return true
    }

    private fun handleCloseSession(activity: MainActivity): Boolean {
        val binder = activity.viewModel.sessionBinder ?: return true
        val service = binder.getService()
        val currentId = service.currentSession.value.first
        if (currentId.isBlank()) return true

        binder.terminateSession(currentId)
        if (service.sessionList.isEmpty()) {
            activity.finish()
        }
        return true
    }

    private fun handleSwitchSession(activity: MainActivity, viewModel: TerminalViewModel, forward: Boolean): Boolean {
        val binder = activity.viewModel.sessionBinder ?: return true
        val service = binder.getService()
        val sessionIds = service.sessionOrder.toList()

        if (sessionIds.size <= 1) return true

        val currentId = service.currentSession.value.first
        val currentIndex = sessionIds.indexOf(currentId)

        val nextIndex = if (forward) {
            (currentIndex + 1) % sessionIds.size
        } else {
            (currentIndex - 1 + sessionIds.size) % sessionIds.size
        }

        viewModel.changeSession(activity, binder, sessionIds[nextIndex])
        return true
    }
}
