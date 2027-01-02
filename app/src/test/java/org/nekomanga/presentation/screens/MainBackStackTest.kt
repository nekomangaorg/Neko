package org.nekomanga.presentation.screens

import androidx.navigation3.runtime.NavKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.nekomanga.presentation.components.AppBar

class MainBackStackTest {

    private val manga = Screens.Manga(1L)
    private val similar = Screens.Similar("uuid")
    private val mangaDexSettings = listOf(Screens.Settings.Main(Screens.Settings.MangaDex))
    private val readerSettings = listOf(Screens.Settings.Main(Screens.Settings.Reader))

    @Test
    fun `given two open screens when Back is pressed then only the top one closes`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga, similar)

        closeTopScreen(backStack)

        assertEquals(listOf(Screens.Feed, manga), backStack)
    }

    @Test
    fun `given one open screen when Back is pressed twice then the tab stays`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)

        repeat(2) { closeTopScreen(backStack) }

        assertEquals(listOf(Screens.Feed), backStack)
    }

    @Test
    fun `given the arrow of the top screen when it is tapped then that screen closes`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga, similar)
        var exits = 0

        closeScreen(backStack, similar, onLastScreen = { exits++ })

        assertEquals(listOf(Screens.Feed, manga), backStack)
        assertEquals(0, exits)
    }

    @Test
    fun `given the arrow of the only screen when it is tapped then Neko is left`() {
        val settings = Screens.Settings.Main(Screens.Settings.Reader)
        val backStack = mutableListOf<NavKey>(settings)
        var exits = 0

        closeScreen(backStack, settings, onLastScreen = { exits++ })

        assertEquals(listOf(settings), backStack)
        assertEquals(1, exits)
    }

    @Test
    fun `given one open screen when its arrow is tapped twice then the tab stays`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)
        var exits = 0

        repeat(2) { closeScreen(backStack, manga, onLastScreen = { exits++ }) }

        assertEquals(listOf(Screens.Feed), backStack)
        assertEquals(0, exits)
    }

    @Test
    fun `given a manga open twice when the top arrow is tapped twice then only that one closes`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga, similar, manga)
        var exits = 0

        repeat(2) { closeScreen(backStack, manga, onLastScreen = { exits++ }) }

        assertEquals(listOf(Screens.Feed, manga, similar), backStack)
        assertEquals(0, exits)
    }

    @Test
    fun `given the top screen when it opens another then that one goes on top`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)

        openScreen(backStack, manga, similar)

        assertEquals(listOf(Screens.Feed, manga, similar), backStack)
    }

    @Test
    fun `given a button tapped twice when the first tap opened its screen then the second opens nothing`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)

        repeat(2) { openScreen(backStack, manga, similar) }

        assertEquals(listOf(Screens.Feed, manga, similar), backStack)
    }

    @Test
    fun `given the More menu when an item is tapped twice then its screen opens once`() {
        assertEquals(
            listOf(Screens.Feed, Screens.Settings.Main()),
            tapMoreItemTwice { settingsClick() },
        )
        assertEquals(listOf(Screens.Feed, Screens.Stats), tapMoreItemTwice { statsClick() })
        assertEquals(listOf(Screens.Feed, Screens.About), tapMoreItemTwice { aboutClick() })
    }

    @Test
    fun `given open screens when a tag is searched then the library replaces them`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)

        openLibrarySearch(backStack, "Romance")

        assertEquals("Romance", (backStack.single() as Screens.Library).initialSearch)
    }

    @Test
    fun `given a library search when a manga in it searches the same tag then it gets a new key`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)
        openLibrarySearch(backStack, "Romance")
        val first = backStack.single()
        openScreen(backStack, first, manga)

        openLibrarySearch(backStack, "Romance")

        // Equal keys share their state, so the library would keep the search the user changed to
        assertNotEquals(first, backStack.single())
        assertEquals("Romance", (backStack.single() as Screens.Library).initialSearch)
    }

    @Test
    fun `given open screens when a settings link opens then Back returns to them`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, manga)

        openLink(backStack, mangaDexSettings, startingScreen = Screens.Library())

        assertEquals(Screens.Settings.MangaDex, openSettingsPage(backStack))
        closeTopScreen(backStack)
        assertEquals(listOf(Screens.Feed, manga), backStack)
    }

    @Test
    fun `given a link that started Neko when its settings close then the starting tab shows`() {
        val backStack = mutableListOf<NavKey>(Screens.Loading(false))

        openLink(backStack, mangaDexSettings, startingScreen = Screens.Feed)

        assertEquals(Screens.Settings.MangaDex, openSettingsPage(backStack))
        closeTopScreen(backStack)
        assertEquals(listOf(Screens.Feed), backStack)
    }

    @Test
    fun `given the reader below when it opens its settings then no other screen is below them`() {
        val backStack = mutableListOf<NavKey>(Screens.Loading(false))

        openLink(backStack, readerSettings, startingScreen = null)

        assertEquals(1, backStack.size)
        assertEquals(Screens.Settings.Reader, openSettingsPage(backStack))
    }

    @Test
    fun `given the reader settings when another settings link opens then it replaces them`() {
        val backStack = mutableListOf<NavKey>(Screens.Loading(false))
        openLink(backStack, readerSettings, startingScreen = null)

        openLink(backStack, mangaDexSettings, startingScreen = null)

        assertEquals(1, backStack.size)
        assertEquals(Screens.Settings.MangaDex, openSettingsPage(backStack))
    }

    @Test
    fun `given open settings when a settings link opens then one Back leaves the settings`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, Screens.Settings.Main())

        openLink(backStack, mangaDexSettings, startingScreen = Screens.Library())

        assertEquals(Screens.Settings.MangaDex, openSettingsPage(backStack))
        closeTopScreen(backStack)
        assertEquals(listOf(Screens.Feed), backStack)
    }

    @Test
    fun `given settings from a link when the same link opens again then they get a new key`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed)
        openLink(backStack, mangaDexSettings, startingScreen = Screens.Library())
        val first = backStack.last()

        openLink(backStack, mangaDexSettings, startingScreen = Screens.Library())

        // Equal keys share their state, so the settings would stay on the page the user moved to
        assertNotEquals(first, backStack.last())
        assertEquals(Screens.Settings.MangaDex, openSettingsPage(backStack))
        assertEquals(2, backStack.size)
    }

    @Test
    fun `given open screens when a manga link opens then its screens replace them`() {
        val backStack = mutableListOf<NavKey>(Screens.Feed, similar)

        openLink(backStack, listOf(Screens.Library(), manga), startingScreen = Screens.Feed)

        assertEquals(listOf(Screens.Library(), manga), backStack)
    }

    private fun openSettingsPage(backStack: List<NavKey>): NavKey? =
        (backStack.last() as Screens.Settings.Main).deepLink

    private fun tapMoreItemTwice(item: AppBar.MainDropdown.() -> Unit): List<NavKey> {
        val backStack = mutableListOf<NavKey>(Screens.Feed)
        val menu =
            mainDropdown(
                backStack,
                from = Screens.Feed,
                incognitoMode = false,
                incognitoModeClick = {},
                menuShowing = {},
            )
        repeat(2) { menu.item() }
        return backStack
    }
}
