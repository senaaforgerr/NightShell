package dev.nightshell.terminal.discord

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.nightshell.terminal.StartupTrace

/**
 * The Discord AAR is optional at build time. Reflection keeps this module compilable when the
 * AAR is absent and makes accidental class loading impossible while the feature is disabled.
 */
object DiscordSdkBridge {
    private const val TAG = "NightShellDiscord"
    private const val INIT_CLASS = "com.discord.socialsdk.DiscordSocialSdkInit"
    private const val NATIVE_CALLS_CLASS = "com.discord.socialsdk.NativeCalls"

    /**
     * Forces the SDK classes to initialize on the calling thread. Their static initializer loads
     * the multi-megabyte `discord_partner_sdk` library, so this must run on a worker, never on
     * Main.
     */
    fun prepare(): Boolean {
        val started = SystemClock.uptimeMillis()
        val prepared = runCatching {
            Class.forName(INIT_CLASS)
            Class.forName(NATIVE_CALLS_CLASS)
        }.onFailure {
            Log.w(TAG, "Discord Social SDK is not available", it)
        }.isSuccess
        val elapsed = SystemClock.uptimeMillis() - started
        Log.i(TAG, "Discord SDK classes prepared in ${elapsed}ms (available=$prepared)")
        StartupTrace.markDuration("discord_sdk_prepare", started)
        return prepared
    }

    fun setEngineActivity(activity: Activity): Boolean {
        val started = SystemClock.uptimeMillis()
        val attached = runCatching {
            val init = Class.forName(INIT_CLASS)
            init.getMethod("setEngineActivity", Activity::class.java).invoke(null, activity)
            true
        }.getOrElse {
            Log.w(TAG, "Discord Social SDK is not available", it)
            false
        }
        val elapsed = SystemClock.uptimeMillis() - started
        Log.i(TAG, "Discord engine activity attached in ${elapsed}ms (ok=$attached)")
        StartupTrace.markDuration("discord_activity_attach", started)
        return attached
    }

    /**
     * Checks the package list directly. The SDK helper for this calls
     * `DiscordSocialSdkInit.getEngineActivity()`, and touching that class runs its static
     * initializer, which loads the native SDK. This check also runs from the settings toggle, so it
     * must not initialize the SDK on Main.
     */
    fun isDiscordAppInstalled(context: Context): Boolean = DISCORD_PACKAGES.any { packageName ->
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
    }

    private val DISCORD_PACKAGES = listOf("com.discord", "com.discord.debug")
}
