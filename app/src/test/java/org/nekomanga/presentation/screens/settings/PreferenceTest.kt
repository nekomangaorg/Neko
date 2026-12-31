package org.nekomanga.presentation.screens.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PreferenceTest {

    @Test
    fun `given null subtitle when formatListPreferenceSubtitle with label or null then returns null`() {
        // Given
        val subtitle: String? = null

        // When
        val withLabel = formatListPreferenceSubtitle(subtitle, "Cloudflare")
        val withNull = formatListPreferenceSubtitle(subtitle, null)

        // Then
        assertNull(withLabel)
        assertNull(withNull)
    }

    @Test
    fun `given default percent-s subtitle and non-null label when formatListPreferenceSubtitle then returns label`() {
        // Given
        val subtitle = "%s"
        val entryLabel = "Cloudflare"

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertEquals("Cloudflare", actual)
    }

    @Test
    fun `given default percent-s subtitle and null label when formatListPreferenceSubtitle then returns null`() {
        // Given
        val subtitle = "%s"
        val entryLabel: String? = null

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertNull(actual)
    }

    @Test
    fun `given positional format subtitle and non-null label when formatListPreferenceSubtitle then returns formatted string`() {
        // Given
        val subtitle = "DNS: %1\$s"
        val entryLabel = "Cloudflare"

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertEquals("DNS: Cloudflare", actual)
    }

    @Test
    fun `given positional format subtitle and null label when formatListPreferenceSubtitle then returns null`() {
        // Given
        val subtitle = "DNS: %1\$s"
        val entryLabel: String? = null

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertNull(actual)
    }

    @Test
    fun `given static subtitle without percent and null label when formatListPreferenceSubtitle then returns static subtitle`() {
        // Given
        val subtitle = "Static subtitle"

        // When
        val withNull = formatListPreferenceSubtitle(subtitle, null)
        val withLabel = formatListPreferenceSubtitle(subtitle, "Cloudflare")

        // Then
        assertEquals("Static subtitle", withNull)
        assertEquals("Static subtitle", withLabel)
    }

    @Test
    fun `given escaped percent static subtitle and null label when formatListPreferenceSubtitle then returns unescaped static string`() {
        // Given
        val staticWithText = "100%% static"
        val percentOnly = "100%%"

        // When
        val staticWithNull = formatListPreferenceSubtitle(staticWithText, null)
        val percentOnlyWithNull = formatListPreferenceSubtitle(percentOnly, null)
        val staticWithLabel = formatListPreferenceSubtitle(staticWithText, "Cloudflare")

        // Then
        assertEquals("100% static", staticWithNull)
        assertEquals("100%", percentOnlyWithNull)
        assertEquals("100% static", staticWithLabel)
    }

    @Test
    fun `given escaped percent with positional specifier and label when formatListPreferenceSubtitle then returns formatted string`() {
        // Given
        val subtitle = "100%% %1\$s"
        val entryLabel = "Cloudflare"

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertEquals("100% Cloudflare", actual)
    }

    @Test
    fun `given escaped percent with positional specifier and null label when formatListPreferenceSubtitle then returns null`() {
        // Given
        val subtitle = "100%% %1\$s"
        val entryLabel: String? = null

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertNull(actual)
    }

    @Test
    fun `given malformed unescaped percent subtitle when formatListPreferenceSubtitle then does not throw and returns entryLabel`() {
        // Given
        val subtitle = "100% safe"

        // When
        val withNull = formatListPreferenceSubtitle(subtitle, null)
        val withLabel = formatListPreferenceSubtitle(subtitle, "Cloudflare")

        // Then
        assertNull(withNull)
        assertEquals("Cloudflare", withLabel)
    }

    @Test
    fun `given incompatible integer format specifier when formatListPreferenceSubtitle then does not throw and returns entryLabel`() {
        // Given
        val subtitle = "Value: %d"

        // When
        val withLabel = formatListPreferenceSubtitle(subtitle, "Cloudflare")
        val withNull = formatListPreferenceSubtitle(subtitle, null)

        // Then
        assertEquals("Cloudflare", withLabel)
        assertNull(withNull)
    }

    @Test
    fun `given multi-argument format specifier when formatListPreferenceSubtitle then does not throw and returns entryLabel`() {
        // Given
        val subtitle = "%s / %s"

        // When
        val withLabel = formatListPreferenceSubtitle(subtitle, "Cloudflare")
        val withNull = formatListPreferenceSubtitle(subtitle, null)

        // Then
        assertEquals("Cloudflare", withLabel)
        assertNull(withNull)
    }

    @Test
    fun `given boolean format specifier and null label when formatListPreferenceSubtitle then returns null`() {
        // Given
        val subtitle = "Active: %b"
        val entryLabel: String? = null

        // When
        val actual = formatListPreferenceSubtitle(subtitle, entryLabel)

        // Then
        assertNull(actual)
    }

    @Test
    fun `given entryLabel containing percent sign when formatListPreferenceSubtitle then preserves literal percent`() {
        // Given
        val entryLabel = "50% off"

        // When
        val plainFormat = formatListPreferenceSubtitle("%s", entryLabel)
        val prefixedFormat = formatListPreferenceSubtitle("DNS: %s", entryLabel)

        // Then
        assertEquals("50% off", plainFormat)
        assertEquals("DNS: 50% off", prefixedFormat)
    }

    @Test
    fun `given empty label versus null label with prefixed format when formatListPreferenceSubtitle then distinguishes empty from null`() {
        // Given
        val subtitle = "DNS: %s"

        // When
        val withEmptyLabel = formatListPreferenceSubtitle(subtitle, "")
        val withNullLabel = formatListPreferenceSubtitle(subtitle, null)

        // Then
        assertEquals("DNS: ", withEmptyLabel)
        assertNull(withNullLabel)
    }
}
