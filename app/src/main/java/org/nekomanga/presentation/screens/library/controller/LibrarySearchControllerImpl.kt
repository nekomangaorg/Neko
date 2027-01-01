package org.nekomanga.presentation.screens.library.controller

import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.nekomanga.constants.Constants.SEARCH_DEBOUNCE_MILLIS
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.domain.library.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [LibrarySearchController] scoped to the library screen. */
class LibrarySearchControllerImpl(
    private val scope: CoroutineScope,
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
) : LibrarySearchController {

    private val _state = MutableStateFlow(LibrarySearchState())
    override val state: StateFlow<LibrarySearchState> = _state.asStateFlow()

    override val debouncedSearchQueryFlow: Flow<String?> =
        _state
            .map { it.searchQuery to it.initialSearch }
            .distinctUntilChanged()
            .debounce { (query, initial) ->
                if (!query.isNullOrBlank() && query == initial) 0L else SEARCH_DEBOUNCE_MILLIS
            }
            .map { it.first?.trim() }
            .distinctUntilChanged()

    init {
        libraryPreferences
            .libraryRecentSearches()
            .changes()
            .map { searchesStr ->
                if (searchesStr.isBlank()) {
                    emptyList()
                } else {
                    searchesStr.split("\n").filter { it.isNotBlank() }
                }
            }
            .distinctUntilChanged()
            .observeAndUpdate(scope) { recentSearches ->
                _state.update { it.copy(recentSearches = recentSearches.toList()) }
            }
    }

    override fun search(searchQuery: String?) {
        _state.update { it.copy(searchQuery = searchQuery) }
    }

    override fun saveSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        scope.launchIO {
            val currentSearches =
                libraryPreferences
                    .libraryRecentSearches()
                    .get()
                    .split("\n")
                    .filter { it.isNotBlank() }
                    .toMutableList()

            currentSearches.remove(trimmed)
            currentSearches.add(0, trimmed)
            val newSearches = currentSearches.take(MAX_RECENT_SEARCHES).joinToString("\n")
            libraryPreferences.libraryRecentSearches().set(newSearches)
        }
    }

    override fun clearRecentSearches() {
        scope.launchIO { libraryPreferences.libraryRecentSearches().set("") }
    }

    override fun removeRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        scope.launchIO {
            val currentSearches =
                libraryPreferences
                    .libraryRecentSearches()
                    .get()
                    .split("\n")
                    .filter { it.isNotBlank() && it.trim() != trimmed }
                    .joinToString("\n")
            libraryPreferences.libraryRecentSearches().set(currentSearches)
        }
    }

    override fun deepLinkSearch(searchQuery: String) {
        _state.update { it.copy(searchQuery = searchQuery, initialSearch = searchQuery) }
    }

    override fun clearInitialSearch() {
        _state.update { it.copy(initialSearch = "") }
    }

    companion object {
        private const val MAX_RECENT_SEARCHES = 10
    }
}
