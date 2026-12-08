package dev.nightshell.terminal.discord

/**
 * Discord application IDs are decimal Snowflakes. The build script applies the same rule so an
 * invalid value cannot enable the feature.
 */
internal object DiscordApplicationId {
    fun isValid(value: String): Boolean {
        if (value.isEmpty() || value.length > 20) return false
        if (!value.all { it in '0'..'9' }) return false
        return (value.toULongOrNull() ?: 0UL) != 0UL
    }
}
