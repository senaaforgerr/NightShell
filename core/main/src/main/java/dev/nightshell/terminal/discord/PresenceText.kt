package dev.nightshell.terminal.discord

/**
 * Turns recorder values into short, path-free strings. Nothing here accepts file content,
 * environment variables, URLs or command text.
 */
object PresenceText {
    const val MAX_FILE_NAME = 48
    const val MAX_PROJECT_NAME = 64
    const val MAX_LANGUAGE_NAME = 32

    fun fileName(raw: String?): String? = shortName(raw, MAX_FILE_NAME)

    fun projectName(raw: String?): String? = shortName(raw, MAX_PROJECT_NAME)

    fun language(raw: String?): String? {
        val clean = clean(raw) ?: return null
        return clean.take(MAX_LANGUAGE_NAME)
    }

    fun environment(android: Boolean, ubuntuVersion: String): String =
        if (android) "Coding in Android" else "Coding in Ubuntu $ubuntuVersion"

    private fun shortName(raw: String?, limit: Int): String? {
        val clean = clean(raw) ?: return null
        if (clean == "." || clean == "..") return null
        return clean.take(limit)
    }

    private fun clean(raw: String?): String? {
        if (raw == null) return null
        val name = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filterNot { it.isISOControl() }
            .trim()
        return name.ifEmpty { null }
    }
}
