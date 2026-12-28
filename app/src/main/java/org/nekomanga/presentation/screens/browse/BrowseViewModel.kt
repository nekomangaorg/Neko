package org.nekomanga.presentation.screens.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import eu.kanade.tachiyomi.data.database.models.BrowseFilterImpl
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.ui.source.latest.DisplayScreenType
import eu.kanade.tachiyomi.util.category.CategoryUtil
import eu.kanade.tachiyomi.util.manga.filterVisibility
import eu.kanade.tachiyomi.util.manga.resyncDisplayManga
import eu.kanade.tachiyomi.util.manga.resyncHomePageManga
import eu.kanade.tachiyomi.util.manga.unique
import eu.kanade.tachiyomi.util.manga.updateVisibility
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.json.Json
import org.nekomanga.R
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.BrowseFilterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.repository.BrowseRepository
import org.nekomanga.domain.browse.BrowseHomeSection
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.filter.DexFilters
import org.nekomanga.domain.filter.Filter
import org.nekomanga.domain.filter.QueryType
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.MangaContentRating
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.network.message
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.library.LibraryDisplayMode
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.filter.CalculateDexFilterUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.util.paging.DefaultPaginator
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

class BrowseViewModel : ViewModel() {
    private val browseRepository: BrowseRepository = Injekt.get()
    val preferences: PreferencesHelper = Injekt.get()
    private val libraryPreferences: LibraryPreferences = Injekt.get()
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get()
    private val mangaDexPreferences: MangaDexPreferences = Injekt.get()
    val securityPreferences: SecurityPreferences = Injekt.get()

    private val categoryUseCases: CategoryUseCases by injectLazy()

    val browseFilterRepository: BrowseFilterRepository = Injekt.get()

    private val mangaRepository: MangaRepository = Injekt.get()

    private val mangaUseCases: MangaUseCases by injectLazy()
    private val calculateDexFilter: CalculateDexFilterUseCase by injectLazy()

    private val _browseScreenState =
        MutableStateFlow(
            BrowseScreenState(
                isList = preferences.browseAsList().get(),
                libraryEntryVisibility = preferences.browseDisplayMode().get(),
                outlineCovers = libraryPreferences.outlineOnCovers().get(),
                dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
                isComfortableGrid =
                    libraryPreferences.layout().get() != LibraryDisplayMode.CompactGrid,
                rawColumnCount = libraryPreferences.gridSize().get(),
                filters = createInitialDexFilter(""),
                defaultContentRatings = mangaDexPreferences.visibleContentRatings().get().toSet(),
                screenType = BrowseScreenType.Homepage,
            ),
        )
    val browseScreenState: StateFlow<BrowseScreenState> = _browseScreenState.asStateFlow()

    private data class RawSavedFilter(
        val entity: BrowseFilterImpl,
        val parsedFilters: DexFilters?,
    )

    private val _rawSavedFilters = MutableStateFlow<List<RawSavedFilter>>(emptyList())

    private val _deepLinkManga = MutableStateFlow<Long?>(null)
    val deepLinkMangaFlow = _deepLinkManga.asStateFlow()

    private val _navigateEvent = Channel<NavigationEvent>(Channel.BUFFERED)
    val navigateEvent = _navigateEvent.receiveAsFlow()

    fun initSearch(titleQuery: String) {
        if (_browseScreenState.value.deepLinkHandled) return
        val filters = createInitialDexFilter(titleQuery)
        _browseScreenState.update {
            it.copy(deepLinkHandled = true, filters = filters, searchFilters = filters)
        }
        getSearchPage()
    }

    private fun createInitialDexFilter(incomingQuery: String): DexFilters {
        val enabledContentRatings = mangaDexPreferences.visibleContentRatings().get()
        val contentRatings =
            MangaContentRating.getOrdered()
                .map { Filter.ContentRating(it, enabledContentRatings.contains(it.key)) }
                .toList()

        return DexFilters(
            query = Filter.Query(incomingQuery, QueryType.Title),
            contentRatings = contentRatings,
            contentRatingVisible = mangaDexPreferences.showContentRatingFilter().get(),
        )
    }

