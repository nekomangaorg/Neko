package org.nekomanga.presentation.screens

import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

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
}
