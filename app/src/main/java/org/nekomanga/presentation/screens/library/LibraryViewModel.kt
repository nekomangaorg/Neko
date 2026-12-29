package org.nekomanga.presentation.screens.library

import androidx.compose.ui.util.fastAny
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.jobs.follows.StatusSyncJob
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.isAvailable
import eu.kanade.tachiyomi.util.manga.toLibraryMangaItem
import eu.kanade.tachiyomi.util.system.combine
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.nekomanga.constants.Constants.SEARCH_DEBOUNCE_MILLIS
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.preferences.toggle
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.category.toCategoryItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.library.filter.FilterBookmarked
import org.nekomanga.domain.library.filter.FilterCompleted
import org.nekomanga.domain.library.filter.FilterDownloaded
import org.nekomanga.domain.library.filter.FilterMangaType
import org.nekomanga.domain.library.filter.FilterMerged
import org.nekomanga.domain.library.filter.FilterMissingChapters
import org.nekomanga.domain.library.filter.FilterTracked
import org.nekomanga.domain.library.filter.FilterUnavailable
import org.nekomanga.domain.library.filter.FilterUnread
import org.nekomanga.domain.library.filter.LibraryFilterType
import org.nekomanga.domain.library.filter.LibraryFilters
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.library.FilterLibraryMangaUseCase
import org.nekomanga.usecases.library.GroupLibraryMangaUseCase
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import org.nekomanga.util.system.mapAsync
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class LibraryViewModel
@JvmOverloads
constructor(private val updateLibraryUseCase: UpdateLibraryUseCase = Injekt.get()) : ViewModel() {
    val libraryPreferences: LibraryPreferences = Injekt.get()
    val securityPreferences: SecurityPreferences = Injekt.get()
    val mangadexPreferences: MangaDexPreferences = Injekt.get()
    val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get()
    val preferences: PreferencesHelper = Injekt.get()
    val coverCache: CoverCache = Injekt.get()

    val chapterRepository: ChapterRepository = Injekt.get()
    val mangaRepository: MangaRepository = Injekt.get()

    val trackRepository: TrackRepository = Injekt.get()

    val downloadManager: DownloadManager = Injekt.get()
    val workManager: WorkManager = Injekt.get()
    val chapterItemFilter: ChapterItemFilter = Injekt.get()
    val chapterSort: ChapterItemSort =
        ChapterItemSort(chapterItemFilter, preferences, mangaDetailsPreferences)
    val chapterUseCases: ChapterUseCases = Injekt.get()
    val filterLibraryManga: FilterLibraryMangaUseCase = Injekt.get()
    val groupLibraryManga = GroupLibraryMangaUseCase()
    val categoryUseCases: CategoryUseCases = Injekt.get()

    private val _events = Channel<LibraryScreenEvent>(Channel.BUFFERED)
    val events: Flow<LibraryScreenEvent> = _events.receiveAsFlow()

    private val initialState = run {
        val cachedItems = lastLibraryCategoryItems
        LibraryScreenState(
            items = cachedItems?.toList() ?: listOf(),
            emptyType =
                if (cachedItems == null) LibraryEmptyType.Loading
                else if (cachedItems.any { it.libraryItems.isNotEmpty() }) LibraryEmptyType.None
                else LibraryEmptyType.EmptyLibrary,
            pagerIndex = lastPagerIndex ?: 0,
            scrollPositions = lastScrollPositions ?: emptyMap(),
            isFirstLoad = cachedItems == null,
            rawColumnCount = libraryPreferences.gridSize().get(),
            libraryDisplayMode = libraryPreferences.layout().get(),
            outlineCovers = libraryPreferences.outlineOnCovers().get(),
            dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
            showUnreadBadges = libraryPreferences.showUnreadBadge().get(),
            showDownloadBadges = libraryPreferences.showDownloadBadge().get(),
            showStartReadingButton = libraryPreferences.showStartReadingButton().get(),
            horizontalCategories = libraryPreferences.libraryHorizontalCategories().get(),
            showLibraryButtonBar = libraryPreferences.showLibraryButtonBar().get(),
            incognitoMode = securityPreferences.incognitoMode().get(),
            showUnavailableFilter = mangadexPreferences.includeUnavailableChapters().get(),
            useVividColorHeaders = preferences.useVividColorHeaders().get(),
        )
    }

    private val _internalLibraryScreenState = MutableStateFlow(initialState)

    private val _downloadRefreshTrigger = MutableStateFlow(0)

    private val _mangaRefreshingState = MutableStateFlow(emptySet<Long>())

    private val loggedServicesFlow: Flow<List<TrackService>> =
        combine(
                Injekt.get<TrackManager>().services.values.map { service ->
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

    /** Save the current list to speed up loading later */
    override fun onCleared() {
        super.onCleared()
        val state = libraryScreenState.value
        // dont save state if it didnt actually load
        if (!state.isFirstLoad) {
            lastLibraryCategoryItems = state.items
            lastPagerIndex = state.pagerIndex
            lastScrollPositions = state.scrollPositions
        }
    }

    val categoryListFlow: Flow<List<CategoryItem>> =
        combine(
                libraryPreferences.sortingMode().changes(),
                libraryPreferences.sortAscending().changes(),
                categoryUseCases.getCategories.observe(),
            ) { sortingMode, sortAscending, categories ->
                val librarySort = LibrarySort.valueOf(sortingMode)
                val defaultCategory = Category.createSystemCategory().toCategoryItem()
                val updatedDefaultCategory =
                    defaultCategory.copy(sortOrder = librarySort, isAscending = sortAscending)
                (listOf(updatedDefaultCategory) + categories).sortedBy { it.order }
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val trackMapFlow: Flow<Map<Long, List<String>>> =
        combine(trackRepository.observeAllTracks(), loggedServicesFlow) { tracks, loggedServices ->
                val serviceMap = loggedServices.associateBy { it.id }

                tracks
                    .mapNotNull { track ->
                        val trackService = serviceMap[track.sync_id]
                        if (trackService == null) {
                            return@mapNotNull null
                        }
                        track.manga_id to trackService.getGlobalStatus(track.status)
                    }
                    .groupBy({ it.first }, { it.second })
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val trackCountMapFlow: Flow<Map<Long, Int>> =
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
     * Flow that tracks download counts for all manga in the library. By mapping only the manga IDs
     * and using distinctUntilChanged(), we ensure that download counts are only re-queried when the
     * actual library composition changes (e.g., adding/removing manga), or when a download
     * explicitly triggers a refresh. This prevents redundant, heavy disk IO and DB lookups during
     * normal state updates like reading a chapter.
     */
    val downloadCountMapFlow: Flow<Map<Long, Int>> =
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

    /**
     * Flow that performs the initial, expensive conversion from DB entities to UI models. This is
     * shared to ensure the conversion only happens once when the DB emits.
     */
    private val initialLibraryItemsFlow =
        rawLibraryMangaListFlow
            .map { dbMangaList -> dbMangaList.map { it.toLibraryMangaItem() } }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /**
     * The core data list flow. It combines the pre-converted UI models with dynamic data like track
     * and download counts. This is much more efficient as the expensive conversion is decoupled
     * from frequent updates of counts.
     */
    val libraryMangaListFlow: Flow<List<LibraryMangaItem>> =
        combine(initialLibraryItemsFlow, trackMapFlow, trackCountMapFlow, downloadCountMapFlow) {
                items,
                trackMap,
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

    /**
     * MACRO-LEVEL PERFORMANCE OPTIMIZATION (Overclock):
     *
     * Why: Previously, this flow included `collapsedCategories()` and
     * `collapsedDynamicCategories()`. These preferences are toggled at a high frequency when users
     * simply expand or collapse a UI section. By including them in `libraryViewFlow`, every single
     * toggle triggered the downstream `groupedMangaFlow` and `sortedMangaFlow` to completely
     * regroup and re-sort (O(N log N)) the entire 1000+ item library, causing massive CPU spikes
     * and stuttering.
     *
     * Architecture: We decoupled the structural sorting/grouping preferences (which require heavy
     * recalculation) from the high-frequency UI toggle state (`collapsedCategories`). This
     * `libraryViewFlow` now only emits when the user fundamentally changes *how* the list is sorted
     * or grouped.
     */
    val libraryViewFlow: Flow<LibraryViewPreferences> =
        combine(
                libraryPreferences.sortingMode().changes(),
                libraryPreferences.sortAscending().changes(),
                libraryPreferences.groupBy().changes(),
                libraryPreferences.showDownloadBadge().changes(),
            ) { sortingMode, sortAscending, groupBy, showDownloadBadges ->
                val librarySort = LibrarySort.valueOf(sortingMode)

                LibraryViewPreferences(
                    sortingMode = librarySort,
                    sortAscending = sortAscending,
                    groupBy = groupBy,
                    showDownloadBadges = showDownloadBadges,
                )
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /**
     * MACRO-LEVEL PERFORMANCE OPTIMIZATION (Overclock):
     *
     * Why: See `libraryViewFlow`. This isolates the high-frequency UI toggles into their own
     * lightweight stream.
     *
     * Architecture: This flow is combined downstream in `itemsWithRefreshingFlow` so we can rapidly
     * flip the `isHidden` boolean on categories without forcing the entire library to be regrouped
     * and re-sorted.
     */
    val collapsedStateFlow =
        combine(
                libraryPreferences.collapsedCategories().changes(),
                libraryPreferences.collapsedDynamicCategories().changes(),
            ) { collapsedCategories, collapsedDynamicCategories ->
                Pair(collapsedCategories, collapsedDynamicCategories)
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /**
     * Flow that tracks the last read manga to be used for sorting.
     *
     * Optimization: To prevent multi-second blocking operations on startup for large libraries
     * (e.g. 1000+ items), we first check if the current global sorting mode or any individual
     * category's sorting mode actually requires the "Last Read" data. If not needed, we emit an
     * empty map via `flatMapLatest`, completely bypassing the expensive `db.getLastReadManga()`
     * query (which scans `History` and `Chapter` tables).
     */
    private fun getSortFlow(
        sortType: LibrarySort,
        queryFlow: () -> Flow<List<Long>>,
    ): Flow<Map<Long, Int>> {
        return combine(libraryViewFlow, categoryListFlow) { viewPrefs, categories ->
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
                    kotlinx.coroutines.flow.flowOf(emptyMap())
                }
            }
            .conflate()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)
    }

    val lastReadMangaFlow =
        getSortFlow(LibrarySort.LastRead) { mangaRepository.observeLastReadMangaIds() }

    /**
     * Flow that tracks the last fetched manga to be used for sorting.
     *
     * Optimization: Similar to `lastReadMangaFlow`, this uses `flatMapLatest` to skip the expensive
     * `db.getLastFetchedManga()` query if the "Date Fetched" sorting mode is not actively used
     * globally or by any category. This prevents massive blocking DB reads during UI state updates.
     */
    val lastFetchMangaFlow =
        getSortFlow(LibrarySort.DateFetched) { mangaRepository.observeLastFetchedMangaIds() }

    val filteredMangaListFlow =
        combine(
                libraryMangaListFlow,
                _internalLibraryScreenState
                    .map { it.searchQuery to it.initialSearch }
                    .distinctUntilChanged()
                    .debounce { (query, initial) ->
                        // If the query matches the deep link 'initialSearch', skip the delay (0ms).
                        // Otherwise (manual typing), use the standard debounce (e.g., 500ms).
                        if (!query.isNullOrBlank() && query == initial) 0L
                        else SEARCH_DEBOUNCE_MILLIS
                    }
                    .map { it.first?.trim() } // Extract just the query string
                    .distinctUntilChanged(), // Prevent re-emission when 'initialSearch' is cleared
                // later
            ) { mangaList, searchQuery ->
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

    val filterPreferencesFlow: Flow<LibraryFilters> =
        combine(
                libraryPreferences.filterBookmarked().changes(),
                libraryPreferences.filterCompleted().changes(),
                libraryPreferences.filterDownloaded().changes(),
                libraryPreferences.filterMangaType().changes(),
                libraryPreferences.filterMerged().changes(),
                libraryPreferences.filterMissingChapters().changes(),
                libraryPreferences.filterTracked().changes(),
                libraryPreferences.filterUnavailable().changes(),
                libraryPreferences.filterUnread().changes(),
            ) {
                LibraryFilters(
                    filterBookmarked = it[0] as FilterBookmarked,
                    filterCompleted = it[1] as FilterCompleted,
                    filterDownloaded = it[2] as FilterDownloaded,
                    filterMangaType = it[3] as FilterMangaType,
                    filterMerged = it[4] as FilterMerged,
                    filterMissingChapters = it[5] as FilterMissingChapters,
                    filterTracked = it[6] as FilterTracked,
                    filterUnavailable = it[7] as FilterUnavailable,
                    filterUnread = it[8] as FilterUnread,
                )
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)
    // 1. FILTER FLOW: Applies filters and fetches necessary data (Download counts)
    private val activeMangaFlow =
        combine(filteredMangaListFlow, filterPreferencesFlow) { mangaList, libraryFilters ->
                withContext(Dispatchers.Default) {
                    mangaList.filter { filterLibraryManga(it, libraryFilters) }
                }
            }
            .distinctUntilChanged()

    // 2. GROUP FLOW: Groups the filtered items (By Category, Status, etc.)
    private val groupedMangaFlow =
        combine(
                activeMangaFlow,
                libraryViewFlow,
                categoryListFlow,
                trackMapFlow,
                libraryMangaListFlow,
            ) { activeMangaList, libraryViewPreferences, categoryList, trackMap, rawLibraryList ->
                withContext(Dispatchers.Default) {
                    val isSearching = !_internalLibraryScreenState.value.searchQuery.isNullOrBlank()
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

    // 3. SORT FLOW: Sorts the items inside each group
    private val sortedMangaFlow =
        combine(
                groupedMangaFlow,
                libraryViewFlow,
                lastReadMangaFlow,
                lastFetchMangaFlow,
                libraryPreferences.removeArticles().changes(),
            ) { groupedItems, libraryViewPreferences, lastReadMap, lastFetchMap, removeArticles ->
                withContext(Dispatchers.Default) {
                    val sortedItems =
                        groupedItems
                            .mapAsync { libraryCategoryItem ->
                                // Create the comparator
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

                                // Sort the items in this category
                                val sortedList =
                                    libraryCategoryItem.libraryItems.sortedWith(comparator).toList()

                                libraryCategoryItem.copy(libraryItems = sortedList)
                            }
                            .toList()

                    Pair(sortedItems, libraryViewPreferences)
                }
            }
            .distinctUntilChanged()

    /**
     * MACRO-LEVEL PERFORMANCE OPTIMIZATION (Overclock):
     * 4. FINAL STATE FLOW: Applies high-frequency states like refreshing and collapsed categories.
     *
     * Why: See `libraryViewFlow`. By separating the high-frequency UI updates into this final,
     * decoupled pipeline layer, the app no longer recalculates groupings or executes O(N log N)
     * sorting just because a user toggled a category's visibility or a manga changed its refreshing
     * state. The heavy lifting happens upstream and is cached, while these O(N) simple iterations
     * happen quickly.
     *
     * Architecture: We combine the cached, sorted arrays with the `collapsedStateFlow`. We use
     * `mapAsync` (with `Dispatchers.Default`) to quickly compute `isHidden` and `isRefreshing` on
     * all categories. `allCollapsed` is evaluated functionally after the map operation completes to
     * ensure thread-safety.
     */
    private val itemsWithRefreshingFlow =
        combine(sortedMangaFlow, _mangaRefreshingState.asStateFlow(), collapsedStateFlow) {
                (sortedItems, libraryViewPreferences),
                mangaRefreshingState,
                (collapsedCategories, collapsedDynamicCategories) ->
                withContext(Dispatchers.Default) {
                    val collapsedCategorySet =
                        collapsedCategories.mapNotNull { it.toIntOrNull() }.toSet()

                    val groupTypeStr = libraryViewPreferences.groupBy.type.toString()

                    val updatedItems =
                        sortedItems
                            .mapAsync { libraryCategoryItem ->
                                val isHidden =
                                    if (libraryCategoryItem.categoryItem.isDynamic) {
                                        (groupTypeStr +
                                            dynamicCategorySplitter +
                                            libraryCategoryItem.categoryItem.name) in
                                            collapsedDynamicCategories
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

    private data class UiSettings(
        val gridSize: Float,
        val layout: LibraryDisplayMode,
        val filters: LibraryFilters,
        val recentSearches: List<String>,
        val hasMangaInLibrary: Boolean,
    )

    private val uiSettingsFlow =
        combine(
                libraryPreferences.gridSize().changes(),
                libraryPreferences.layout().changes(),
                filterPreferencesFlow,
                libraryPreferences
                    .libraryRecentSearches()
                    .changes()
                    .map { searchesStr ->
                        if (searchesStr.isBlank()) {
                            emptyList<String>()
                        } else {
                            searchesStr.split("\n").filter { it.isNotBlank() }
                        }
                    }
                    .distinctUntilChanged(),
                hasMangaInLibraryFlow,
            ) { gridSize, layout, filters, recentSearches, hasMangaInLibrary ->
                UiSettings(gridSize, layout, filters, recentSearches, hasMangaInLibrary)
            }
            .distinctUntilChanged()

    val libraryScreenState: StateFlow<LibraryScreenState> =
        combine(
                _internalLibraryScreenState,
                itemsWithRefreshingFlow,
                trackMapFlow,
                categoryListFlow,
                libraryViewFlow,
                uiSettingsFlow,
                hasLoggedTrackersFlow,
            ) {
                state,
                (itemsWithRefreshing, allCollapsed),
                trackMap,
                categories,
                viewPrefs,
                uiSettings,
                hasLoggedTrackers ->
                val hasVisibleItems = itemsWithRefreshing.any { it.libraryItems.isNotEmpty() }
                val emptyType =
                    when {
                        hasVisibleItems -> LibraryEmptyType.None
                        !state.searchQuery.isNullOrBlank() -> LibraryEmptyType.NoSearchMatches
                        uiSettings.hasMangaInLibrary && uiSettings.filters.hasActiveFilter() ->
                            LibraryEmptyType.NoFilterMatches
                        else -> LibraryEmptyType.EmptyLibrary
                    }

                state.copy(
                    items = itemsWithRefreshing,
                    emptyType = emptyType,
                    allCollapsed = allCollapsed,
                    libraryDisplayMode = uiSettings.layout,
                    rawColumnCount = uiSettings.gridSize,
                    libraryFilters = uiSettings.filters,
                    hasActiveFilters = uiSettings.filters.hasActiveFilter(),
                    recentSearches = uiSettings.recentSearches.toList(),
                    currentGroupBy = viewPrefs.groupBy,
                    trackMap = trackMap.toMap(),
                    showTrackedFilter = hasLoggedTrackers,
                    userCategories = categories.filterNot { it.isSystemCategory }.toList(),
                    isFirstLoad = false,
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
        preferenceUpdates()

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
                _internalLibraryScreenState.update { it.copy(groupByOptions = groupItems.toList()) }
            }
            .launchIn(viewModelScope)
    }

    fun preferenceUpdates() {

        preferences.useVividColorHeaders().changes().observeAndUpdate(viewModelScope) { value ->
            _internalLibraryScreenState.update { state -> state.copy(useVividColorHeaders = value) }
        }

        libraryPreferences.showStartReadingButton().changes().observeAndUpdate(viewModelScope) {
            value ->
            _internalLibraryScreenState.update { state ->
                state.copy(showStartReadingButton = value)
            }
        }

        mangadexPreferences.includeUnavailableChapters().changes().observeAndUpdate(
            viewModelScope,
        ) { value ->
            _internalLibraryScreenState.update { state ->
                state.copy(showUnavailableFilter = value)
            }
        }

        securityPreferences.incognitoMode().changes().observeAndUpdate(viewModelScope) { value ->
            _internalLibraryScreenState.update { state -> state.copy(incognitoMode = value) }
        }

        mangaDetailsPreferences.dynamicCovers().changes().observeAndUpdate(viewModelScope) { value
            ->
            _internalLibraryScreenState.update { state -> state.copy(dynamicCovers = value) }
        }

        libraryPreferences.outlineOnCovers().changes().observeAndUpdate(viewModelScope) { value ->
            _internalLibraryScreenState.update { state -> state.copy(outlineCovers = value) }
        }

        libraryPreferences.showDownloadBadge().changes().observeAndUpdate(viewModelScope) { value ->
            _internalLibraryScreenState.update { state -> state.copy(showDownloadBadges = value) }
        }

        libraryPreferences.showUnreadBadge().changes().observeAndUpdate(viewModelScope) { value ->
            _internalLibraryScreenState.update { state -> state.copy(showUnreadBadges = value) }
        }

        libraryPreferences.libraryHorizontalCategories().changes().observeAndUpdate(
            viewModelScope,
        ) { value ->
            _internalLibraryScreenState.update { state -> state.copy(horizontalCategories = value) }
        }

        libraryPreferences.showLibraryButtonBar().changes().observeAndUpdate(viewModelScope) { value
            ->
            _internalLibraryScreenState.update { state -> state.copy(showLibraryButtonBar = value) }
        }
    }

    fun categoryItemClick(category: CategoryItem) {
        viewModelScope.launchIO {
            when (category.isDynamic) {
                true -> {
                    val collapsedDynamicCategorySet =
                        libraryPreferences.collapsedDynamicCategories().get().toMutableSet()
                    val dynamicName =
                        dynamicCategoryName(libraryPreferences.groupBy().get().type, category.name)

                    if (dynamicName in collapsedDynamicCategorySet) {
                        collapsedDynamicCategorySet.remove(dynamicName)
                    } else {
                        collapsedDynamicCategorySet.add(dynamicName)
                    }
                    libraryPreferences
                        .collapsedDynamicCategories()
                        .set(collapsedDynamicCategorySet.toSet())
                }
                false -> {
                    val collapsedCategory =
                        libraryPreferences
                            .collapsedCategories()
                            .get()
                            .mapNotNull { it.toIntOrNull() }
                            .toMutableSet()

                    if (category.id in collapsedCategory) {
                        collapsedCategory.remove(category.id)
                    } else {
                        collapsedCategory.add(category.id)
                    }
                    libraryPreferences
                        .collapsedCategories()
                        .set(collapsedCategory.map { it.toString() }.toSet())
                }
            }
        }
    }

    fun groupByClick(groupBy: LibraryGroup) {
        viewModelScope.launchIO { libraryPreferences.groupBy().set(groupBy) }
    }

    fun libraryDisplayModeClick(libraryDisplayMode: LibraryDisplayMode) {
        viewModelScope.launchIO { libraryPreferences.layout().set(libraryDisplayMode) }
    }

    fun rawColumnCountChanged(updatedColumnCount: Float) {
        viewModelScope.launchIO { libraryPreferences.gridSize().set(updatedColumnCount) }
    }

    fun outlineCoversToggled() {
        viewModelScope.launchIO { libraryPreferences.outlineOnCovers().toggle() }
    }

    fun downloadBadgesToggled() {
        viewModelScope.launchIO { libraryPreferences.showDownloadBadge().toggle() }
    }

    fun unreadBadgesToggled() {
        viewModelScope.launchIO { libraryPreferences.showUnreadBadge().toggle() }
    }

    fun startReadingButtonToggled() {
        viewModelScope.launchIO { libraryPreferences.showStartReadingButton().toggle() }
    }

    fun horizontalCategoriesToggled() {
        viewModelScope.launchIO { libraryPreferences.libraryHorizontalCategories().toggle() }
    }

    fun showLibraryButtonBarToggled() {
        viewModelScope.launchIO { libraryPreferences.showLibraryButtonBar().toggle() }
    }

    fun clearActiveFilters() {
        viewModelScope.launchIO {
            libraryPreferences.filterUnread().delete()
            libraryPreferences.filterDownloaded().delete()
            libraryPreferences.filterCompleted().delete()
            libraryPreferences.filterMangaType().delete()
            libraryPreferences.filterBookmarked().delete()
            libraryPreferences.filterMissingChapters().delete()
            libraryPreferences.filterMerged().delete()
            libraryPreferences.filterTracked().delete()
            libraryPreferences.filterUnavailable().delete()
        }
    }

    fun filterToggled(filter: LibraryFilterType) {
        viewModelScope.launchIO {
            when (filter) {
                is FilterBookmarked -> libraryPreferences.filterBookmarked().set(filter)
                is FilterCompleted -> libraryPreferences.filterCompleted().set(filter)
                is FilterDownloaded -> libraryPreferences.filterDownloaded().set(filter)
                is FilterMangaType -> libraryPreferences.filterMangaType().set(filter)
                is FilterMerged -> libraryPreferences.filterMerged().set(filter)
                is FilterMissingChapters -> libraryPreferences.filterMissingChapters().set(filter)
                is FilterTracked -> libraryPreferences.filterTracked().set(filter)
                is FilterUnavailable -> libraryPreferences.filterUnavailable().set(filter)
                is FilterUnread -> libraryPreferences.filterUnread().set(filter)
            }
        }
    }

    /** Add New Category */
    fun addNewCategory(newCategory: String) {
        viewModelScope.launchIO { categoryUseCases.modifyCategory.addNewCategory(newCategory) }
    }

    fun editCategories(mangaList: List<DisplayManga>, categories: List<CategoryItem>) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.setMangaCategories(mangaList, categories)

            clearSelectedManga()
            if (libraryPreferences.groupBy().get() == LibraryGroup.ByCategory) {
                libraryPreferences.groupBy().set(LibraryGroup.Ungrouped)
                libraryPreferences.groupBy().set(LibraryGroup.ByCategory)
            }
        }
    }

    fun categoryAscendingClick(category: CategoryItem) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.updateCategorySortAscending(category)
        }
    }

    fun categoryItemLibrarySortClick(category: CategoryItem, librarySort: LibrarySort) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.updateCategoryLibrarySort(category, librarySort)
        }
    }

    private fun dynamicCategoryName(groupType: Int, categoryName: String): String {
        return groupType.toString() + dynamicCategorySplitter + categoryName
    }

    fun observeLibraryUpdates() {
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
                        updateDownloadBadges(download.mangaItem.id)
                    }
                }
        }

        viewModelScope.launchIO {
            downloadManager.removedChaptersFlow.collect { id -> updateDownloadBadges(id) }
        }

        viewModelScope.launchIO {
            downloadManager.downloadCacheUpdatedFlow.collect {
                // Pass 0L as the mangaId is currently unused and we just need to trigger a global
                // refresh
                updateDownloadBadges(0L)
            }
        }
    }

    fun updateDownloadBadges(mangaId: Long) {
        _downloadRefreshTrigger.update { it + 1 }
    }

    fun collapseExpandAllCategories() {
        viewModelScope.launchIO {
            val updatedAllCollapsed = !libraryScreenState.value.allCollapsed
            val categoryItems = libraryScreenState.value.items.map { it.categoryItem }
            if (categoryItems.isEmpty()) {
                return@launchIO
            }

            when (categoryItems[0].isDynamic) {
                true -> {

                    val collapsedDynamicCategorySet =
                        if (!updatedAllCollapsed) {
                            emptySet()
                        } else {
                            val libraryGroupBy = libraryPreferences.groupBy().get()
                            categoryItems
                                .map { dynamicCategoryName(libraryGroupBy.type, it.name) }
                                .toSet()
                        }

                    libraryPreferences.collapsedDynamicCategories().set(collapsedDynamicCategorySet)
                }
                false -> {
                    val collapsedCategorySet =
                        if (!updatedAllCollapsed) {
                            emptySet()
                        } else {
                            categoryItems.map { it.id.toString() }.toSet()
                        }
                    libraryPreferences.collapsedCategories().set(collapsedCategorySet)
                }
            }
        }
    }

    fun search(searchQuery: String?) {
        _internalLibraryScreenState.update { it.copy(searchQuery = searchQuery) }
    }

    fun saveSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launchIO {
            val currentSearches =
                libraryPreferences
                    .libraryRecentSearches()
                    .get()
                    .split("\n")
                    .filter { it.isNotBlank() }
                    .toMutableList()

            currentSearches.remove(trimmed)
            currentSearches.add(0, trimmed)
            val newSearches = currentSearches.take(10).joinToString("\n")
            libraryPreferences.libraryRecentSearches().set(newSearches)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launchIO { libraryPreferences.libraryRecentSearches().set("") }
    }

    fun removeRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launchIO {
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

    fun deepLinkSearch(searchQuery: String) {
        _internalLibraryScreenState.update {
            it.copy(searchQuery = searchQuery, initialSearch = searchQuery)
        }
    }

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

    fun refreshCategory(categoryItem: CategoryItem) {
        viewModelScope.launchNonCancellable {
            try {
                val mangaIds =
                    if (categoryItem.isDynamic) {
                        val matchedCategory =
                            libraryScreenState.value.items.firstOrNull {
                                it.categoryItem.id == categoryItem.id &&
                                    it.categoryItem.isDynamic == categoryItem.isDynamic &&
                                    it.categoryItem.name == categoryItem.name
                            } ?: return@launchNonCancellable
                        matchedCategory.libraryItems.map { it.displayManga.mangaId }
                    } else {
                        null
                    }
                updateLibraryUseCase(categoryItem, mangaIds)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "Failed to refresh category ${categoryItem.name}" }
            }
        }
    }

    /** sync selected manga to mangadex follows */
    fun syncMangaToDex() {
        viewModelScope.launchIO {
            val mangaIds =
                libraryScreenState.value.selectedItems.map { it.displayManga.mangaId }.distinct()
            StatusSyncJob.startSelectedNow(workManager, mangaIds)
            _internalLibraryScreenState.update { it.copy(selectedItems = listOf()) }
        }
    }

    fun selectAllLibraryMangaItems(libraryMangaItems: List<LibraryMangaItem>) {
        viewModelScope.launchIO {
            val categoryItemIds = libraryMangaItems.map { it.displayManga.mangaId }.toSet()
            _internalLibraryScreenState.update { state ->
                val currentSelected = state.selectedItems

                val selectedItemIds = currentSelected.map { it.displayManga.mangaId }.toSet()

                val allSelected = selectedItemIds.containsAll(categoryItemIds)

                val newSelectedItems = buildList {
                    if (allSelected) {
                        // Unselect all
                        addAll(
                            currentSelected.filterNot {
                                it.displayManga.mangaId in categoryItemIds
                            },
                        )
                    } else {
                        // Select all
                        addAll(currentSelected)
                        addAll(
                            libraryMangaItems.filter {
                                it.displayManga.mangaId !in selectedItemIds
                            },
                        )
                    }
                }

                state.copy(selectedItems = newSelectedItems)
            }
        }
    }

    fun deleteSelectedLibraryMangaItems() {
        viewModelScope.launchNonCancellable {
            val currentSelected = libraryScreenState.value.selectedItems
            clearSelectedManga()

            val mangaIds = currentSelected.map { it.displayManga.mangaId }
            val dbMangas = mangaRepository.getMangaByIds(mangaIds)

            for (dbManga in dbMangas) {
                try {
                    coverCache.deleteFromCache(dbManga)
                    downloadManager.deleteManga(dbManga)
                } catch (e: Exception) {
                    TimberKt.e(e)
                }
                dbManga.favorite = false
            }

            mangaRepository.updateMangaList(dbMangas)
        }
    }

    fun libraryItemLongClick(libraryMangaItem: LibraryMangaItem) {
        viewModelScope.launchIO {
            val index =
                libraryScreenState.value.selectedItems.indexOfFirst {
                    it.displayManga.mangaId == libraryMangaItem.displayManga.mangaId
                }
            val selectedItems = libraryScreenState.value.selectedItems
            val updatedSelectedItems = buildList {
                if (index >= 0) {
                    addAll(selectedItems.filterIndexed { i, _ -> i != index })
                } else {
                    addAll(selectedItems)
                    val categoryItems =
                        categoryUseCases.getCategories.getCategoriesForManga(
                            libraryMangaItem.displayManga.mangaId,
                        )
                    val copy = libraryMangaItem.copy(allCategories = categoryItems)
                    add(copy)
                }
            }

            _internalLibraryScreenState.update {
                it.copy(selectedItems = updatedSelectedItems.distinct().toList())
            }
        }
    }

    fun markChapters(markAction: ChapterMarkActions) {
        viewModelScope.launchIO {
            val selectedItems = libraryScreenState.value.selectedItems
            _internalLibraryScreenState.update { it.copy(selectedItems = listOf()) }

            val mangaIds = selectedItems.map { it.displayManga.mangaId }
            val mangasMap = mangaRepository.getMangaByIds(mangaIds).associateBy { it.id }
            val chaptersMap =
                chapterRepository.getChaptersForMangaIds(mangaIds).groupBy { it.manga_id }

            selectedItems.mapAsync { selectedItem ->
                val mangaId = selectedItem.displayManga.mangaId
                val dbManga = mangasMap[mangaId] ?: return@mapAsync
                val chapterItems =
                    chaptersMap[mangaId]?.mapNotNull { it.toSimpleChapter()?.toChapterItem() }
                        ?: emptyList()

                chapterUseCases.markChapters(markAction, chapterItems)
                chapterUseCases.markChaptersRemote(markAction, dbManga.uuid(), chapterItems)
            }
        }
    }

    fun downloadChapters(downloadAction: DownloadAction) {
        viewModelScope.launchIO {
            val displayMangaList = libraryScreenState.value.selectedItems.map { it.displayManga }
            clearSelectedManga()
            if (
                downloadAction == DownloadAction.Cancel ||
                    downloadAction == DownloadAction.Download ||
                    downloadAction == DownloadAction.Remove ||
                    downloadAction == DownloadAction.ImmediateDownload
            ) {
                return@launchIO
            }

            val mangaIds = displayMangaList.map { it.mangaId }
            val mangasMap = mangaRepository.getMangaByIds(mangaIds).associateBy { it.id }
            val chaptersMap =
                chapterRepository.getChaptersForMangaIds(mangaIds).groupBy { it.manga_id }

            displayMangaList.mapAsync { displayManga ->
                val dbManga = mangasMap[displayManga.mangaId] ?: return@mapAsync
                val rawChapters =
                    chaptersMap[displayManga.mangaId]?.mapNotNull {
                        it.toSimpleChapter()?.toChapterItem()
                    } ?: emptyList()
                val chapterItems =
                    chapterItemFilter
                        .filterChaptersByScanlatorsAndLanguage(
                            rawChapters,
                            dbManga,
                            mangadexPreferences,
                            libraryPreferences,
                        )
                        .reversed()

                when (downloadAction) {
                    DownloadAction.DownloadAll -> {
                        downloadManager.downloadChapters(
                            dbManga,
                            chapterItems.map { it.chapter.toDbChapter() },
                        )
                    }
                    is DownloadAction.DownloadNextUnread -> {
                        val amount = downloadAction.numberToDownload
                        val unreadDbChapters =
                            chapterItems
                                .asSequence()
                                .filter {
                                    val dbChapter = it.chapter.toDbChapter()
                                    !it.chapter.read &&
                                        !it.chapter.isUnavailable &&
                                        !downloadManager.isChapterDownloaded(dbChapter, dbManga) &&
                                        downloadManager.queueState.value.none { queued ->
                                            queued.chapterItem.id == it.chapter.id
                                        }
                                }
                                .sortedWith(chapterSort.sortComparator(dbManga, true))
                                .take(amount)
                                .map { it.chapter.toDbChapter() }
                                .toList()
                        downloadManager.downloadChapters(dbManga, unreadDbChapters)
                    }
                    DownloadAction.DownloadUnread -> {
                        val unreadDbChapters = chapterItems.mapNotNull { item ->
                            item.chapter.takeIf { !it.read }?.toDbChapter()
                        }

                        downloadManager.downloadChapters(dbManga, unreadDbChapters)
                    }
                    DownloadAction.RemoveAll -> {
                        downloadManager.deleteChapters(
                            dbManga,
                            chapterItems.map { it.chapter.toDbChapter() },
                        )
                    }
                    DownloadAction.RemoveRead -> {
                        val readDbChapters = chapterItems.mapNotNull { item ->
                            item.chapter.takeIf { it.read }?.toDbChapter()
                        }

                        downloadManager.deleteChapters(dbManga, readDbChapters)
                    }
                    else -> Unit
                }
            }
        }
    }

    fun openNextUnread(mangaId: Long, openChapter: (Manga, Chapter) -> Unit) {
        viewModelScope.launchIO {
            val manga = mangaRepository.getMangaById(mangaId) ?: return@launchIO
            val chapters = chapterRepository.getChaptersForManga(mangaId)

            // to avoid allocating an intermediate list of available chapters,
            // reducing GC overhead when the user quickly jumps to reading.
            val availableChapters = chapters.mapNotNull { chapter ->
                if (chapter.isAvailable(downloadManager, manga)) {
                    chapter.toSimpleChapter()?.toChapterItem()
                } else {
                    null
                }
            }

            val chapter = ChapterItemSort().getNextUnreadChapter(manga, availableChapters)
            chapter ?: return@launchIO
            openChapter(manga, chapter.chapter.toDbChapter())
        }
    }

    fun shareSelectedManga() {
        val urls =
            libraryScreenState.value.selectedItems
                .map { it.url.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString("\n")
        if (urls.isEmpty()) return
        clearSelectedManga()
        _events.trySend(LibraryScreenEvent.ShareManga(urls))
    }

    fun clearSelectedManga() {
        _internalLibraryScreenState.update { it.copy(selectedItems = listOf()) }
    }

    fun pagerIndexChanged(index: Int) {
        _internalLibraryScreenState.update { it.copy(pagerIndex = index) }
    }

    fun scrollPositionChanged(categoryIndex: Int, scrollPosition: Int) {
        _internalLibraryScreenState.update { state ->
            val newScrollPositions = state.scrollPositions.toMutableMap()
            newScrollPositions[categoryIndex] = scrollPosition
            state.copy(scrollPositions = newScrollPositions)
        }
    }

    fun clearInitialSearch() {
        _internalLibraryScreenState.update { it.copy(initialSearch = "") }
    }

    companion object {
        private var lastLibraryCategoryItems: List<LibraryCategoryItem>? = null
        private var lastPagerIndex: Int? = null
        private var lastScrollPositions: Map<Int, Int>? = null
        private const val dynamicCategorySplitter = "??\t??\t?"

        fun onLowMemory() {
            lastLibraryCategoryItems = null
            lastPagerIndex = null
            lastScrollPositions = null
        }
    }
}