    /** Changes the state, unless a newer list than [listId] started. */
    private inline fun updateList(listId: Int, change: (BrowseScreenState) -> BrowseScreenState) {
        _browseScreenState.update { state -> if (state.listId == listId) change(state) else state }
    }

    // Each search gets its own, so that it does not wait for the request of the last search
    @Volatile private var paginator = newPaginator(_browseScreenState.value.listId)

    private fun newPaginator(listId: Int) =
        DefaultPaginator(
            initialKey = _browseScreenState.value.page,
            onLoadUpdated = { isLoading ->
                // onError and onSuccess end the load. The next one can run already at this point.
                if (isLoading) updateList(listId) { it.copy(pageLoading = true) }
            },
            onRequest = {
                browseRepository.getSearchPage(
                    browseScreenState.value.page,
                    browseScreenState.value.searchFilters,
                )
            },
            getNextKey = { _browseScreenState.value.page + 1 },
            onError = { resultError ->
                updateList(listId) {
                    it.withError(
                            BrowseScreenType.Filter,
                            UiText.String(
                                when (resultError) {
                                    is ResultError.Generic -> resultError.errorString
                                    else -> (resultError as ResultError.HttpError).message
                                },
                            ),
                        )
                        .copy(pageLoading = false)
                }
            },
            onSuccess = { hasNextPage, items, nextKey ->
                updateList(listId) { state ->
                    val allDisplayManga =
                        (state.displayMangaHolder.allDisplayManga + items).distinctBy { it.url }
                    val filteredDisplayManga =
                        allDisplayManga.filterVisibility(preferences).toList()
                    val showsNewTitle = filteredDisplayManga.size > state.visibleItemCount
                    state.copy(
                        displayMangaHolder =
                            DisplayMangaHolder(
                                BrowseScreenType.Filter,
                                allDisplayManga.toList(),
                                filteredDisplayManga.toList(),
                            ),
                        loadingTabs = state.loadingTabs - BrowseScreenType.Filter,
                        pageLoading = false,
                        page = nextKey,
                        endReached = !hasNextPage,
                        pagesWithoutNewItem =
                            if (showsNewTitle) 0 else state.pagesWithoutNewItem + 1,
                    )
                }
            },
        )

    init {
        isOnline(BrowseScreenType.Homepage)

        if (_browseScreenState.value.firstLoad) {
            if (browseScreenState.value.filters.query.text.isNotBlank()) {
                getSearchPage()
            } else {
                getHomepage()
            }
        }

        updateBrowseFilters(_browseScreenState.value.firstLoad)
        _browseScreenState.update { it.copy(firstLoad = false) }

        combine(
                _rawSavedFilters,
                _browseScreenState.map { it.filters }.distinctUntilChanged(),
            ) { rawFilters, currentFilters ->
                rawFilters.map { raw ->
                    SavedFilterUiModel(
                        id = raw.entity.id ?: 0L,
                        name = raw.entity.name,
                        isDefault = raw.entity.default,
                        isSelected =
                            raw.parsedFilters != null && raw.parsedFilters == currentFilters,
                    )
                }
            }
            .distinctUntilChanged()
            .onEach { savedFilters ->
                _browseScreenState.update { it.copy(savedFilters = savedFilters) }
            }
            .launchIn(viewModelScope)

        viewModelScope.launchIO {
            val categories = categoryUseCases.getCategories.get()

            _browseScreenState.update {
                it.copy(
                    categories = categories,
                    promptForCategories =
                        CategoryUtil.shouldShowCategoryPrompt(libraryPreferences, categories),
                )
            }
        }
        preferences.browseAsList().changes().observeAndUpdate(viewModelScope) { isList ->
            _browseScreenState.update { state -> state.copy(isList = isList) }
        }

        preferences.useVividColorHeaders().changes().observeAndUpdate(viewModelScope) { enabled ->
            _browseScreenState.update { it.copy(useVividColorHeaders = enabled) }
        }

        securityPreferences.incognitoMode().changes().observeAndUpdate(viewModelScope) {
            _browseScreenState.update { state -> state.copy(incognitoMode = it) }
        }

        browseRepository.isLoggedInFlow().observeAndUpdate(viewModelScope) {
            _browseScreenState.update { state -> state.copy(isLoggedIn = it) }
        }

        preferences.browseDisplayMode().changes().observeAndUpdate(viewModelScope) { visibility ->
            _browseScreenState.update { it.copy(libraryEntryVisibility = visibility) }
            viewModelScope.launchIO {
                _browseScreenState.update {
                    it.copy(homePageManga = it.homePageManga.updateVisibility(preferences))
                }
            }
            viewModelScope.launchIO {
                _browseScreenState.update {
                    it.copy(
                        displayMangaHolder =
                            it.displayMangaHolder.copy(
                                filteredDisplayManga =
                                    it.displayMangaHolder.allDisplayManga
                                        .filterVisibility(preferences)
                                        .toList(),
                                groupedDisplayManga =
                                    it.displayMangaHolder.groupedDisplayManga
                                        .map { (stringRes, mangaList) ->
                                            stringRes to
                                                mangaList.updateVisibility(preferences).toList()
                                        }
                                        .toMap(),
                            ),
                        pagesWithoutNewItem = 0,
                    )
                }
            }
        }

        _browseScreenState
            .map { state -> (state.listId to state.page).takeIf { state.needsNextPage } }
            .observeAndUpdate(viewModelScope) { nextPage ->
                if (nextPage != null) loadNextItems()
            }
    }

