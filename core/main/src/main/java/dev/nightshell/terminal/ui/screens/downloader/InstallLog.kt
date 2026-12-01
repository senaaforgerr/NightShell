package dev.nightshell.terminal.ui.screens.downloader

import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-memory record of the rootfs install, mirrored to logcat under [TAG].
 *
 * Setup fails for reasons the user cannot see (tar exit codes, checksum mismatch,
 * validation flags), so every step is recorded here and the setup screen offers
 * the whole record for copying. Nothing is written to disk.
 */
object InstallLog {
    const val TAG = "NightShellSetup"

    private const val MAX_LINES = 400
    private const val MAX_LINE = 600
    private const val MAX_STACK_LINES = 8

    private val lock = Any()
    private val lines = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    fun reset() = synchronized(lock) { lines.clear() }

    fun info(message: String) = append("I", message, null)

    fun warn(message: String) = append("W", message, null)

    fun error(message: String, cause: Throwable? = null) = append("E", message, cause)

    fun dump(): String = synchronized(lock) { lines.joinToString("\n") }

    private fun append(level: String, message: String, cause: Throwable?) {
        val text = message.replace('\n', ' ').take(MAX_LINE)
        synchronized(lock) {
            lines.addLast("${clock.format(Date())} $level $text")
            cause?.stackTraceToString()
                ?.lineSequence()
                ?.filter { it.isNotBlank() }
                ?.take(MAX_STACK_LINES)
                ?.forEach { lines.addLast("    ${it.trim().take(MAX_LINE)}") }
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        when (level) {
            "E" -> Log.e(TAG, text, cause)
            "W" -> Log.w(TAG, text)
            else -> Log.i(TAG, text)
        }
    }
}
