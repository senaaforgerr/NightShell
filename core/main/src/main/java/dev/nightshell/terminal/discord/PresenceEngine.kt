package dev.nightshell.terminal.discord

/**
 * Pure presence state machine. Priorities match the product requirement:
 * running/building > coding > terminal > exploring > idle (idle is represented by no session).
 */
class PresenceEngine(environment: String) {
    var environment: String = environment

    private var sessionActive = false
    private var sessionStartedAtSeconds: Long? = null
    private var route = PresenceRoute.TERMINAL
    private var command = CommandKind.NONE
    private var fileName: String? = null
    private var language: String? = null
    private var projectName: String? = null
    private var lastPublishedKey: String? = null

    val isSessionActive: Boolean get() = sessionActive
    val sessionStartSeconds: Long? get() = sessionStartedAtSeconds

    fun startSession(startedAtSeconds: Long, environment: String) {
        sessionActive = true
        sessionStartedAtSeconds = startedAtSeconds
        this.environment = environment
        command = CommandKind.NONE
        lastPublishedKey = null
    }

    fun endSession() {
        sessionActive = false
        sessionStartedAtSeconds = null
        command = CommandKind.NONE
        fileName = null
        language = null
        projectName = null
        lastPublishedKey = null
    }

    fun setRoute(route: PresenceRoute) {
        this.route = route
    }

    fun setEditor(fileName: String?, language: String?, projectName: String?) {
        this.fileName = PresenceText.fileName(fileName)
        this.language = PresenceText.language(language)
        this.projectName = PresenceText.projectName(projectName)
    }

    fun setCommand(kind: CommandKind) {
        command = kind
    }

    private fun smallImage(key: String): String =
        if (PresenceAssets.SMALL_IMAGES_AVAILABLE) key else ""

    private fun smallText(text: String): String =
        if (PresenceAssets.SMALL_IMAGES_AVAILABLE) text else ""

    fun snapshot(): PresenceSnapshot? {
        if (!sessionActive) return null
        val kind = when {
            command == CommandKind.BUILD -> PresenceKind.BUILDING
            command == CommandKind.RUN -> PresenceKind.RUNNING
            route == PresenceRoute.EDITOR -> PresenceKind.CODING
            route == PresenceRoute.FILES -> PresenceKind.EXPLORING
            else -> PresenceKind.TERMINAL
        }
        val project = projectName ?: "NightShell"
        return when (kind) {
            PresenceKind.BUILDING -> PresenceSnapshot(
                kind = kind,
                details = environment,
                state = "Building project",
                largeImageKey = PresenceAssets.LARGE,
                largeText = project,
                smallImageKey = smallImage(PresenceAssets.TOOL_TERMINAL),
                smallText = smallText("Terminal"),
                startTimestampSeconds = sessionStartedAtSeconds,
            )
            PresenceKind.RUNNING -> PresenceSnapshot(
                kind = kind,
                details = environment,
                state = "Running application",
                largeImageKey = PresenceAssets.LARGE,
                largeText = project,
                smallImageKey = smallImage(PresenceAssets.TOOL_TERMINAL),
                smallText = smallText("Terminal"),
                startTimestampSeconds = sessionStartedAtSeconds,
            )
            PresenceKind.CODING -> PresenceSnapshot(
                kind = kind,
                details = environment,
                state = fileName?.let { "Editing $it" } ?: "Editing a file",
                largeImageKey = PresenceAssets.LARGE,
                largeText = project,
                smallImageKey = smallImage(PresenceAssets.TOOL_EDITOR),
                smallText = smallText(language ?: "Code"),
                startTimestampSeconds = sessionStartedAtSeconds,
            )
            PresenceKind.TERMINAL -> PresenceSnapshot(
                kind = kind,
                details = environment,
                state = "Terminal session",
                largeImageKey = PresenceAssets.LARGE,
                largeText = project,
                smallImageKey = smallImage(PresenceAssets.TOOL_TERMINAL),
                smallText = smallText("Terminal"),
                startTimestampSeconds = sessionStartedAtSeconds,
            )
            PresenceKind.EXPLORING -> PresenceSnapshot(
                kind = kind,
                details = environment,
                state = "Exploring files",
                largeImageKey = PresenceAssets.LARGE,
                largeText = project,
                smallImageKey = smallImage(PresenceAssets.TOOL_FILES),
                smallText = smallText("Files"),
                startTimestampSeconds = sessionStartedAtSeconds,
            )
            PresenceKind.IDLE -> null
        }
    }

    /**
     * Returns the next snapshot only when it differs from the last published one. This keeps
     * Discord's presence rate limits and the JNI boundary quiet during ordinary terminal output.
     */
    fun nextSnapshot(): PresenceSnapshot? {
        val snapshot = snapshot() ?: return null
        if (snapshot.key == lastPublishedKey) return null
        lastPublishedKey = snapshot.key
        return snapshot
    }

    fun markPublished(snapshot: PresenceSnapshot) {
        lastPublishedKey = snapshot.key
    }

    fun resetPublishState() {
        lastPublishedKey = null
    }
}