    /** Loads the next page of the search, unless a page loads already. */
    fun loadNextItems() {
        // The results of a search that the user left are not shown again
        if (_browseScreenState.value.screenType != BrowseScreenType.Filter) return
        val oldState = _browseScreenState.getAndUpdate { it.copy(pageLoading = true) }
        if (oldState.pageLoading) return
        viewModelScope.launchIO { paginator.loadNextItems() }
    }

    /** Returns false if the homepage loads already, so that it has one load at a time. */
    private fun startLoadingHomepage(): Boolean {
        val oldState = _browseScreenState.getAndUpdate { state ->
            state.copy(
                loadingTabs = state.loadingTabs + BrowseScreenType.Homepage,
                tabErrors = state.tabErrors - BrowseScreenType.Homepage,
            )
        }
        return BrowseScreenType.Homepage !in oldState.loadingTabs
    }

    private fun getHomepage() {
        if (!startLoadingHomepage()) return
        viewModelScope.launchIO {
            if (!isOnline(BrowseScreenType.Homepage)) return@launchIO
            browseRepository
                .getHomePage()
                .onErr { resultError ->
                    _browseScreenState.update { state ->
                        state.withError(
                            BrowseScreenType.Homepage,
                            UiText.String(resultError.message()),
                        )
                    }
                }
                .onOk { sections ->
                    _browseScreenState.update { state ->
                        state.copy(
                            homePageManga =
                                sections.toHomePageManga().updateVisibility(preferences),
                            loadingTabs = state.loadingTabs - BrowseScreenType.Homepage,
                        )
                    }
                }
        }
    }

    private fun getFollows(forceUpdate: Boolean) {
        val oldState = _browseScreenState.value
        if (BrowseScreenType.Follows in oldState.loadingTabs) return
        // Before the network check, so that loaded follows also show without a network
        if (!forceUpdate && oldState.displayMangaHolder.resultType == BrowseScreenType.Follows)
            return
        val listId =
            _browseScreenState.updateAndGet { it.withNewList(BrowseScreenType.Follows) }.listId
        viewModelScope.launchIO {
            if (!isOnline(BrowseScreenType.Follows)) return@launchIO
            browseRepository
                .getFollows()
                .onErr {
                    updateList(listId) { state ->
                        state.withError(BrowseScreenType.Follows, UiText.String(it.message()))
                    }
                }
                .onOk {
                    val groupedManga =
                        it.updateVisibility(preferences)
                            .groupBy { manga -> manga.displayTextRes!! }
                            .map { entry ->
                                entry.key to
                                    entry.value
                                        .map { manga -> manga.copy(displayTextRes = null) }
                                        .toList()
                            }
                            .toMap()
                            .toMap()

                    updateList(listId) { state ->
                        state.copy(
                            displayMangaHolder =
                                DisplayMangaHolder(
                                    resultType = BrowseScreenType.Follows,
                                    allDisplayManga = it.distinctBy { manga -> manga.url }.toList(),
                                    filteredDisplayManga =
                                        it.filterVisibility(preferences).toList(),
                                    groupedDisplayManga = groupedManga,
                                ),
                            loadingTabs = state.loadingTabs - BrowseScreenType.Follows,
                        )
                    }
                }
        }
    }

