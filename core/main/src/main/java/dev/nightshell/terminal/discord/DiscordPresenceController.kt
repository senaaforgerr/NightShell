package dev.nightshell.terminal.discord

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.nightshell.terminal.BuildConfig
import dev.nightshell.terminal.ui.routes.MainActivityRoutes
import dev.nightshell.terminal.ui.screens.settings.WorkingMode
import dev.nightshell.terminal.ui.screens.terminal.Rootfs
import java.util.concurrent.Executor
import java.util.concurrent.Executors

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
        isDiscordInstalled = { appContext?.let(DiscordSdkBridge::isDiscordAppInstalled) == true },
    )
    private val handler = Handler(Looper.getMainLooper())
    private val publishRunnable = Runnable { runtime.publish() }

    /**
     * The SDK's static initializer loads the multi-megabyte native library. That work used to run
     * in `onStart` on Main and kept the first frame from being drawn, so cold starts with Rich
     * Presence enabled showed a dark window for seconds. The worker prepares the SDK while the
     * UI renders; only the cheap Activity attach runs on Main.
     */
    private val sdkWorker: Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nightshell-discord-sdk").apply { isDaemon = true }
    }

    private val startup = PresenceStartup<Activity>(
        worker = sdkWorker,
        main = Executor { runnable -> handler.post(runnable) },
        prepare = { DiscordSdkBridge.prepare() && DiscordPresenceNative.load() },
        attach = { activity ->
            activityReady = false
            DiscordSdkBridge.setEngineActivity(activity)
        },
        onAttached = {
            activityReady = true
            runtime.resumeIfEnabled()
            schedulePublish()
        },
        isEnabled = { isConfigured && settings.enabled },
    )

    @Volatile
    private var activityReady = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabledCache: Boolean? = null

    val isConfigured: Boolean
        get() = BuildConfig.DISCORD_RICH_PRESENCE_AVAILABLE &&
            DiscordApplicationId.isValid(BuildConfig.DISCORD_APPLICATION_ID)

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
        appContext = activity.applicationContext
        handler.removeCallbacks(publishRunnable)
        if (!enabled) {
            val result = runtime.setEnabled(false)
            enabledCache = false
            activityReady = false
            return result
        }
        if (!isConfigured) return false
        if (startup.hasFailed) return false
        if (startup.isReady) {
            activityReady = false
            if (!DiscordSdkBridge.setEngineActivity(activity)) return false
            activityReady = true
            val applied = runtime.setEnabled(true)
            enabledCache = applied
            if (applied) schedulePublish()
            return applied
        }

        // The SDK has not been prepared yet. Persist the choice and let the worker load it; doing
        // the load here would block the UI thread exactly like the old onStart path.
        if (!DiscordSdkBridge.isDiscordAppInstalled(activity)) return false
        settings.setEnabled(true)
        enabledCache = true
        activityReady = false
        startup.onActivityAvailable(activity)
        return true
    }

    /**
     * Called when an Activity is available. Re-applies a persisted enabled setting and refreshes
     * the SDK's engine Activity after recreation. It never creates a presence while disabled and
     * never waits for the SDK to load.
     */
    fun onActivityAvailable(activity: Activity) {
        appContext = activity.applicationContext
        if (!settings.enabled || !isConfigured) return
        activityReady = false
        startup.onActivityAvailable(activity)
    }

    fun onSessionStarted(startedAtSeconds: Long, workingMode: Int) {
        runtime.onSessionStarted(
            startedAtSeconds = startedAtSeconds,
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
}
