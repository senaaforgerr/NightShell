package dev.nightshell.terminal.discord

/**
 * Thin JNI boundary. The native library is only built when the Discord AAR is supplied, and it is
 * only loaded after the user enables the feature.
 */
object DiscordPresenceNative {
    @Volatile
    private var loaded = false

    fun load(): Boolean {
        if (loaded) return true
        return synchronized(this) {
            if (!loaded) {
                loaded = runCatching { System.loadLibrary("nightshell_discord") }.isSuccess
            }
            loaded
        }
    }

    fun start(applicationId: String, snapshot: PresenceSnapshot): Boolean = runCatching {
        nativeStart(
            applicationId,
            snapshot.details,
            snapshot.state,
            snapshot.largeImageKey,
            snapshot.largeText,
            snapshot.smallImageKey,
            snapshot.smallText,
            snapshot.startTimestampSeconds ?: 0L,
        )
    }.getOrDefault(false)

    fun update(snapshot: PresenceSnapshot) {
        runCatching {
            nativeUpdate(
                snapshot.details,
                snapshot.state,
                snapshot.largeImageKey,
                snapshot.largeText,
                snapshot.smallImageKey,
                snapshot.smallText,
                snapshot.startTimestampSeconds ?: 0L,
            )
        }
    }

    fun clear() {
        runCatching { nativeClear() }
    }

    fun stop() {
        runCatching { nativeStop() }
    }

    private external fun nativeStart(
        applicationId: String,
        details: String,
        state: String,
        largeImage: String,
        largeText: String,
        smallImage: String,
        smallText: String,
        startTimestampSeconds: Long,
    ): Boolean

    private external fun nativeUpdate(
        details: String,
        state: String,
        largeImage: String,
        largeText: String,
        smallImage: String,
        smallText: String,
        startTimestampSeconds: Long,
    )

    private external fun nativeClear()

    private external fun nativeStop()
}
