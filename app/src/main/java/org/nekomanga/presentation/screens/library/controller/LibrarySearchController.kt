package org.nekomanga.presentation.screens.library.controller

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Holds search query, deep link query, and recent search history state for the library screen. */
@Immutable
data class LibrarySearchState(
    val searchQuery: String? = null,
    val initialSearch: String = "",
    val recentSearches: List<String> = emptyList(),
)

/** Manages library search queries, deep link searches, and recent search history. */
interface LibrarySearchController {
    val state: StateFlow<LibrarySearchState>

    /** Emits trimmed search queries after applying debounce rules. */
    val debouncedSearchQueryFlow: Flow<String?>

    /** Updates the active search query. */
    fun search(searchQuery: String?)

    /** Saves [query] to recent library searches. */
    fun saveSearch(query: String)

    /** Clears all recent library searches. */
    fun clearRecentSearches()

    /** Removes [query] from recent library searches. */
    fun removeRecentSearch(query: String)

    /** Applies [searchQuery] from a deep link without debounce delay. */
    fun deepLinkSearch(searchQuery: String)

    /** Clears the initial deep link search marker after it loads. */
    fun clearInitialSearch()
}
