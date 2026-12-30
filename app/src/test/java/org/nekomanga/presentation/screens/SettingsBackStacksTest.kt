package org.nekomanga.presentation.screens

import androidx.navigation3.runtime.NavKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SettingsBackStacksTest {

    private val list = Screens.Settings.Main()
    private val detailBackStack = mutableListOf<NavKey>(Screens.Settings.General)

    @Test
    fun `given a link when the window is wide then the list stays beside the linked screen`() {
        val backStack = startingSettingsScreens(Screens.Settings.Reader).toMutableList()

        arrangeSettingsScreens(isTablet = true, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
        assertEquals(listOf(Screens.Settings.Reader), detailBackStack)
    }

    @Test
    fun `given a link when the window is narrow then the linked screen opens on top of the list`() {
        val backStack = startingSettingsScreens(Screens.Settings.Reader).toMutableList()

        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)

        assertEquals(listOf(list, Screens.Settings.Reader), backStack)
    }

    @Test
    fun `given a closed linked screen when the activity is recreated then the list still shows`() {
        val backStack = startingSettingsScreens(Screens.Settings.Reader).toMutableList()
        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)
        backStack.removeLastOrNull()

        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
    }

    @Test
    fun `given no link when the window is wide then General shows beside the list`() {
        val backStack = startingSettingsScreens(null).toMutableList()

        arrangeSettingsScreens(isTablet = true, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
        assertEquals(listOf(Screens.Settings.General), detailBackStack)
    }

    @Test
    fun `given no link when the window is narrow then only the list is open`() {
        val backStack = startingSettingsScreens(null).toMutableList()

        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
    }

    @Test
    fun `given open screens when the window turns wide then they move beside the list`() {
        val backStack =
            mutableListOf<NavKey>(list, Screens.Settings.Library, Screens.Settings.Categories)

        arrangeSettingsScreens(isTablet = true, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
        assertEquals(
            listOf(Screens.Settings.Library, Screens.Settings.Categories),
            detailBackStack,
        )
    }

    @Test
    fun `given a detail screen when the activity is recreated on a wide window then it stays open`() {
        val backStack = mutableListOf<NavKey>(list)
        detailBackStack.clear()
        detailBackStack.add(Screens.Settings.Appearance)

        arrangeSettingsScreens(isTablet = true, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
        assertEquals(listOf(Screens.Settings.Appearance), detailBackStack)
    }

    @Test
    fun `given detail screens when the window turns narrow then they open on top of the list`() {
        val backStack = mutableListOf<NavKey>(list)
        detailBackStack.clear()
        detailBackStack.addAll(listOf(Screens.Settings.Library, Screens.Settings.Categories))

        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)

        assertEquals(
            listOf(list, Screens.Settings.Library, Screens.Settings.Categories),
            backStack,
        )
        assertEquals(listOf(Screens.Settings.General), detailBackStack)
    }

    @Test
    fun `given a closed detail screen when the activity is recreated then the list still shows`() {
        val backStack = mutableListOf<NavKey>(list)
        detailBackStack.clear()
        detailBackStack.add(Screens.Settings.Library)
        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)
        backStack.removeLastOrNull()

        arrangeSettingsScreens(isTablet = false, backStack, detailBackStack)

        assertEquals(listOf(list), backStack)
    }

    @Test
    fun `given the categories screen when it closes then Library settings shows`() {
        val backStack =
            mutableListOf<NavKey>(list, Screens.Settings.Library, Screens.Settings.Categories)

        closeSettingsScreen(backStack)

        assertEquals(listOf(list, Screens.Settings.Library), backStack)
    }

    @Test
    fun `given a screen opened from the list when it closes then the list shows`() {
        val backStack = mutableListOf<NavKey>(list, Screens.Settings.Library)

        closeSettingsScreen(backStack)

        assertEquals(listOf(list), backStack)
    }

    @Test
    fun `given only the list when NavDisplay gets a late Back then the list stays open`() {
        val backStack = mutableListOf<NavKey>(list)

        closeSettingsScreen(backStack)

        assertEquals(listOf(list), backStack)
    }

    @Test
    fun `given an arrow tapped twice then only its own screen closes`() {
        val backStack =
            mutableListOf<NavKey>(list, Screens.Settings.Library, Screens.Settings.Categories)

        repeat(2) { closeSettingsScreen(backStack, from = Screens.Settings.Categories) }

        assertEquals(listOf(list, Screens.Settings.Library), backStack)
    }

    @Test
    fun `given a screen opening on top when the arrow below is tapped then it stays open`() {
        val backStack =
            mutableListOf<NavKey>(list, Screens.Settings.Library, Screens.Settings.Categories)

        closeSettingsScreen(backStack, from = Screens.Settings.Library)

        assertEquals(
            listOf(list, Screens.Settings.Library, Screens.Settings.Categories),
            backStack,
        )
    }

    @Test
    fun `given a row tapped twice then its screen opens once`() {
        val backStack = mutableListOf<NavKey>(list)

        repeat(2) { openSettingsScreen(backStack, from = list, Screens.Settings.Library) }

        assertEquals(listOf(list, Screens.Settings.Library), backStack)
    }

    @Test
    fun `given two rows tapped at once then only the first screen opens`() {
        val backStack = mutableListOf<NavKey>(list)

        openSettingsScreen(backStack, from = list, Screens.Settings.Library)
        openSettingsScreen(backStack, from = list, Screens.Settings.Reader)

        assertEquals(listOf(list, Screens.Settings.Library), backStack)
    }
}
