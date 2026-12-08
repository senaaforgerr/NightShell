package dev.nightshell.terminal.discord

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordApplicationIdTest {
    @Test
    fun `accepts decimal Snowflakes`() {
        assertTrue(DiscordApplicationId.isValid("1234567890123456789"))
        assertTrue(DiscordApplicationId.isValid("18446744073709551615"))
    }

    @Test
    fun `rejects empty, zero, negative, and non-decimal values`() {
        assertFalse(DiscordApplicationId.isValid(""))
        assertFalse(DiscordApplicationId.isValid("0"))
        assertFalse(DiscordApplicationId.isValid("-1"))
        assertFalse(DiscordApplicationId.isValid("+1"))
        assertFalse(DiscordApplicationId.isValid("12a4"))
    }

    @Test
    fun `rejects values outside the unsigned 64-bit range`() {
        assertFalse(DiscordApplicationId.isValid("18446744073709551616"))
        assertFalse(DiscordApplicationId.isValid("99999999999999999999"))
        assertFalse(DiscordApplicationId.isValid("123456789012345678901"))
    }
}
