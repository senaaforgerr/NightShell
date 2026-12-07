package dev.nightshell.terminal

import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * Debug-only cold-start marks, readable with `adb logcat -s NightShellStartup`.
 *
 * These are deliberately cheap: one uptime read and one log line per mark. Release builds compile
 * the calls to a boolean check and log nothing.
 */
object StartupTrace {
    private const val TAG = "NightShellStartup"
    private val processStartUptime = Process.getStartUptimeMillis()

    fun markNow(stage: String) {
        if (!BuildConfig.DEBUG) return
        Log.i(TAG, "$stage: since_process=${elapsed(processStartUptime)}ms")
    }

    fun markDuration(stage: String, startedAtUptime: Long) {
        if (!BuildConfig.DEBUG) return
        Log.i(
            TAG,
            "$stage: duration=${elapsed(startedAtUptime)}ms " +
                "since_process=${elapsed(processStartUptime)}ms",
        )
    }

    private fun elapsed(start: Long): Long = SystemClock.uptimeMillis() - start
}
