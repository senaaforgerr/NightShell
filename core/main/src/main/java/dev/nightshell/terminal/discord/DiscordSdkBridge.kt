package dev.nightshell.terminal.discord

import android.app.Activity
import android.util.Log

/**
 * The Discord AAR is optional at build time. Reflection keeps this module compilable when the
 * AAR is absent and makes accidental class loading impossible while the feature is disabled.
 */
object DiscordSdkBridge {
    private const val TAG = "NightShellDiscord"
    private const val INIT_CLASS = "com.discord.socialsdk.DiscordSocialSdkInit"
    private const val NATIVE_CALLS_CLASS = "com.discord.socialsdk.NativeCalls"

    fun setEngineActivity(activity: Activity): Boolean = runCatching {
        val init = Class.forName(INIT_CLASS)
        init.getMethod("setEngineActivity", Activity::class.java).invoke(null, activity)
        true
    }.getOrElse {
        Log.w(TAG, "Discord Social SDK is not available", it)
        false
    }

    fun isDiscordAppInstalled(): Boolean = runCatching {
        val nativeCalls = Class.forName(NATIVE_CALLS_CLASS)
        nativeCalls.getMethod("isDiscordAppInstalled").invoke(null) as? Boolean ?: false
    }.getOrElse {
        Log.w(TAG, "Cannot check whether the Discord app is installed", it)
        false
    }
}