    fun retry() {
        when (browseScreenState.value.screenType) {
            BrowseScreenType.Homepage -> getHomepage()
            BrowseScreenType.Follows -> getFollows(forceUpdate = true)
            else -> getSearchPage()
        }
    }

    fun getSearchPage() {
        // Select the tab before the network check, so that Retry runs the search again
        val newState = _browseScreenState.updateAndGet { state ->
            state
                .withNewList(BrowseScreenType.Filter)
                .copy(
                    page = 1,
                    pagesWithoutNewItem = 0,
                    screenType = BrowseScreenType.Filter,
                    displayMangaHolder =
                        DisplayMangaHolder(
                            resultType = BrowseScreenType.Filter,
                            allDisplayManga = listOf(),
                            filteredDisplayManga = listOf(),
                        ),
                )
        }
        val searchPaginator = newPaginator(newState.listId)
        paginator = searchPaginator
        viewModelScope.launchIO {
            if (!isOnline(BrowseScreenType.Filter)) return@launchIO

            searchPaginator.loadNextItems()
        }
    }

    /**
     * Runs the search of the filter sheet. Author, group and list searches open their own screen,
     * so Browse does not change.
     */
    fun search() {
        viewModelScope.launchIO {
            // If no new search is provided, we use the existing filters in state
            val filters = browseScreenState.value.filters
            val currentMode = filters.queryMode
            val currentQuery = filters.query.text

            when (currentMode) {
                QueryType.Author -> {
                    _navigateEvent.send(
                        NavigationEvent.NavigateToDisplay(
                            DisplayScreenType.AuthorByName(UiText.String(currentQuery)),
                        ),
                    )
                }

                QueryType.Group -> {
                    _navigateEvent.send(
                        NavigationEvent.NavigateToDisplay(
                            DisplayScreenType.GroupByName(UiText.String(currentQuery)),
                        ),
                    )
                }

                QueryType.List -> {
                    _navigateEvent.send(
                        NavigationEvent.NavigateToDisplay(
                            DisplayScreenType.List(
                                title = UiText.String(""),
                                listUUID = currentQuery,
                            ),
                        ),
                    )
                }

                else -> {
                    // Standard Title/Tag search
                    _browseScreenState.update { it.copy(searchFilters = filters) }
                    getSearchPage()
                }
            }
        }
    }

    fun otherClick(uuid: String) {}

    fun onDeepLinkMangaHandled() {
        _deepLinkManga.value = null
    }

    fun randomManga() {
        if (!startLoadingHomepage()) return
        viewModelScope.launchIO {
            browseRepository
                .getRandomManga()
                .onErr { error ->
                    _browseScreenState.update {
                        it.withError(BrowseScreenType.Homepage, UiText.String(error.message()))
                    }
                }
                .onOk { displayManga ->
                    _browseScreenState.update {
                        it.copy(loadingTabs = it.loadingTabs - BrowseScreenType.Homepage)
                    }
                    _deepLinkManga.value = displayManga.mangaId
                }
        }
    }

    fun toggleFavorite(mangaId: Long, categoryItems: List<CategoryItem>) {
        viewModelScope.launchIO {
            val isFavorite =
                mangaUseCases.toggleMangaFavorite(
                    mangaId = mangaId,
                    categoryItems = categoryItems,
                    categoriesProvider = { _browseScreenState.value.categories },
                ) ?: return@launchIO

            updateDisplayManga(mangaId, isFavorite)
        }
    }

