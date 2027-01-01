package org.nekomanga.presentation.screens.library

import androidx.compose.runtime.Immutable
import androidx.compose.ui.util.fastAny
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.isAvailable
import eu.kanade.tachiyomi.util.manga.toLibraryMangaItem
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.library.filter.LibraryFilterType
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.library.controller.LibraryCategoryController
import org.nekomanga.presentation.screens.library.controller.LibraryCategoryControllerImpl
import org.nekomanga.presentation.screens.library.controller.LibraryCategoryState
import org.nekomanga.presentation.screens.library.controller.LibraryPreferencesController
import org.nekomanga.presentation.screens.library.controller.LibraryPreferencesControllerImpl
import org.nekomanga.presentation.screens.library.controller.LibraryPreferencesState
import org.nekomanga.presentation.screens.library.controller.LibrarySearchController
import org.nekomanga.presentation.screens.library.controller.LibrarySearchControllerImpl
import org.nekomanga.presentation.screens.library.controller.LibrarySearchState
import org.nekomanga.presentation.screens.library.controller.LibrarySelectionController
import org.nekomanga.presentation.screens.library.controller.LibrarySelectionControllerImpl
import org.nekomanga.presentation.screens.library.controller.LibrarySelectionState
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.library.FilterLibraryMangaUseCase
import org.nekomanga.usecases.library.GroupLibraryMangaUseCase
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import org.nekomanga.util.system.mapAsync
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Coordinates library screen state across preferences, category, search, and selection domains. */
class LibraryViewModel
@JvmOverloads
@Suppress("LongParameterList")
constructor(
    private val updateLibraryUseCase: UpdateLibraryUseCase = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val trackRepository: TrackRepository = Injekt.get(),
    private val trackManager: TrackManager = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val workManager: WorkManager = Injekt.get(),
    private val chapterItemFilter: ChapterItemFilter = Injekt.get(),
    private val filterLibraryManga: FilterLibraryMangaUseCase = Injekt.get(),
    private val groupLibraryManga: GroupLibraryMangaUseCase = GroupLibraryMangaUseCase(),
    private val categoryUseCases: CategoryUseCases = Injekt.get(),
    preferencesController: LibraryPreferencesController? = null,
    categoryController: LibraryCategoryController? = null,
    searchController: LibrarySearchController? = null,
    selectionController: LibrarySelectionController? = null,
) : ViewModel() {

    private val chapterSort =
        ChapterItemSort(chapterItemFilter, preferences, mangaDetailsPreferences)

    private val preferencesController: LibraryPreferencesController =
        preferencesController
            ?: LibraryPreferencesControllerImpl(
                scope = viewModelScope,
                mangaDetailsPreferences = mangaDetailsPreferences,
                preferences = preferences,
            )

    private val searchController: LibrarySearchController =
        searchController ?: LibrarySearchControllerImpl(scope = viewModelScope)

    private val selectionController: LibrarySelectionController =
        selectionController
            ?: LibrarySelectionControllerImpl(
                scope = viewModelScope,
                mangaDetailsPreferences = mangaDetailsPreferences,
                preferences = preferences,
                chapterRepository = chapterRepository,
                mangaRepository = mangaRepository,
                downloadManager = downloadManager,
                workManager = workManager,
                chapterItemFilter = chapterItemFilter,
                categoryUseCases = categoryUseCases,
            )

    private val categoryController: LibraryCategoryController =
        categoryController
            ?: LibraryCategoryControllerImpl(
                scope = viewModelScope,
                getLibraryItems = { libraryScreenState.value.items },
                getAllCollapsed = { libraryScreenState.value.allCollapsed },
                onClearSelectedManga = this.selectionController::clearSelectedManga,
                categoryUseCases = categoryUseCases,
                updateLibraryUseCase = updateLibraryUseCase,
            )

    /** One-shot events emitted by library selection actions. */
    val events: Flow<LibraryScreenEvent> = this.selectionController.events

    /** Emits collapsed standard category IDs and collapsed dynamic category keys. */
    val collapsedStateFlow: Flow<Pair<Set<String>, Set<String>>> =
        this.categoryController.collapsedStateFlow

    private val _coordinatorState =
        MutableStateFlow(
            CoordinatorState(
                pagerIndex = lastPagerIndex ?: 0,
                scrollPositions = lastScrollPositions ?: emptyMap(),
            ),
        )

    private val _downloadRefreshTrigger = MutableStateFlow(0)

    private val _mangaRefreshingState = MutableStateFlow(emptySet<Long>())

    private val initialState = run {
        val cachedItems = lastLibraryCategoryItems
        val prefsState = this.preferencesController.state.value
        LibraryScreenState(
            items = cachedItems?.toList() ?: emptyList(),
            emptyType =
                if (cachedItems == null) LibraryEmptyType.Loading
                else if (cachedItems.any { it.libraryItems.isNotEmpty() }) LibraryEmptyType.None
                else LibraryEmptyType.EmptyLibrary,
            pagerIndex = lastPagerIndex ?: 0,
            scrollPositions = lastScrollPositions ?: emptyMap(),
            isFirstLoad = cachedItems == null,
            rawColumnCount = prefsState.rawColumnCount,
            libraryDisplayMode = prefsState.libraryDisplayMode,
            outlineCovers = prefsState.outlineCovers,
            dynamicCovers = prefsState.dynamicCovers,
            showUnreadBadges = prefsState.showUnreadBadges,
            showDownloadBadges = prefsState.showDownloadBadges,
            showStartReadingButton = prefsState.showStartReadingButton,
            horizontalCategories = prefsState.horizontalCategories,
            showLibraryButtonBar = prefsState.showLibraryButtonBar,
            incognitoMode = prefsState.incognitoMode,
            showUnavailableFilter = prefsState.showUnavailableFilter,
            useVividColorHeaders = prefsState.useVividColorHeaders,
            libraryFilters = prefsState.libraryFilters,
            hasActiveFilters = prefsState.hasActiveFilters,
        )
    }

    private val loggedServicesFlow: Flow<List<TrackService>> =
        combine(
                trackManager.services.values.map { service ->
                    service.isLoggedInFlow().map { isLoggedIn -> service to isLoggedIn }
                },
            ) { serviceStatusList ->
                serviceStatusList.mapNotNull { (service, isLoggedIn) ->
                    service.takeIf { isLoggedIn || service.isMdList() }
                }
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val hasLoggedTrackersFlow: Flow<Boolean> =
        loggedServicesFlow
            .map { loggedServices -> loggedServices.any { !it.isMdList() } }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val trackMapFlow: Flow<Map<Long, List<String>>> =
        combine(trackRepository.observeAllTracks(), loggedServicesFlow) { tracks, loggedServices ->
                val serviceMap = loggedServices.associateBy { it.id }

                tracks
                    .mapNotNull { track ->
                        val trackService = serviceMap[track.sync_id] ?: return@mapNotNull null
                        track.manga_id to trackService.getGlobalStatus(track.status)
                    }
                    .groupBy({ it.first }, { it.second })
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val trackCountMapFlow: Flow<Map<Long, Int>> =
        combine(trackRepository.observeAllTracks(), loggedServicesFlow) { tracks, loggedServices ->
                val serviceMap = loggedServices.associateBy { it.id }

                tracks
                    .filter { track ->
                        val trackService = serviceMap[track.sync_id]
                        trackService != null && !trackService.isMdList()
                    }
                    .groupBy { it.manga_id }
                    .mapValues { it.value.size }
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val rawLibraryMangaListFlow =
        mangaRepository
            .observeLibrary()
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val hasMangaInLibraryFlow =
        rawLibraryMangaListFlow
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /**
     * Tracks download counts for all library manga. Re-queries only when library IDs change or a
     * download event triggers a refresh.
     */
    private val downloadCountMapFlow: Flow<Map<Long, Int>> =
        combine(
                rawLibraryMangaListFlow
                    .map { list -> list.asSequence().mapNotNull { it.id }.toList() }
                    .distinctUntilChanged(),
                _downloadRefreshTrigger,
            ) { mangaIds, _ ->
                downloadManager.getDownloadCountsById(mangaIds)
            }
            .distinctUntilChanged()
            .conflate()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val initialLibraryItemsFlow =
        rawLibraryMangaListFlow
            .map { dbMangaList -> dbMangaList.map { it.toLibraryMangaItem() } }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val libraryMangaListFlow: Flow<List<LibraryMangaItem>> =
        combine(initialLibraryItemsFlow, trackMapFlow, trackCountMapFlow, downloadCountMapFlow) {
                items,
                _,
                trackCountMap,
                downloadCountMap ->
                items.map { item ->
                    val mangaId = item.displayManga.mangaId
                    val newDownloadCount = downloadCountMap[mangaId] ?: 0
                    val newTrackCount = trackCountMap[mangaId] ?: 0

                    if (
                        item.downloadCount == newDownloadCount && item.trackCount == newTrackCount
                    ) {
                        return@map item
                    }
                    item.copy(downloadCount = newDownloadCount, trackCount = newTrackCount)
                }
            }
            .distinctUntilChanged()
            .conflate()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /** Queries sort order IDs only when the active global or category sort requires them. */
    private fun getSortFlow(
        sortType: LibrarySort,
        queryFlow: () -> Flow<List<Long>>,
    ): Flow<Map<Long, Int>> {
        return combine(
                this.preferencesController.libraryViewFlow,
                this.categoryController.categoryListFlow,
            ) { viewPrefs, categories ->
                if (viewPrefs.groupBy == LibraryGroup.ByCategory) {
                    categories.fastAny { it.sortOrder == sortType }
                } else {
                    viewPrefs.sortingMode == sortType
                }
            }
            .distinctUntilChanged()
            .flatMapLatest { needsSort ->
                if (needsSort) {
                    queryFlow().map { mangaIds ->
                        buildMap(mangaIds.size) {
                            mangaIds.forEachIndexed { index, mangaId -> put(mangaId, index) }
                        }
                    }
                } else {
                    flowOf(emptyMap())
                }
            }
            .conflate()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)
    }

    private val lastReadMangaFlow =
        getSortFlow(LibrarySort.LastRead) { mangaRepository.observeLastReadMangaIds() }

    private val lastFetchMangaFlow =
        getSortFlow(LibrarySort.DateFetched) { mangaRepository.observeLastFetchedMangaIds() }

    private val filteredMangaListFlow =
        combine(libraryMangaListFlow, this.searchController.debouncedSearchQueryFlow) {
                mangaList,
                searchQuery ->
                if (searchQuery.isNullOrBlank()) {
                    mangaList
                } else {
                    val splitQuery = if (searchQuery.contains(",")) searchQuery.split(",") else null
                    mangaList.filter { libraryMangaItem ->
                        libraryMangaItem.matches(searchQuery, splitQuery)
                    }
                }
            }
            .conflate()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    private val activeMangaFlow =
        combine(filteredMangaListFlow, this.preferencesController.filterPreferencesFlow) {
                mangaList,
                libraryFilters ->
                withContext(Dispatchers.Default) {
                    mangaList.filter { filterLibraryManga(it, libraryFilters) }
                }
            }
            .distinctUntilChanged()

    private val isSearchingFlow =
        this.searchController.debouncedSearchQueryFlow
            .map { !it.isNullOrBlank() }
            .distinctUntilChanged()

    private val groupedMangaFlow =
        combine(
                activeMangaFlow,
                this.preferencesController.libraryViewFlow,
                this.categoryController.categoryListFlow,
                trackMapFlow,
                combine(libraryMangaListFlow, isSearchingFlow, ::Pair),
            ) {
                activeMangaList,
                libraryViewPreferences,
                categoryList,
                trackMap,
                (rawLibraryList, isSearching) ->
                withContext(Dispatchers.Default) {
                    val hasMangaInDefaultCategory = rawLibraryList.any { it.category == 0 }
                    val showEmptyCategories = rawLibraryList.isNotEmpty() && !isSearching
                    when (libraryViewPreferences.groupBy) {
                        LibraryGroup.ByCategory -> {
                            groupLibraryManga.groupByCategory(
                                libraryMangaList = activeMangaList,
                                categoryList = categoryList,
                                showEmptyCategories = showEmptyCategories,
                                hasMangaInDefaultCategory = hasMangaInDefaultCategory,
                                isSearching = isSearching,
                            )
                        }
                        LibraryGroup.ByAuthor,
                        LibraryGroup.ByContent,
                        LibraryGroup.ByLanguage,
                        LibraryGroup.ByStatus,
                        LibraryGroup.ByTag,
                        LibraryGroup.ByTrackStatus -> {
                            groupLibraryManga.groupByDynamic(
                                libraryMangaList = activeMangaList,
                                currentLibraryGroup = libraryViewPreferences.groupBy,
                                sortOrder = libraryViewPreferences.sortingMode,
                                sortAscending = libraryViewPreferences.sortAscending,
                                loggedInTrackStatus = trackMap,
                            )
                        }
                        LibraryGroup.Ungrouped -> {
                            groupLibraryManga.groupByUngrouped(
                                libraryMangaList = activeMangaList,
                                sortOrder = libraryViewPreferences.sortingMode,
                                isAscending = libraryViewPreferences.sortAscending,
                            )
                        }
                    }
                }
            }
            .distinctUntilChanged()

    private val sortedMangaFlow =
        combine(
                groupedMangaFlow,
                this.preferencesController.libraryViewFlow,
                lastReadMangaFlow,
                lastFetchMangaFlow,
                this.preferencesController.removeArticlesFlow,
            ) { groupedItems, libraryViewPreferences, lastReadMap, lastFetchMap, removeArticles ->
                withContext(Dispatchers.Default) {
                    val sortedItems =
                        groupedItems
                            .mapAsync { libraryCategoryItem ->
                                val comparator =
                                    libraryMangaItemComparator(
                                        categorySort = libraryCategoryItem.categoryItem.sortOrder,
                                        categoryIsAscending =
                                            libraryCategoryItem.categoryItem.isAscending,
                                        removeArticles = removeArticles,
                                        mangaOrder = libraryCategoryItem.categoryItem.mangaOrder,
                                        lastReadMap = lastReadMap,
                                        lastFetchMap = lastFetchMap,
                                    )

                                val sortedList =
                                    libraryCategoryItem.libraryItems.sortedWith(comparator).toList()

                                libraryCategoryItem.copy(libraryItems = sortedList)
                            }
                            .toList()

                    Pair(sortedItems, libraryViewPreferences)
                }
            }
            .distinctUntilChanged()

    /** Applies high-frequency refresh and collapse state without re-grouping or re-sorting. */
    private val itemsWithRefreshingFlow =
        combine(sortedMangaFlow, _mangaRefreshingState.asStateFlow(), collapsedStateFlow) {
                (sortedItems, libraryViewPreferences),
                mangaRefreshingState,
                (collapsedCategories, collapsedDynamicCategories) ->
                withContext(Dispatchers.Default) {
                    val collapsedCategorySet =
                        collapsedCategories.mapNotNull { it.toIntOrNull() }.toSet()

                    val updatedItems =
                        sortedItems
                            .mapAsync { libraryCategoryItem ->
                                val isHidden =
                                    if (libraryCategoryItem.categoryItem.isDynamic) {
                                        this@LibraryViewModel.categoryController
                                            .dynamicCategoryName(
                                                libraryViewPreferences.groupBy.type,
                                                libraryCategoryItem.categoryItem.name,
                                            ) in collapsedDynamicCategories
                                    } else {
                                        libraryCategoryItem.categoryItem.id in collapsedCategorySet
                                    }

                                val isRefreshing =
                                    if (mangaRefreshingState.isEmpty()) false
                                    else
                                        libraryCategoryItem.libraryItems.fastAny {
                                            it.displayManga.mangaId in mangaRefreshingState
                                        }

                                libraryCategoryItem.copy(
                                    isRefreshing = isRefreshing,
                                    categoryItem =
                                        libraryCategoryItem.categoryItem.copy(isHidden = isHidden),
                                )
                            }
                            .toList()

                    val allCollapsed = updatedItems.all { it.categoryItem.isHidden }

                    Pair(updatedItems, allCollapsed)
                }
            }
            .distinctUntilChanged()

    private val controllerStatesFlow =
        combine(
            this.preferencesController.state,
            this.searchController.state,
            this.selectionController.state,
            this.categoryController.state,
            ::ControllerStates,
        )

    private val pipelineStateFlow =
        combine(
            itemsWithRefreshingFlow,
            trackMapFlow,
            this.preferencesController.libraryViewFlow,
            hasMangaInLibraryFlow,
            hasLoggedTrackersFlow,
        ) {
            (itemsWithRefreshing, allCollapsed),
            trackMap,
            viewPrefs,
            hasMangaInLibrary,
            hasLoggedTrackers ->
            PipelineState(
                items = itemsWithRefreshing,
                allCollapsed = allCollapsed,
                trackMap = trackMap,
                currentGroupBy = viewPrefs.groupBy,
                hasMangaInLibrary = hasMangaInLibrary,
                hasLoggedTrackers = hasLoggedTrackers,
            )
        }

    val libraryScreenState: StateFlow<LibraryScreenState> =
        combine(_coordinatorState, controllerStatesFlow, pipelineStateFlow) {
                coordinator,
                controllers,
                pipeline ->
                val hasVisibleItems = pipeline.items.any { it.libraryItems.isNotEmpty() }
                val emptyType =
                    when {
                        hasVisibleItems -> LibraryEmptyType.None
                        !controllers.search.searchQuery.isNullOrBlank() ->
                            LibraryEmptyType.NoSearchMatches
                        pipeline.hasMangaInLibrary && controllers.preferences.hasActiveFilters ->
                            LibraryEmptyType.NoFilterMatches
                        else -> LibraryEmptyType.EmptyLibrary
                    }

                LibraryScreenState(
                    searchQuery = controllers.search.searchQuery,
                    initialSearch = controllers.search.initialSearch,
                    libraryDisplayMode = controllers.preferences.libraryDisplayMode,
                    hasActiveFilters = controllers.preferences.hasActiveFilters,
                    emptyType = emptyType,
                    useVividColorHeaders = controllers.preferences.useVividColorHeaders,
                    libraryFilters = controllers.preferences.libraryFilters,
                    rawColumnCount = controllers.preferences.rawColumnCount,
                    isFirstLoad = false,
                    allCollapsed = pipeline.allCollapsed,
                    outlineCovers = controllers.preferences.outlineCovers,
                    dynamicCovers = controllers.preferences.dynamicCovers,
                    showUnreadBadges = controllers.preferences.showUnreadBadges,
                    showDownloadBadges = controllers.preferences.showDownloadBadges,
                    incognitoMode = controllers.preferences.incognitoMode,
                    groupByOptions = coordinator.groupByOptions,
                    trackMap = pipeline.trackMap.toMap(),
                    showTrackedFilter = pipeline.hasLoggedTrackers,
                    showUnavailableFilter = controllers.preferences.showUnavailableFilter,
                    showStartReadingButton = controllers.preferences.showStartReadingButton,
                    currentGroupBy = pipeline.currentGroupBy,
                    items = pipeline.items,
                    selectedItems = controllers.selection.selectedItems,
                    userCategories = controllers.category.userCategories,
                    horizontalCategories = controllers.preferences.horizontalCategories,
                    showLibraryButtonBar = controllers.preferences.showLibraryButtonBar,
                    pagerIndex = coordinator.pagerIndex,
                    scrollPositions = coordinator.scrollPositions,
                    recentSearches = controllers.search.recentSearches,
                )
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = initialState,
            )

    init {
        lastLibraryCategoryItems = null
        lastPagerIndex = null
        lastScrollPositions = null

        observeLibraryUpdates()

        val hasLoggedServicesFlow =
            loggedServicesFlow.map { it.isNotEmpty() }.distinctUntilChanged()

        combine(
                categoryUseCases.getCategories
                    .observe()
                    .map { it.isNotEmpty() }
                    .distinctUntilChanged(),
                hasLoggedServicesFlow,
            ) { hasCategories, hasLoggedServices ->
                val groupItems =
                    listOfNotNull(
                        LibraryGroup.ByCategory,
                        LibraryGroup.ByTag,
                        LibraryGroup.ByStatus,
                        LibraryGroup.ByAuthor,
                        LibraryGroup.ByContent,
                        LibraryGroup.ByLanguage,
                        LibraryGroup.ByTrackStatus.takeIf { hasLoggedServices },
                        LibraryGroup.Ungrouped.takeIf { hasCategories },
                    )
                _coordinatorState.update { it.copy(groupByOptions = groupItems.toList()) }
            }
            .launchIn(viewModelScope)
    }

    /** Saves the current list and scroll positions to speed up the next load. */
    override fun onCleared() {
        super.onCleared()
        val state = libraryScreenState.value
        if (!state.isFirstLoad) {
            lastLibraryCategoryItems = state.items
            lastPagerIndex = state.pagerIndex
            lastScrollPositions = state.scrollPositions
        }
    }

    private fun observeLibraryUpdates() {
        viewModelScope.launchIO {
            val jobActiveFlow =
                workManager
                    .getWorkInfosByTagFlow(LibraryUpdateJob.TAG)
                    .map { list -> list.any { it.state == WorkInfo.State.RUNNING } }
                    .distinctUntilChanged()

            jobActiveFlow.collectLatest { active ->
                if (active) {
                    LibraryUpdateJob.mangaToUpdateFlow.collect { mangaId ->
                        _mangaRefreshingState.update { it + mangaId }
                    }
                } else {
                    _mangaRefreshingState.update { emptySet() }
                }
            }
        }

        viewModelScope.launchIO {
            downloadManager
                .statusFlow()
                .catch { error -> TimberKt.e(error) }
                .collect { download ->
                    if (download.status == Download.State.DOWNLOADED) {
                        updateDownloadBadges()
                    }
                }
        }

        viewModelScope.launchIO {
            downloadManager.removedChaptersFlow.collect { updateDownloadBadges() }
        }

        viewModelScope.launchIO {
            downloadManager.downloadCacheUpdatedFlow.collect { updateDownloadBadges() }
        }
    }

    private fun updateDownloadBadges() {
        _downloadRefreshTrigger.update { it + 1 }
    }

    fun categoryItemClick(category: CategoryItem) = categoryController.categoryItemClick(category)

    fun groupByClick(groupBy: LibraryGroup) = preferencesController.groupByClick(groupBy)

    fun libraryDisplayModeClick(libraryDisplayMode: LibraryDisplayMode) =
        preferencesController.libraryDisplayModeClick(libraryDisplayMode)

    fun rawColumnCountChanged(updatedColumnCount: Float) =
        preferencesController.rawColumnCountChanged(updatedColumnCount)

    fun outlineCoversToggled() = preferencesController.outlineCoversToggled()

    fun downloadBadgesToggled() = preferencesController.downloadBadgesToggled()

    fun unreadBadgesToggled() = preferencesController.unreadBadgesToggled()

    fun startReadingButtonToggled() = preferencesController.startReadingButtonToggled()

    fun horizontalCategoriesToggled() = preferencesController.horizontalCategoriesToggled()

    fun showLibraryButtonBarToggled() = preferencesController.showLibraryButtonBarToggled()

    fun clearActiveFilters() = preferencesController.clearActiveFilters()

    fun filterToggled(filter: LibraryFilterType) = preferencesController.filterToggled(filter)

    fun addNewCategory(newCategory: String) = categoryController.addNewCategory(newCategory)

    fun editCategories(mangaList: List<DisplayManga>, categories: List<CategoryItem>) =
        categoryController.editCategories(mangaList, categories)

    fun categoryAscendingClick(category: CategoryItem) =
        categoryController.categoryAscendingClick(category)

    fun categoryItemLibrarySortClick(category: CategoryItem, librarySort: LibrarySort) =
        categoryController.categoryItemLibrarySortClick(category, librarySort)

    fun collapseExpandAllCategories() = categoryController.collapseExpandAllCategories()

    fun search(searchQuery: String?) = searchController.search(searchQuery)

    fun saveSearch(query: String) = searchController.saveSearch(query)

    fun clearRecentSearches() = searchController.clearRecentSearches()

    fun removeRecentSearch(query: String) = searchController.removeRecentSearch(query)

    fun deepLinkSearch(searchQuery: String) = searchController.deepLinkSearch(searchQuery)

    fun clearInitialSearch() = searchController.clearInitialSearch()

    fun updateLibrary() {
        viewModelScope.launchNonCancellable {
            try {
                updateLibraryUseCase()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "Failed to start library update" }
            }
        }
    }

    fun refreshCategory(categoryItem: CategoryItem) =
        categoryController.refreshCategory(categoryItem)

    fun syncMangaToDex() = selectionController.syncMangaToDex()

    fun selectAllLibraryMangaItems(libraryMangaItems: List<LibraryMangaItem>) =
        selectionController.selectAllLibraryMangaItems(libraryMangaItems)

    fun deleteSelectedLibraryMangaItems() = selectionController.deleteSelectedLibraryMangaItems()

    fun libraryItemLongClick(libraryMangaItem: LibraryMangaItem) =
        selectionController.libraryItemLongClick(libraryMangaItem)

    fun markChapters(markAction: ChapterMarkActions) = selectionController.markChapters(markAction)

    fun downloadChapters(downloadAction: DownloadAction) =
        selectionController.downloadChapters(downloadAction)

    fun shareSelectedManga() = selectionController.shareSelectedManga()

    fun clearSelectedManga() = selectionController.clearSelectedManga()

    fun openNextUnread(mangaId: Long, openChapter: (Manga, Chapter) -> Unit) {
        viewModelScope.launchIO {
            val manga = mangaRepository.getMangaById(mangaId) ?: return@launchIO
            val chapters = chapterRepository.getChaptersForManga(mangaId)

            val availableChapters = chapters.mapNotNull { chapter ->
                if (chapter.isAvailable(downloadManager, manga)) {
                    chapter.toSimpleChapter()?.toChapterItem()
                } else {
                    null
                }
            }

            val chapter = chapterSort.getNextUnreadChapter(manga, availableChapters)
            chapter ?: return@launchIO
            openChapter(manga, chapter.chapter.toDbChapter())
        }
    }

    fun pagerIndexChanged(index: Int) {
        _coordinatorState.update { it.copy(pagerIndex = index) }
    }

    fun scrollPositionChanged(categoryIndex: Int, scrollPosition: Int) {
        _coordinatorState.update { state ->
            val newScrollPositions = state.scrollPositions.toMutableMap()
            newScrollPositions[categoryIndex] = scrollPosition
            state.copy(scrollPositions = newScrollPositions)
        }
    }

    @Immutable
    private data class CoordinatorState(
        val pagerIndex: Int = 0,
        val scrollPositions: Map<Int, Int> = emptyMap(),
        val groupByOptions: List<LibraryGroup> = emptyList(),
    )

    private data class ControllerStates(
        val preferences: LibraryPreferencesState,
        val search: LibrarySearchState,
        val selection: LibrarySelectionState,
        val category: LibraryCategoryState,
    )

    private data class PipelineState(
        val items: List<LibraryCategoryItem>,
        val allCollapsed: Boolean,
        val trackMap: Map<Long, List<String>>,
        val currentGroupBy: LibraryGroup,
        val hasMangaInLibrary: Boolean,
        val hasLoggedTrackers: Boolean,
    )

    companion object {
        private var lastLibraryCategoryItems: List<LibraryCategoryItem>? = null
        private var lastPagerIndex: Int? = null
        private var lastScrollPositions: Map<Int, Int>? = null

        fun onLowMemory() {
            lastLibraryCategoryItems = null
            lastPagerIndex = null
            lastScrollPositions = null
        }
    }
}
