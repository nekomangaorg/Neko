package org.nekomanga.presentation.components.theme

import androidx.appcompat.app.AppCompatDelegate
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.R
import org.nekomanga.domain.theme.Themes
import org.nekomanga.presentation.theme.followsSystem
import org.nekomanga.presentation.theme.isDarkTheme
import org.nekomanga.presentation.theme.styleRes

class ThemeSelectorTest {

    @Test
    fun `given MODE_NIGHT_YES when checking light theme row then returns false even if theme matches lightAppTheme`() {
        val result =
            isSelected(
                theme = Themes.Neko,
                isDarkTheme = false,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_YES,
            )

        assertFalse(result)
    }

    @Test
    fun `given MODE_NIGHT_YES when checking matching dark theme row then returns true`() {
        val result =
            isSelected(
                theme = Themes.Purple,
                isDarkTheme = true,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_YES,
            )

        assertTrue(result)
    }

    @Test
    fun `given MODE_NIGHT_YES when checking non-matching dark theme row then returns false`() {
        val result =
            isSelected(
                theme = Themes.Neko,
                isDarkTheme = true,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_YES,
            )

        assertFalse(result)
    }

    @Test
    fun `given MODE_NIGHT_NO when checking dark theme row then returns false even if theme matches darkAppTheme`() {
        val result =
            isSelected(
                theme = Themes.Purple,
                isDarkTheme = true,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_NO,
            )

        assertFalse(result)
    }

    @Test
    fun `given MODE_NIGHT_NO when checking matching light theme row then returns true`() {
        val result =
            isSelected(
                theme = Themes.Neko,
                isDarkTheme = false,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_NO,
            )

        assertTrue(result)
    }

    @Test
    fun `given MODE_NIGHT_FOLLOW_SYSTEM when checking matching light and dark rows then both return true`() {
        val lightSelected =
            isSelected(
                theme = Themes.Neko,
                isDarkTheme = false,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            )
        val darkSelected =
            isSelected(
                theme = Themes.Purple,
                isDarkTheme = true,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            )

        assertTrue(lightSelected)
        assertTrue(darkSelected)
    }

    @Test
    fun `given MODE_NIGHT_FOLLOW_SYSTEM when checking non-matching themes then both return false`() {
        val lightSelected =
            isSelected(
                theme = Themes.Purple,
                isDarkTheme = false,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            )
        val darkSelected =
            isSelected(
                theme = Themes.Neko,
                isDarkTheme = true,
                darkAppTheme = Themes.Purple,
                lightAppTheme = Themes.Neko,
                nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            )

        assertFalse(lightSelected)
        assertFalse(darkSelected)
    }

    @Test
    fun `given supportsDynamic false when filtering available themes then Monet is excluded`() {
        val lightThemes = availableThemes(darkThemeSelector = false, supportsDynamic = false)
        val darkThemes = availableThemes(darkThemeSelector = true, supportsDynamic = false)

        assertFalse(lightThemes.any { it.styleRes() == R.style.Theme_Neko_Monet })
        assertFalse(darkThemes.any { it.styleRes() == R.style.Theme_Neko_Monet })
    }

    @Test
    fun `given supportsDynamic true when filtering available themes then Monet is included`() {
        val lightThemes = availableThemes(darkThemeSelector = false, supportsDynamic = true)
        val darkThemes = availableThemes(darkThemeSelector = true, supportsDynamic = true)

        assertTrue(lightThemes.any { it.styleRes() == R.style.Theme_Neko_Monet })
        assertTrue(darkThemes.any { it.styleRes() == R.style.Theme_Neko_Monet })
    }

    @Test
    fun `given light selector when filtering available themes then only light or follow-system themes are returned`() {
        val lightThemes = availableThemes(darkThemeSelector = false, supportsDynamic = true)

        assertTrue(lightThemes.isNotEmpty())
        assertTrue(lightThemes.all { !it.isDarkTheme() || it.followsSystem() })
    }

    @Test
    fun `given dark selector when filtering available themes then only dark or follow-system themes are returned`() {
        val darkThemes = availableThemes(darkThemeSelector = true, supportsDynamic = true)

        assertTrue(darkThemes.isNotEmpty())
        assertTrue(darkThemes.all { it.isDarkTheme() || it.followsSystem() })
    }
}
