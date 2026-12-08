package dev.nightshell.terminal.discord

import android.os.SystemClock
import com.termux.view.TerminalView

/**
 * Watches the terminal's current input row. It only learns whether a submitted line is a build,
 * a run, or something else; the line itself is classified and discarded immediately.
 *
 * A soft keyboard sends text through commitText(), so key-event hooks are not enough. Reading the
 * visible prompt row after an output event works for hardware and on-screen keyboards alike.
 */
object TerminalCommandObserver {
    private const val POLL_INTERVAL_MS = 100L
    private const val MAX_WRAPPED_ROWS = 6
    private val promptMarkers = listOf("$ ", "# ", "❯ ", "➜ ", "% ")

    private data class Candidate(
        val row: Int,
        val transcriptRows: Int,
        val kind: CommandKind,
    )

    private var candidate: Candidate? = null
    private var lastSubmitted = CommandKind.NONE
    private var lastPollMs = 0L

    @Synchronized
    fun reset() {
        candidate = null
        lastSubmitted = CommandKind.NONE
        lastPollMs = 0L
    }

    @Synchronized
    fun onTerminalOutput(view: TerminalView) {
        if (!DiscordPresenceController.isEnabled() || !DiscordPresenceController.isActive) {
            reset()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastPollMs < POLL_INTERVAL_MS) return
        lastPollMs = now

        val emulator = view.mEmulator ?: return
        if (emulator.isAlternateBufferActive) {
            candidate = null
            return
        }
        val buffer = emulator.screen ?: return
        val cursorRow = emulator.cursorRow
        val transcriptRows = buffer.activeTranscriptRows

        val pending = candidate
        if (pending != null && (cursorRow > pending.row || transcriptRows > pending.transcriptRows)) {
            candidate = null
            lastSubmitted = pending.kind
            notify(view, pending.kind)
            return
        }

        val line = readLogicalLine(buffer, cursorRow, transcriptRows, emulator.mColumns) ?: run {
            candidate = null
            return
        }
        if (!containsPrompt(line)) {
            candidate = null
            return
        }
        if (textAfterPrompt(line).isEmpty()) {
            candidate = null
            if (lastSubmitted != CommandKind.NONE) {
                lastSubmitted = CommandKind.NONE
                notify(view, CommandKind.NONE)
            }
            return
        }
        candidate = Candidate(
            row = cursorRow,
            transcriptRows = transcriptRows,
            kind = CommandClassifier.classify(line),
        )
    }

    private fun notify(view: TerminalView, kind: CommandKind) {
        // Terminal callbacks arrive on the session reader thread; presence state belongs to main.
        view.post { DiscordPresenceController.onCommandSubmitted(kind) }
    }

    private fun readLogicalLine(
        buffer: com.termux.terminal.TerminalBuffer,
        cursorRow: Int,
        transcriptRows: Int,
        columns: Int,
    ): String? {
        var firstRow = cursorRow
        var guard = 0
        while (firstRow > -transcriptRows && buffer.getLineWrap(firstRow - 1) && guard < MAX_WRAPPED_ROWS) {
            firstRow--
            guard++
        }
        if (firstRow < -transcriptRows) return null
        val text = StringBuilder()
        for (row in firstRow..cursorRow) {
            text.append(buffer.getSelectedText(0, row, columns, row, false))
        }
        return text.toString().trim().ifEmpty { null }
    }

    private fun containsPrompt(line: String): Boolean =
        promptMarkers.any { line.contains(it) }

    private fun textAfterPrompt(line: String): String {
        var cut = -1
        for (marker in promptMarkers) {
            val index = line.indexOf(marker)
            if (index >= 0 && (cut < 0 || index < cut)) cut = index
        }
        return if (cut >= 0) line.substring(cut + 2).trim() else line.trim()
    }
}
