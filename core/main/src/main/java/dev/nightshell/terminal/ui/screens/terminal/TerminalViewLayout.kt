package dev.nightshell.terminal.ui.screens.terminal

import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.widget.doOnTextChanged
import dev.nightshell.libcommons.child
import dev.nightshell.libcommons.dpToPx
import dev.nightshell.libcommons.localDir
import dev.nightshell.settings.Settings
import dev.nightshell.terminal.StartupTrace
import dev.nightshell.terminal.discord.DiscordPresenceController
import dev.nightshell.terminal.discord.TerminalCommandObserver
import dev.nightshell.terminal.service.SessionService
import dev.nightshell.terminal.ui.activities.terminal.MainActivity
import dev.nightshell.terminal.ui.screens.terminal.virtualkeys.*
import com.termux.terminal.TerminalColors
import com.termux.view.TerminalView
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.FileInputStream
import java.util.*
import kotlin.coroutines.resume

@Composable
fun TerminalViewLayout(
    viewModel: TerminalViewModel,
    mainActivity: MainActivity,
    sessionBinder: SessionService.SessionBinder,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val service = sessionBinder.getService()
    val currentId = service.currentSession.value.first

    Column(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                TerminalView(ctx, null).apply {
                    viewModel.setTerminalView(this)
                    TerminalUtils.setActiveView(this)
                    setTextSize(dpToPx(Settings.terminal_font_size.toFloat(), ctx))
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setTypeface(TerminalUtils.typeface)

                    val client = TerminalBackEnd(mainActivity, sessionBinder)
                    setTerminalViewClient(client)

                    post {
                        val color = TerminalUtils.getViewColor()
                        val bgColor = TerminalUtils.getBackgroundColor()
                        keepScreenOn = true
                        requestFocus()
                        isFocusableInTouchMode = true

                        mEmulator?.mColors?.mCurrentColors?.apply {
                            set(256, color)
                            set(257, bgColor)
                            set(258, color)
                        }

                        val colorsFile = ctx.localDir().child("colors.properties")
                        if (colorsFile.exists() && colorsFile.isFile) {
                            val props = Properties()
                            FileInputStream(colorsFile).use { props.load(it) }
                            TerminalColors.COLOR_SCHEME.updateWith(props)
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
            update = { view ->
                val color = TerminalUtils.getViewColor()
                val bgColor = TerminalUtils.getBackgroundColor()
                view.mEmulator?.mColors?.mCurrentColors?.let { current ->
                    if (current.size > 258 &&
                        (current[256] != color || current[257] != bgColor || current[258] != color)
                    ) {
                        current[256] = color
                        current[257] = bgColor
                        current[258] = color
                    }
                }
            },
            onRelease = { view ->
                if (TerminalUtils.activeView === view) TerminalUtils.setActiveView(null)
                if (viewModel.terminalView === view) viewModel.setTerminalView(null)
            }
        )

        LaunchedEffect(currentId, sessionBinder) {
            if (currentId.isBlank()) return@LaunchedEffect
            TerminalCommandObserver.reset()
            DiscordPresenceController.onTerminalSessionChanged()
            // The first attach writes scripts and forks proot synchronously on Main. Let the app
            // draw before that happens, so a cold start shows the terminal instead of a blank
            // window while proot starts. Later session switches do not need the extra frame.
            if (viewModel.terminalView?.mTermSession == null) hostView.awaitNextDraw()
            val sessionStarted = SystemClock.uptimeMillis()
            viewModel.changeSession(context, sessionBinder, currentId)
            StartupTrace.markDuration("session_attach", sessionStarted)
            viewModel.virtualKeysView?.virtualKeysViewClient =
                viewModel.terminalView?.mTermSession?.let { VirtualKeysListener(it) }
        }

        if (viewModel.showVirtualKeys) {
            VirtualKeysPager(viewModel)
        }
    }
}

/**
 * Waits until the next frame has been drawn. `withFrameNanos` alone resumes before that frame's
 * traversal, so the continuation is posted to the view to run after the frame is submitted.
 */
private suspend fun View.awaitNextDraw() {
    withFrameNanos { }
    suspendCancellableCoroutine { continuation ->
        val resume = Runnable { continuation.resume(Unit) }
        post(resume)
        continuation.invokeOnCancellation { removeCallbacks(resume) }
    }
}

@Composable
private fun VirtualKeysPager(viewModel: TerminalViewModel) {
    val pagerState = rememberPagerState(pageCount = { 2 })
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface.toArgb()

    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxWidth().height(75.dp)
    ) { page ->
        when (page) {
            0 -> {
                AndroidView(
                    factory = { ctx ->
                        VirtualKeysView(ctx, null).apply {
                            viewModel.setVirtualKeysView(this)
                            virtualKeysViewClient = TerminalUtils.activeView?.mTermSession?.let {
                                VirtualKeysListener(it)
                            }
                            buttonTextColor = onSurfaceColor
                            reload(VirtualKeysInfo(Settings.virtual_keys_string, "", VirtualKeysConstants.CONTROL_CHARS_ALIASES))
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(75.dp),
                    update = { view ->
                        view.buttonTextColor = onSurfaceColor
                    }
                )
            }
            1 -> {
                var text by rememberSaveable { mutableStateOf("") }
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(75.dp),
                    factory = { ctx ->
                        EditText(ctx).apply {
                            maxLines = 1
                            isSingleLine = true
                            imeOptions = EditorInfo.IME_ACTION_DONE
                            setTextColor(onSurfaceColor)
                            setHintTextColor(onSurfaceVariantColor)
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            doOnTextChanged { t, _, _, _ -> text = t.toString() }
                            setOnEditorActionListener { _, actionId, _ ->
                                if (actionId == EditorInfo.IME_ACTION_DONE) {
                                    val terminal = viewModel.terminalView
                                    if (text.isEmpty()) {
                                        terminal?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                                        terminal?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                                    } else {
                                        terminal?.currentSession?.write(text)
                                        setText("")
                                    }
                                    true
                                } else false
                            }
                        }
                    },
                    update = { editText ->
                        editText.setTextColor(onSurfaceColor)
                        editText.setHintTextColor(onSurfaceVariantColor)
                        if (editText.text.toString() != text) {
                            editText.setText(text)
                            editText.setSelection(text.length)
                        }
                    }
                )
            }
        }
    }
}