    private fun updateDisplayManga(mangaId: Long, favorite: Boolean) {
        val isVisible =
            when (preferences.browseDisplayMode().get() % 3) {
                LibraryEntryVisibility.SHOW_IN_LIBRARY -> favorite
                LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY -> !favorite
                else -> true
            }
        viewModelScope.launchIO {
            _browseScreenState.update {
                val updatedHomePage =
                    it.homePageManga
                        .map { homePageManga ->
                            val list = homePageManga.displayManga
                            val index = list.indexOfFirst { manga -> manga.mangaId == mangaId }
                            if (index == -1) homePageManga
                            else
                                homePageManga.copy(
                                    displayManga =
                                        buildList {
                                            addAll(list)
                                            set(
                                                index,
                                                list[index].copy(
                                                    inLibrary = favorite,
                                                    isVisible = isVisible,
                                                ),
                                            )
                                        },
                                )
                        }
                        .toList()
                val list = it.displayMangaHolder.allDisplayManga
                val index = list.indexOfFirst { it.mangaId == mangaId }
                if (index == -1) it.copy(homePageManga = updatedHomePage)
                else {
                    val tempList = buildList {
                        addAll(list)
                        set(index, list[index].copy(inLibrary = favorite, isVisible = isVisible))
                    }
                    it.copy(
                        homePageManga = updatedHomePage,
                        displayMangaHolder =
                            it.displayMangaHolder.copy(
                                allDisplayManga = tempList,
                                filteredDisplayManga = tempList.filterVisibility(preferences),
                                groupedDisplayManga =
                                    it.displayMangaHolder.groupedDisplayManga.mapValues { (_, list)
                                        ->
                                        val index = list.indexOfFirst { manga ->
                                            manga.mangaId == mangaId
                                        }
                                        if (index == -1) list
                                        else
                                            buildList {
                                                addAll(list)
                                                set(
                                                    index,
                                                    list[index].copy(
                                                        inLibrary = favorite,
                                                        isVisible = isVisible,
                                                    ),
                                                )
                                            }
                                    },
                            ),
                    )
                }
            }
        }
    }

    fun saveFilter(name: String) {
        viewModelScope.launchIO {
            val browseFilter =
                BrowseFilterImpl(
                    name = name,
                    dexFilters = Json.encodeToString(browseScreenState.value.filters),
                )
            browseFilterRepository.insertBrowseFilter(browseFilter)
            updateBrowseFilters()
        }
    }

    fun loadFilter(name: String) {
        viewModelScope.launchIO {
            val matching =
                _rawSavedFilters.value.firstOrNull {
                    it.entity.name.equals(name, ignoreCase = true)
                } ?: return@launchIO
            val dexFilters =
                matching.parsedFilters
                    ?: runCatching { Json.decodeFromString<DexFilters>(matching.entity.dexFilters) }
                        .onFailure { TimberKt.e(it) { "Failed to decode saved filter $name" } }
                        .getOrNull()
                    ?: return@launchIO
            _browseScreenState.update { it.copy(filters = dexFilters) }
        }
    }

    fun markFilterAsDefault(name: String, makeDefault: Boolean) {
        viewModelScope.launchIO {
            val updatedFilters =
                _rawSavedFilters.value.map { raw ->
                    val entity = raw.entity
                    if (entity.name == name) {
                        entity.copy(default = makeDefault)
                    } else {
                        entity.copy(default = false)
                    }
                }
            browseFilterRepository.insertBrowseFilters(updatedFilters)
            updateBrowseFilters()
        }
    }

    fun deleteFilter(name: String) {
        viewModelScope.launchIO {
            browseFilterRepository.deleteBrowseFilterByName(name)
            updateBrowseFilters()
        }
    }

    fun resetFilter() {
        viewModelScope.launchIO {
            val resetFilters = createInitialDexFilter("")
            _browseScreenState.update { it.copy(filters = resetFilters) }
        }
    }

    fun filterChanged(newFilter: Filter) {
        viewModelScope.launchIO {
            _browseScreenState.update {
                it.copy(filters = calculateDexFilter(it.filters, newFilter))
            }
        }
    }

