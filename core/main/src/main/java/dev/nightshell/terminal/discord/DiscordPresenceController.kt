package dev.nightshell.terminal.discord

import android.app.Activity
import android.os.Handler
import android.os.Looper
import dev.nightshell.terminal.BuildConfig
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.settings.WorkingMode
import dev.nightshell.terminal.ui.screens.terminal.Rootfs

/**
 * Single Android entry point for Discord Rich Presence. Every hook checks the persisted setting
 * first, so a disabled feature performs no SDK work, no JNI calls and no terminal reads.
 */
object DiscordPresenceController {
    private const val DEBOUNCE_MS = 1_000L

    private val settings = DiscordPresenceSettings(SettingsPresenceToggleStore)
    private val engine = PresenceEngine(
        PresenceText.environment(android = false, ubuntuVersion = Rootfs.UBUNTU_VERSION)
    )
    private val runtime = DiscordPresenceRuntime(
        settings = settings,
        backend = DiscordNativeBackend(),
        engine = engine,
        isSupported = { isConfigured && activityReady },
        isDiscordInstalled = { DiscordSdkBridge.isDiscordAppInstalled() },
    )
    private val handler = Handler(Looper.getMainLooper())
    private val publishRunnable = Runnable { runtime.publish() }

    @Volatile
    private var activityReady = false

    @Volatile
    private var enabledCache: Boolean? = null

    val isConfigured: Boolean
        get() = BuildConfig.DISCORD_RICH_PRESENCE_AVAILABLE &&
            isValidApplicationId(BuildConfig.DISCORD_APPLICATION_ID)

    val isActive: Boolean get() = runtime.isActive

    fun isEnabled(): Boolean {
        val cached = enabledCache
        if (cached != null) return cached
        return settings.enabled.also { enabledCache = it }
    }

    /**
     * Explicit user toggle. Initializes the SDK only when enabling; returns false when the switch
     * must stay off (unsupported build, missing application ID, Discord not installed).
     */
    fun setEnabled(activity: Activity, enabled: Boolean): Boolean {
        handler.removeCallbacks(publishRunnable)
        if (!enabled) {
            val result = runtime.setEnabled(false)
            enabledCache = settings.enabled
            activityReady = false
            return result
        }
        if (!isConfigured) return false
        if (!DiscordSdkBridge.setEngineActivity(activity)) {
            activityReady = false
            return false
        }
        activityReady = true
        val applied = runtime.setEnabled(true)
        enabledCache = settings.enabled
        if (applied) schedulePublish()
        return applied
    }

    /**
     * Called when an Activity is available. Re-applies a persisted enabled setting and refreshes
     * the SDK's engine Activity after recreation. It never creates a presence while disabled.
     */
    fun onActivityAvailable(activity: Activity) {
        if (!settings.enabled || !isConfigured) return
        if (!DiscordSdkBridge.setEngineActivity(activity)) {
            activityReady = false
            return
        }
        activityReady = true
        if (!DiscordSdkBridge.isDiscordAppInstalled()) return
        runtime.resumeIfEnabled()
        schedulePublish()
    }

    fun onSessionStarted(startedAtMs: Long, workingMode: Int) {
        runtime.onSessionStarted(
            startedAtMs = startedAtMs,
            environment = PresenceText.environment(
                android = workingMode == WorkingMode.ANDROID,
                ubuntuVersion = Rootfs.UBUNTU_VERSION,
            ),
        )
        schedulePublish()
    }

    fun onSessionEnded() {
        handler.removeCallbacks(publishRunnable)
        runtime.onSessionEnded()
    }

    fun onRouteChanged(route: String?) {
        val parsed = when (route) {
            MainActivityRoutes.MainScreen.route -> PresenceRoute.TERMINAL
            MainActivityRoutes.Editor.route -> PresenceRoute.EDITOR
            MainActivityRoutes.FileManager.route -> PresenceRoute.FILES
            else -> return
        }
        runtime.onRoute(parsed)
        schedulePublish()
    }

    fun onEditorActive(fileName: String?, language: String?, projectName: String?) {
        runtime.onEditor(fileName, language, projectName)
        schedulePublish()
    }

    fun onCommandSubmitted(kind: CommandKind) {
        runtime.onCommand(kind)
        schedulePublish()
    }

    fun onTerminalSessionChanged() {
        runtime.onCommand(CommandKind.NONE)
        schedulePublish()
    }

    fun onAppBackgrounded() {
        runtime.onAppBackgrounded()
    }

    private fun schedulePublish() {
        if (!runtime.isActive) return
        handler.removeCallbacks(publishRunnable)
        handler.postDelayed(publishRunnable, DEBOUNCE_MS)
    }

    private fun isValidApplicationId(value: String): Boolean =
        value.isNotEmpty() &&
            value.length <= 20 &&
            value.all { it in '0'..'9' } &&
            value.toULongOrNull() != 0UL
}
