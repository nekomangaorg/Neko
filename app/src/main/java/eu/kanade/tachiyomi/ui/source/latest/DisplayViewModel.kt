package eu.kanade.tachiyomi.ui.source.latest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.map
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.category.CategoryUtil
import eu.kanade.tachiyomi.util.manga.filterVisibility
import eu.kanade.tachiyomi.util.manga.resyncDisplayManga
import eu.kanade.tachiyomi.util.manga.unique
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.repository.DisplayRepository
import org.nekomanga.domain.browse.DisplayScreenType
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.display.DisplayPageQuery
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.network.ResultError
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.util.paging.DefaultPaginator
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class DisplayViewModel
@Suppress("LongParameterList")
constructor(
    val displayScreenType: DisplayScreenType,
    private val displayRepository: DisplayRepository = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val securityPreferences: SecurityPreferences = Injekt.get(),
    private val categoryUseCases: CategoryUseCases = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val mangaUseCases: MangaUseCases = Injekt.get(),
) : ViewModel() {

    class Factory(private val serializableDisplayScreenType: SerializableDisplayScreenType) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DisplayViewModel(serializableDisplayScreenType.toDomain()) as T
        }
    }

    private val _displayScreenState =
        MutableStateFlow(
            DisplayScreenState(
                isList = preferences.browseAsList().get(),
                title = displayScreenType.title(),
                incognitoMode = securityPreferences.incognitoMode().get(),
                outlineCovers = libraryPreferences.outlineOnCovers().get(),
                dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
                isComfortableGrid =
                    libraryPreferences.layout().get() != LibraryDisplayMode.CompactGrid,
                rawColumnCount = libraryPreferences.gridSize().get(),
                libraryEntryVisibility = preferences.browseDisplayMode().get(),
            ),
        )
    val displayScreenState: StateFlow<DisplayScreenState> = _displayScreenState.asStateFlow()

    private val _navigationEvent = Channel<DisplayNavigationEvent>(Channel.BUFFERED)
    val navigationEvent: Flow<DisplayNavigationEvent> = _navigationEvent.receiveAsFlow()

    private val paginator =
        DefaultPaginator(
            initialKey = _displayScreenState.value.page,
            // loadNextItems starts the load, and onError and onSuccess end it
            onLoadUpdated = {},
            onRequest = { nextPage ->
                displayRepository.getPage(nextPage, displayScreenType.toPageQuery()).map { result ->
                    result.hasNextPage to listOf(result)
                }
            },
            getNextKey = { _displayScreenState.value.page + 1 },
            onError = { resultError ->
                _displayScreenState.update {
                    it.copy(
                        isLoading = false,
                        error =
                            when (resultError) {
                                is ResultError.Generic -> resultError.errorString
                                is ResultError.HttpError -> resultError.message
                                null -> ""
                            },
                    )
                }
            },
            onSuccess = { hasNextPage, items, newKey ->
                val isDisplayResult = _displayScreenState.value.isDisplayResult

                if (isDisplayResult) {
                    val results = items.first().displayResult
                    _displayScreenState.update { state ->
                        state.copy(
                            isLoading = false,
                            page = newKey,
                            endReached = !hasNextPage,
                            pagesWithoutNewItem =
                                if (results.isEmpty()) state.pagesWithoutNewItem + 1 else 0,
                            alternativeDisplay = results,
                        )
                    }
                } else {
                    _displayScreenState.update { state ->
                        val allDisplayManga =
                            (state.allDisplayManga + items.first().displayManga).distinctBy {
                                it.mangaId
                            }
                        val filteredDisplayManga =
                            allDisplayManga.filterVisibility(preferences).toList()
                        val showsNewTitle = filteredDisplayManga.size > state.visibleItemCount
                        state.copy(
                            isLoading = false,
                            page = newKey,
                            endReached = !hasNextPage,
                            pagesWithoutNewItem =
                                if (showsNewTitle) 0 else state.pagesWithoutNewItem + 1,
                            allDisplayManga = allDisplayManga.toList(),
                            filteredDisplayManga = filteredDisplayManga,
                        )
                    }
                }
            },
        )

    init {
        if (
            displayScreenType is DisplayScreenType.AuthorByName ||
                displayScreenType is DisplayScreenType.GroupByName
        ) {
            _displayScreenState.update { it.copy(isDisplayResult = true) }
        }
        loadNextItems()

        viewModelScope.launchIO {
            val categories = categoryUseCases.getCategories.get()
            _displayScreenState.update {
                it.copy(
                    categories = categories,
                    promptForCategories =
                        CategoryUtil.shouldShowCategoryPrompt(libraryPreferences, categories),
                )
            }
        }

        // distinctUntilChanged()
        // to prevent redundant state updates and UI recompositions.
        preferences.browseAsList().changes().observeAndUpdate(viewModelScope) {
            _displayScreenState.update { state -> state.copy(isList = it) }
        }

        preferences.browseDisplayMode().changes().observeAndUpdate(viewModelScope) { visibility ->
            _displayScreenState.update {
                it.copy(
                    libraryEntryVisibility = visibility,
                    filteredDisplayManga =
                        it.allDisplayManga.filterVisibility(preferences).toList(),
                    pagesWithoutNewItem = 0,
                )
            }
        }

        _displayScreenState
            .map { state -> state.page.takeIf { state.needsNextPage } }
            .observeAndUpdate(viewModelScope) { nextPage ->
                if (nextPage != null) loadNextItems()
            }
    }

    /** Loads the next page, or the page that failed, unless a page loads already. */
    fun loadNextItems() {
        val oldState = _displayScreenState.getAndUpdate { it.copy(isLoading = true, error = null) }
        if (oldState.isLoading) return
        viewModelScope.launchIO { paginator.loadNextItems() }
    }

    fun onResultItemClick(uuid: String) {
        val nextScreen =
            when (val type = displayScreenType) {
                is DisplayScreenType.AuthorByName ->
                    DisplayScreenType.AuthorWithUuid(title = type.title, authorUUID = uuid)
                is DisplayScreenType.GroupByName ->
                    DisplayScreenType.GroupByUuid(title = type.title, groupUUID = uuid)
                else -> null
            } ?: return

        viewModelScope.launch {
            _navigationEvent.send(
                DisplayNavigationEvent.NavigateToDisplay(nextScreen.toSerializable()),
            )
        }
    }

    fun toggleFavorite(mangaId: Long, categoryItems: List<CategoryItem>) {
        viewModelScope.launchIO {
            val isFavorite =
                mangaUseCases.toggleMangaFavorite(
                    mangaId = mangaId,
                    categoryItems = categoryItems,
                    categoriesProvider = { _displayScreenState.value.categories },
                ) ?: return@launchIO

            updateDisplayManga(mangaId, isFavorite)
        }
    }

    private fun updateDisplayManga(mangaId: Long, favorite: Boolean) {
        viewModelScope.launchIO {
            val index =
                _displayScreenState.value.allDisplayManga.indexOfFirst { it.mangaId == mangaId }
            if (index >= 0) {
                val tempDisplayManga =
                    _displayScreenState.value.allDisplayManga[index].copy(inLibrary = favorite)
                _displayScreenState.update {
                    it.copy(
                        allDisplayManga =
                            buildList {
                                addAll(it.allDisplayManga)
                                set(index, tempDisplayManga)
                            },
                    )
                }

                val filteredIndex =
                    _displayScreenState.value.filteredDisplayManga.indexOfFirst {
                        it.mangaId == mangaId
                    }
                if (filteredIndex >= 0) {
                    _displayScreenState.update {
                        it.copy(
                            filteredDisplayManga =
                                buildList {
                                    addAll(it.filteredDisplayManga)
                                    set(filteredIndex, tempDisplayManga)
                                },
                        )
                    }
                }
            }

            if (preferences.browseDisplayMode().get() != 0) {
                _displayScreenState.update {
                    it.copy(
                        filteredDisplayManga =
                            it.allDisplayManga.filterVisibility(preferences).toList(),
                    )
                }
            }
        }
    }

    /** Add New Category */
    fun addNewCategory(newCategory: String) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.addNewCategory(newCategory)
            _displayScreenState.update {
                it.copy(categories = categoryUseCases.getCategories.get())
            }
        }
    }

    fun switchDisplayMode() {
        preferences.browseAsList().set(!displayScreenState.value.isList)
    }

    fun switchLibraryEntryVisibility(visibility: Int) {
        preferences.browseDisplayMode().set(visibility)
    }

    fun updateMangaForChanges() {
        viewModelScope.launchIO {
            do {
                val oldList = _displayScreenState.value.allDisplayManga
                val newList = oldList.resyncDisplayManga(mangaRepository).unique().toList()
                // A list that changed meanwhile, for example by the next page, is read again
                val newState = _displayScreenState.updateAndGet {
                    if (it.allDisplayManga === oldList)
                        it.copy(
                            allDisplayManga = newList,
                            filteredDisplayManga = newList.filterVisibility(preferences).toList(),
                        )
                    else it
                }
            } while (newState.allDisplayManga !== newList)
        }
    }

    private fun DisplayScreenType.toPageQuery(): DisplayPageQuery =
        when (this) {
            is DisplayScreenType.LatestChapters -> DisplayPageQuery.LatestChapters
            is DisplayScreenType.FeedUpdates -> DisplayPageQuery.FeedUpdates
            is DisplayScreenType.RecentlyAdded -> DisplayPageQuery.RecentlyAdded
            is DisplayScreenType.PopularNewTitles -> DisplayPageQuery.PopularNewTitles
            is DisplayScreenType.List -> DisplayPageQuery.MangaList(listUUID)
            is DisplayScreenType.AuthorByName -> DisplayPageQuery.AuthorByName(title)
            is DisplayScreenType.AuthorWithUuid -> DisplayPageQuery.AuthorByUuid(authorUUID)
            is DisplayScreenType.GroupByName -> DisplayPageQuery.GroupByName(title)
            is DisplayScreenType.GroupByUuid -> DisplayPageQuery.GroupByUuid(groupUUID)
            is DisplayScreenType.Tag -> DisplayPageQuery.Tag(title)
        }
}