    /** Add New Category */
    fun addNewCategory(newCategory: String) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.addNewCategory(newCategory)
            _browseScreenState.update { it.copy(categories = categoryUseCases.getCategories.get()) }
        }
    }

    fun switchDisplayMode() {
        preferences.browseAsList().set(!browseScreenState.value.isList)
    }

    fun changeScreenType(browseScreenType: BrowseScreenType, forceUpdate: Boolean = false) {
        // Clear the old error before the load starts, because the load can set a new one
        _browseScreenState.update {
            it.copy(screenType = browseScreenType, tabErrors = it.tabErrors - browseScreenType)
        }
        when (browseScreenType) {
            // The homepage has no sections until a load succeeds
            BrowseScreenType.Homepage ->
                if (_browseScreenState.value.homePageManga.isEmpty()) getHomepage()
            BrowseScreenType.Follows -> getFollows(forceUpdate)
            BrowseScreenType.Filter -> getSearchPage()
            BrowseScreenType.None -> Unit
        }
    }

    fun switchLibraryEntryVisibility(visibility: Int) {
        preferences.browseDisplayMode().set(visibility)
    }

    private fun updateBrowseFilters(initialLoad: Boolean = false) {
        viewModelScope.launchIO {
            val rawFilters =
                browseFilterRepository.getBrowseFilters().map { entity ->
                    RawSavedFilter(
                        entity = entity,
                        parsedFilters =
                            runCatching { Json.decodeFromString<DexFilters>(entity.dexFilters) }
                                .onFailure {
                                    TimberKt.e(it) {
                                        "Failed to decode saved filter ${entity.name}"
                                    }
                                }
                                .getOrNull(),
                    )
                }
            _rawSavedFilters.value = rawFilters
            if (initialLoad) {
                rawFilters
                    .firstOrNull { it.entity.default }
                    ?.parsedFilters
                    ?.let { dexFilters ->
                        _browseScreenState.update { it.copy(filters = dexFilters) }
                    }
            }
        }
    }

    fun updateMangaForChanges() {
        if (!_browseScreenState.value.firstLoad) {
            viewModelScope.launchIO {
                val newHomePageManga =
                    _browseScreenState.value.homePageManga
                        .resyncHomePageManga(mangaRepository)
                        .updateVisibility(preferences)
                _browseScreenState.update { it.copy(homePageManga = newHomePageManga) }
            }
            viewModelScope.launchIO { resyncList() }
        }
    }

    /** Reads the titles of the list from the library again. */
    private suspend fun resyncList() {
        do {
            val oldList = _browseScreenState.value.displayMangaHolder
            val allDisplayManga =
                oldList.allDisplayManga.resyncDisplayManga(mangaRepository).unique()
            val newList =
                oldList.copy(
                    allDisplayManga = allDisplayManga.toList(),
                    filteredDisplayManga = allDisplayManga.filterVisibility(preferences).toList(),
                    groupedDisplayManga =
                        oldList.groupedDisplayManga.mapValues { (_, list) ->
                            list
                                .resyncDisplayManga(mangaRepository)
                                .updateVisibility(preferences)
                                .toList()
                        },
                )
            // A list that changed meanwhile, for example by the next page, is read again
            val newState = _browseScreenState.updateAndGet {
                if (it.displayMangaHolder === oldList) it.copy(displayMangaHolder = newList) else it
            }
        } while (newState.displayMangaHolder !== newList)
    }

    /** Check if can access internet. If not, [tab] shows the network error. */
    private fun isOnline(tab: BrowseScreenType): Boolean {
        val isOnline = preferences.context.activeNetworkState().isOnline
        _browseScreenState.update {
            if (isOnline) {
                it.copy(hideFooterButton = false)
            } else {
                // Another open tab has no Retry, so it keeps the row of tabs
                it.withError(tab, UiText.StringResource(R.string.no_network_connection))
                    .copy(hideFooterButton = it.screenType == tab)
            }
        }
        return isOnline
    }

    private fun List<BrowseHomeSection>.toHomePageManga(): List<HomePageManga> = map {
        HomePageManga(displayScreenType = it.displayScreenType, displayManga = it.mangaList)
    }
}
