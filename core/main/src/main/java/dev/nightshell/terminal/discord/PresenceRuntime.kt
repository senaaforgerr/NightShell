package dev.nightshell.terminal.discord

/** The native side of the optional Discord SDK integration. */
interface PresenceBackend {
    fun isAvailable(): Boolean
    fun start(snapshot: PresenceSnapshot): Boolean
    fun update(snapshot: PresenceSnapshot)
    fun clear()
    fun stop()
}

/**
 * Pure orchestration for the presence lifecycle:
 * disabled -> no SDK calls, no threads; session end -> clear and stop; backgrounding -> no-op.
 */
class DiscordPresenceRuntime(
    private val settings: DiscordPresenceSettings,
    private val backend: PresenceBackend,
    private val engine: PresenceEngine,
    private val isSupported: () -> Boolean,
    private val isDiscordInstalled: () -> Boolean,
) {
    @Volatile
    var isStarted: Boolean = false
        private set

    val isEnabled: Boolean get() = settings.enabled
    val isActive: Boolean get() = isStarted

    /**
     * Enables the feature for an explicit user action. Returns false when the setting was not
     * applied; the caller must leave the switch off in that case.
     */
    fun setEnabled(enabled: Boolean): Boolean {
        if (!enabled) {
            stopBackend()
            engine.resetPublishState()
            settings.setEnabled(false)
            return false
        }

        if (!isSupported() || !isDiscordInstalled() || !backend.isAvailable()) return false

        settings.setEnabled(true)
        if (engine.isSessionActive && !ensureStarted()) {
            stopBackend()
            settings.setEnabled(false)
            return false
        }
        return true
    }

    /**
     * Re-applies an already persisted setting (for example after an activity recreation) without
     * turning it off when Discord is temporarily missing.
     */
    fun resumeIfEnabled(): Boolean {
        if (!settings.enabled) return false
        if (!isSupported() || !isDiscordInstalled() || !backend.isAvailable()) return false
        if (!engine.isSessionActive) return false
        return ensureStarted()
    }

    fun onSessionStarted(startedAtSeconds: Long, environment: String) {
        engine.startSession(startedAtSeconds, environment)
        if (settings.enabled && isSupported() && isDiscordInstalled() && backend.isAvailable()) {
            ensureStarted()
        }
    }

    fun onSessionEnded() {
        stopBackend()
        engine.endSession()
    }

    fun onRoute(route: PresenceRoute) {
        engine.setRoute(route)
    }

    fun onEditor(fileName: String?, language: String?, projectName: String?) {
        engine.setEditor(fileName, language, projectName)
    }

    fun onCommand(kind: CommandKind) {
        engine.setCommand(kind)
    }

    fun onAppBackgrounded() {
        // Presence deliberately survives backgrounding while the session is alive.
    }

    fun publish(): Boolean {
        if (!isStarted) return false
        val snapshot = engine.nextSnapshot() ?: return false
        backend.update(snapshot)
        return true
    }

    private fun ensureStarted(): Boolean {
        if (isStarted) return true
        val snapshot = engine.snapshot() ?: return false
        if (!backend.start(snapshot)) return false
        isStarted = true
        engine.markPublished(snapshot)
        return true
    }

    private fun stopBackend() {
        if (!isStarted) return
        backend.clear()
        backend.stop()
        isStarted = false
    }
}
