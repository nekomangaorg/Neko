package org.nekomanga.presentation.screens

import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

class MainBackStackTest {

    private val manga = Screens.Manga(1L)
    private val similar = Screens.Similar("uuid")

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
}
