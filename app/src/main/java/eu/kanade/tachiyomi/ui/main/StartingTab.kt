package eu.kanade.tachiyomi.ui.main

import androidx.navigation3.runtime.NavKey
import org.nekomanga.presentation.screens.Screens

/**
 * Returns the tab to save as the last used tab: 0 for the Library, 1 for the Feed. The first screen
 * of [backStack] selects the tab. Returns null for all other first screens, for example Browse. The
 * saved tab must not change then.
 */
internal fun lastUsedTab(backStack: List<NavKey>): Int? =
    when (backStack.firstOrNull()) {
        is Screens.Library -> 0
        is Screens.Feed -> 1
        else -> null
    }

/** Returns the first screen for the value of the "Starting screen" setting. */
internal fun startingTabScreen(startingTab: Int, lastUsedTab: Int): NavKey =
    when (startingTab) {
        // "Last used". Neko 3.1 and older saved the last used tab in the setting itself, so 0 is
        // also a value of "Last used".
        0,
        1 -> if (lastUsedTab == 0) Screens.Library() else Screens.Feed

        -2 -> Screens.Feed
        -3 -> Screens.Browse()
        else -> Screens.Library()
    }
