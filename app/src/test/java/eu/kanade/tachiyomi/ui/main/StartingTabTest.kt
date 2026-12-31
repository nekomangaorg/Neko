package eu.kanade.tachiyomi.ui.main

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.nekomanga.presentation.screens.Screens

class StartingTabTest {

    private val manga = Screens.Manga(1L)

    @Test
    fun `given the Library or the Feed when Neko is left then it is the last used tab`() {
        assertEquals(LIBRARY, lastUsedTab(listOf(Screens.Library())))
        assertEquals(FEED, lastUsedTab(listOf(Screens.Feed)))
    }

    @Test
    fun `given a screen on top of a tab when Neko is left then the tab counts`() {
        assertEquals(LIBRARY, lastUsedTab(listOf(Screens.Library(), Screens.Settings.Main())))
        assertEquals(FEED, lastUsedTab(listOf(Screens.Feed, manga)))
    }

    @Test
    fun `given Browse when Neko is left then the last used tab does not change`() {
        assertNull(lastUsedTab(listOf(Screens.Browse())))
        assertNull(lastUsedTab(listOf(Screens.Browse("title"), manga)))
    }

    @Test
    fun `given the settings of the reader when Neko is left then the last used tab does not change`() {
        assertNull(lastUsedTab(listOf(Screens.Settings.Main(Screens.Settings.Reader))))
    }

    @Test
    fun `given a link that still loads when Neko is left then the last used tab does not change`() {
        assertNull(lastUsedTab(listOf(Screens.Loading(false))))
        assertNull(lastUsedTab(emptyList()))
    }

    @Test
    fun `given Last used when Neko starts then it opens the last used tab`() {
        assertEquals(Screens.Library(), startingTabScreen(startingTab = 1, LIBRARY))
        assertEquals(Screens.Feed, startingTabScreen(startingTab = 1, FEED))
    }

    @Test
    fun `given Last used from an old version when Neko starts then it opens the last used tab`() {
        assertEquals(Screens.Library(), startingTabScreen(startingTab = 0, LIBRARY))
        assertEquals(Screens.Feed, startingTabScreen(startingTab = 0, FEED))
    }

    @ParameterizedTest
    @ValueSource(ints = [LIBRARY, FEED])
    fun `given a fixed tab when Neko starts then the last used tab does not matter`(
        lastUsedTab: Int,
    ) {
        assertEquals(Screens.Library(), startingTabScreen(startingTab = -1, lastUsedTab))
        assertEquals(Screens.Feed, startingTabScreen(startingTab = -2, lastUsedTab))
        assertEquals(Screens.Browse(), startingTabScreen(startingTab = -3, lastUsedTab))
    }

    @Test
    fun `given an unknown setting when Neko starts then it opens the Library`() {
        assertEquals(Screens.Library(), startingTabScreen(startingTab = 99, FEED))
    }

    private companion object {
        const val LIBRARY = 0
        const val FEED = 1
    }
}
