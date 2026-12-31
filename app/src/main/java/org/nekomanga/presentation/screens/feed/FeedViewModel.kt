package org.nekomanga.presentation.screens.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.map
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.withIOContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.nekomanga.R
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.preferences.toggle
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.feed.FeedScreenType
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.network.ResultError
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.download.DownloadUiModelMapper
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase.DownloadEligibility
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import org.nekomanga.util.paging.DefaultPaginator
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class FeedViewModel
@JvmOverloads
constructor(
    private val updateLibraryUseCase: UpdateLibraryUseCase = Injekt.get(),
    private val validateChapterDownloadUseCase: ValidateChapterDownloadUseCase = Injekt.get(),
) : ViewModel() {
    val preferences: PreferencesHelper = Injekt.get()
    val libraryPreferences: LibraryPreferences = Injekt.get()
    val securityPreferences: SecurityPreferences = Injekt.get()
    val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get()
    private val feedRepository: FeedRepository = Injekt.get()
    private val downloadManager: DownloadManager = Injekt.get()
    private val _uiEvents = Channel<UiText>(Channel.BUFFERED)
    val uiEvents: Flow<UiText> = _uiEvents.receiveAsFlow()
    private val _rawDownloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    private val _feedScreenState =
        MutableStateFlow(
            FeedScreenState(
                feedScreenType = preferences.feedViewType().get(),
                outlineCovers = libraryPreferences.outlineOnCovers().get(),
                dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
                outlineCards = preferences.feedViewOutlineCards().get(),
                incognitoMode = securityPreferences.incognitoMode().get(),
                groupUpdateChapters = preferences.groupChaptersUpdates().get(),
                downloadOnlyOnUnmetered = preferences.downloadOnlyOverUnmetered().get(),
                swipeRefreshEnabled = preferences.swipeRefreshFeedScreen().get(),
            ),
        )

    private val _historyScreenPagingState =
        MutableStateFlow(
            HistoryScreenPagingState(historyGrouping = preferences.historyChapterGrouping().get()),
        )

    private val _updatesScreenPagingState =
        MutableStateFlow(
            UpdatesScreenPagingState(updatesSortedByFetch = preferences.sortFetchedTime().get()),
        )

    private val _summaryScreenPagingState = MutableStateFlow(SummaryScreenPagingState())

    val feedScreenState: StateFlow<FeedScreenState> = _feedScreenState.asStateFlow()

    val updatesScreenPagingState: StateFlow<UpdatesScreenPagingState> =
        _updatesScreenPagingState.asStateFlow()

    val historyScreenPagingState: StateFlow<HistoryScreenPagingState> =
        _historyScreenPagingState.asStateFlow()

    val summaryScreenPagingState: StateFlow<SummaryScreenPagingState> =
        _summaryScreenPagingState.asStateFlow()

    private var searchJob: Job? = null
    private var refreshHistoryJob: Job? = null
    private var refreshUpdatesJob: Job? = null

    /**
     * Only one load of a list runs at a time. Two at once can lose a page or bring back old
     * entries.
     */
    private val updatesMutex = Mutex()
    private val historyMutex = Mutex()
    private val summaryMutex = Mutex()

    private val updatesPaginator =
        DefaultPaginator(
            initialKey = _updatesScreenPagingState.value.offset,
            onLoadUpdated = {
                _updatesScreenPagingState.update { state -> state.copy(pageLoading = it) }
            },
            onRequest = {
                val state = _updatesScreenPagingState.value
                readUpdates(state.offset, state.updatesSortedByFetch).map { page ->
                    Pair(page.hasNextPage, listOf(page))
                }
            },
            getNextKey = { pages -> pages.first().nextOffset },
            onError = {
                _updatesScreenPagingState.update { state -> state.copy(pageLoading = false) }
            },
            onSuccess = { hasNextPage, pages, newKey ->
                val items = pages.first().items
                _updatesScreenPagingState.update { state ->
                    state.copy(
                        offset = newKey,
                        pageLoading = false,
                        hasMoreResults = hasNextPage,
                        // empty the list before adding the first page in case it was loaded from
                        // cache
                        updatesFeedMangaList =
                            if (state.offset == 0) {
                                items.toList()
                            } else {
                                (state.updatesFeedMangaList + items).toList()
                            },
                    )
                }
            },
        )

    private val historyPaginator =
        DefaultPaginator(
            initialKey = _historyScreenPagingState.value.offset,
            onLoadUpdated = {
                _historyScreenPagingState.update { state -> state.copy(pageLoading = it) }
            },
            onRequest = {
                val offset = _historyScreenPagingState.value.offset
                val isSeriesGrouping =
                    offset > 0 &&
                        _historyScreenPagingState.value.historyGrouping == FeedHistoryGroup.Series
                val seenIds =
                    if (isSeriesGrouping) {
                        _historyScreenPagingState.value.historyFeedMangaList
                            .map { it.mangaId }
                            .toSet()
                    } else {
                        emptySet()
                    }
                val seenUrls =
                    if (isSeriesGrouping) {
                        _historyScreenPagingState.value.historyFeedMangaList
                            .mapNotNull { it.mangaUrl.takeIf { url -> url.isNotBlank() } }
                            .toSet()
                    } else {
                        emptySet()
                    }
                feedRepository
                    .getHistoryPage(
                        offset = offset,
                        limit = HISTORY_ENDLESS_LIMIT,
                        group = _historyScreenPagingState.value.historyGrouping,
                        seenMangaIds = seenIds,
                        seenMangaUrls = seenUrls,
                    )
                    .map { page -> Pair(page.hasNextPage, page.items.toFeedMangaList()) }
            },
            getNextKey = { _historyScreenPagingState.value.offset + HISTORY_ENDLESS_LIMIT },
            onError = {
                _historyScreenPagingState.update { state -> state.copy(pageLoading = false) }
            },
            onSuccess = { hasNextPage, items, newKey ->
                _historyScreenPagingState.update { state ->
                    state.copy(
                        offset = newKey,
                        pageLoading = false,
                        hasMoreResults = hasNextPage,
                        // empty the list before adding the first page in case it was loaded from
                        // cache
                        historyFeedMangaList =
                            if (state.offset == 0) {
                                items.toList()
                            } else {
                                (state.historyFeedMangaList + items).toList()
                            },
                    )
                }
            },
        )

    override fun onCleared() {
        saveItems()
    }

    fun saveItems() {
        lastUpdatesFeedMangaList = _updatesScreenPagingState.value.updatesFeedMangaList
        lastHistoryFeedMangaList = _historyScreenPagingState.value.historyFeedMangaList
        lastUpdatesOffset = _updatesScreenPagingState.value.offset
        lastHistoryOffset = _historyScreenPagingState.value.offset
        lastSummaryUpdatesFeedMangaList = _summaryScreenPagingState.value.updatesFeedMangaList
        lastContinueReadingList = _summaryScreenPagingState.value.continueReadingList
        lastSummaryNewlyAddedFeedMangaList = _summaryScreenPagingState.value.newlyAddedFeedMangaList
    }

    init {

        populateItems()
        observeDownloads()

        LibraryUpdateJob.updateFlow
            .onEach(::onUpdateManga)
            .filter { it != null && it != LibraryUpdateJob.STARTING_UPDATE_SOURCE }
            // One refresh covers all manga that were updated while the last refresh was running.
            .conflate()
            .onEach {
                withIOContext {
                    reloadUpdatesPages()
                    if (_feedScreenState.value.feedScreenType == FeedScreenType.Summary) {
                        reloadSummary()
                    }
                }
            }
            .launchIn(viewModelScope)
        viewModelScope.launchIO {
            val downloads =
                downloadManager.queueState.value
                    .map { download ->
                        DownloadItem(
                            mangaItem = download.mangaItem,
                            chapterItem =
                                download.chapterItem.toChapterItem(
                                    download.status,
                                    download.progress,
                                ),
                        )
                    }
                    .toList()

            _rawDownloads.value = downloads
        }

        if (_feedScreenState.value.firstLoad) {
            _feedScreenState.update { state -> state.copy(firstLoad = false) }
            viewModelScope.launchIO {
                val hasExistingItems =
                    when (_feedScreenState.value.feedScreenType) {
                        FeedScreenType.Summary -> false
                        FeedScreenType.History ->
                            _historyScreenPagingState.value.historyFeedMangaList.isNotEmpty()
                        FeedScreenType.Updates ->
                            _updatesScreenPagingState.value.updatesFeedMangaList.isNotEmpty()
                    }
                if (!hasExistingItems) {
                    loadNextPage()
                }
            }
        }

        preferences.useVividColorHeaders().changes().observeAndUpdate(viewModelScope) { enabled ->
            _feedScreenState.update { it.copy(useVividColorHeaders = enabled) }
        }

        securityPreferences.incognitoMode().changes().observeAndUpdate(viewModelScope) { incognito
            ->
            _feedScreenState.update { state -> state.copy(incognitoMode = incognito) }
        }

        preferences.downloadOnlyOverUnmetered().changes().observeAndUpdate(viewModelScope) {
            _feedScreenState.update { state -> state.copy(downloadOnlyOnUnmetered = it) }
        }

        preferences.feedViewOutlineCards().changes().observeAndUpdate(viewModelScope) {
            _feedScreenState.update { state -> state.copy(outlineCards = it) }
        }

        libraryPreferences.outlineOnCovers().changes().observeAndUpdate(viewModelScope) {
            _feedScreenState.update { state -> state.copy(outlineCovers = it) }
        }

        preferences.groupChaptersUpdates().changes().observeAndUpdate(viewModelScope) {
            _feedScreenState.update { state -> state.copy(groupUpdateChapters = it) }
        }

        preferences.historyChapterGrouping().changes().drop(1).observeAndUpdate(viewModelScope) {
            _historyScreenPagingState.update { state -> state.copy(historyGrouping = it) }
            restartHistoryFeed()
            refreshSearch()
        }

        preferences.feedViewType().changes().drop(1).observeAndUpdate(viewModelScope) { type ->
            when (type) {
                FeedScreenType.Summary -> Unit
                FeedScreenType.History -> {
                    _historyScreenPagingState.update { state ->
                        state.copy(
                            searchHistoryFeedMangaList = listOf(),
                            searchQuery = "",
                        )
                    }
                }
                FeedScreenType.Updates -> {
                    _updatesScreenPagingState.update { state ->
                        state.copy(
                            searchUpdatesFeedMangaList = listOf(),
                            searchQuery = "",
                        )
                    }
                }
            }

            _feedScreenState.update { state -> state.copy(feedScreenType = type) }
            when (type) {
                FeedScreenType.Summary -> loadSummaryPage()
                FeedScreenType.History -> {
                    if (_historyScreenPagingState.value.historyFeedMangaList.isEmpty()) {
                        _historyScreenPagingState.update { state -> state.copy(offset = 0) }
                        historyPaginator.reset()
                        loadNextPage()
                    } else {
                        refreshHistoryFeed()
                    }
                }
                FeedScreenType.Updates -> {
                    if (_updatesScreenPagingState.value.updatesFeedMangaList.isEmpty()) {
                        _updatesScreenPagingState.update { state -> state.copy(offset = 0) }
                        updatesPaginator.reset()
                        loadNextPage()
                    } else {
                        refreshUpdatesFeed()
                    }
                }
            }
        }

        preferences.swipeRefreshFeedScreen().changes().observeAndUpdate(viewModelScope) {
            _feedScreenState.update { state -> state.copy(swipeRefreshEnabled = it) }
        }

        preferences.sortFetchedTime().changes().drop(1).observeAndUpdate(viewModelScope) {
            _updatesScreenPagingState.update { state -> state.copy(updatesSortedByFetch = it) }
            restartUpdatesFeed()
            refreshSearch()
        }
    }

    fun loadNextPage() {
        viewModelScope.launchIO {
            when (_feedScreenState.value.feedScreenType) {
                FeedScreenType.Summary -> loadSummaryPage()
                FeedScreenType.History -> historyMutex.withLock { historyPaginator.loadNextItems() }
                FeedScreenType.Updates -> updatesMutex.withLock { updatesPaginator.loadNextItems() }
            }
        }
    }

    fun switchViewType(feedScreenType: FeedScreenType) {
        viewModelScope.launchIO { preferences.feedViewType().set(feedScreenType) }
    }

    fun toggleSwipeRefresh() {
        viewModelScope.launchIO { preferences.swipeRefreshFeedScreen().toggle() }
    }

    fun toggleChapterRead(chapterItem: ChapterItem) {
        viewModelScope.launchIO {
            val updatedChapterItem = feedRepository.toggleChapterRead(chapterItem)
            updateReadOnFeed(updatedChapterItem)
            if (updatedChapterItem.chapter.read) {
                if (
                    preferences.removeAfterMarkedAsRead().get() &&
                        updatedChapterItem.chapter.canDeleteChapter()
                ) {
                    feedRepository.deleteChapter(updatedChapterItem)
                }
            }
        }
    }

    fun togglerGroupUpdateChapters() {
        viewModelScope.launchIO { preferences.groupChaptersUpdates().toggle() }
    }

    fun toggleGroupHistoryType(historyGrouping: FeedHistoryGroup) {
        viewModelScope.launchIO { preferences.historyChapterGrouping().set(historyGrouping) }
    }

    fun toggleOutlineCards() {
        viewModelScope.launchIO { preferences.feedViewOutlineCards().toggle() }
    }

    fun toggleOutlineCovers() {
        viewModelScope.launchIO { libraryPreferences.outlineOnCovers().toggle() }
    }

    fun toggleShowingDownloads() {
        viewModelScope.launchIO {
            _feedScreenState.update { it.copy(showingDownloads = !it.showingDownloads) }
        }
    }

    fun toggleDownloader() {
        viewModelScope.launch {
            when (downloadManager.isRunning) {
                true -> downloadManager.pauseDownloads()
                false -> downloadManager.startDownloads()
            }
        }
    }

    fun clearDownloadQueue() {
        viewModelScope.launch { downloadManager.clearQueue() }
    }

    fun toggleLibraryUpdate(start: Boolean) {
        viewModelScope.launchNonCancellable {
            try {
                if (start) {
                    updateLibraryUseCase()
                } else {
                    updateLibraryUseCase.stop()
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "Failed to toggle library update" }
            }
        }
    }

    fun toggleUploadsSortOrder() {
        viewModelScope.launchIO { preferences.sortFetchedTime().toggle() }
    }

    fun deleteAllHistoryForAllManga() {
        refreshHistoryJob?.cancel()
        viewModelScope.launchIO {
            _historyScreenPagingState.update {
                it.copy(
                    offset = 0,
                    historyFeedMangaList = listOf(),
                    searchHistoryFeedMangaList = listOf(),
                    searchQuery = "",
                )
            }
            feedRepository.deleteAllHistory()
            restartHistoryFeed()
            loadSummaryPage()
        }
    }

    fun deleteAllHistory(feedManga: FeedManga) {
        viewModelScope.launchIO {
            feedRepository.deleteAllHistoryForManga(feedManga.mangaId, feedManga.mangaUrl)
            onHistoryRemoved { entry ->
                entry.takeIf {
                    if (feedManga.mangaUrl.isNotBlank()) {
                        it.mangaUrl != feedManga.mangaUrl
                    } else {
                        it.mangaId != feedManga.mangaId
                    }
                }
            }
        }
    }

    fun deleteHistory(feedManga: FeedManga, simpleChapter: SimpleChapter) {
        viewModelScope.launchIO {
            if (!simpleChapter.isRemoved) {
                feedRepository.markChapter(
                    simpleChapter.toChapterItem(),
                    ChapterMarkActions.Unread(),
                )
            }

            feedRepository.deleteHistoryForChapter(simpleChapter.url)

            _summaryScreenPagingState.update { state ->
                state.copy(
                    continueReadingList =
                        state.continueReadingList
                            .filter { fm -> fm.mangaId != feedManga.mangaId }
                            .toList(),
                )
            }
            onHistoryRemoved { entry ->
                entry
                    .copy(chapters = entry.chapters.filter { it.chapter.url != simpleChapter.url })
                    .takeIf { it.chapters.isNotEmpty() }
            }
        }
    }

    /**
     * Shows the removal at once with [withoutRemoved], which returns null for an entry that is
     * gone. The refresh is needed as well: the next page starts earlier now, and a series can move
     * down.
     */
    private fun onHistoryRemoved(withoutRemoved: (FeedManga) -> FeedManga?) {
        _historyScreenPagingState.update {
            it.copy(
                historyFeedMangaList = it.historyFeedMangaList.mapNotNull(withoutRemoved),
                searchHistoryFeedMangaList =
                    it.searchHistoryFeedMangaList.mapNotNull(withoutRemoved),
            )
        }
        refreshHistoryFeed()
        refreshSearch()
        loadSummaryPage()
    }

    fun loadSummaryPage() {
        viewModelScope.launchIO { reloadSummary() }
    }

    /** Reads the lists of the Summary again. Each one shows as soon as it is there. */
    private suspend fun reloadSummary() {
        summaryMutex.withLock {
            coroutineScope {
                launch {
                    feedRepository.getSummaryUpdatesList().onOk { list ->
                        _summaryScreenPagingState.update { state ->
                            state.copy(
                                updatesFeedMangaList = list.toFeedMangaList(),
                                updatingUpdates = false,
                            )
                        }
                    }
                }

                launch {
                    feedRepository.getSummaryContinueReadingList().onOk { list ->
                        _summaryScreenPagingState.update { state ->
                            state.copy(
                                continueReadingList = list.toFeedMangaList(),
                                updatingContinueReading = false,
                            )
                        }
                    }
                }

                launch {
                    feedRepository.getSummaryNewlyAddedList().onOk { list ->
                        _summaryScreenPagingState.update { state ->
                            state.copy(
                                newlyAddedFeedMangaList = list.toFeedMangaList(),
                                updatingNewlyAdded = false,
                            )
                        }
                    }
                }
            }
        }
    }

    fun search(searchQuery: String?) {
        searchJob?.cancel()
        searchJob = viewModelScope.launchIO {
            if (searchQuery.isNullOrBlank()) {
                when (_feedScreenState.value.feedScreenType) {
                    FeedScreenType.Summary -> Unit
                    FeedScreenType.History ->
                        _historyScreenPagingState.update {
                            it.copy(
                                searchHistoryFeedMangaList = listOf(),
                                searchQuery = "",
                            )
                        }
                    FeedScreenType.Updates ->
                        _updatesScreenPagingState.update {
                            it.copy(
                                searchUpdatesFeedMangaList = listOf(),
                                searchQuery = "",
                            )
                        }
                }
            } else {
                when (_feedScreenState.value.feedScreenType) {
                    FeedScreenType.Summary -> Unit
                    FeedScreenType.History -> {
                        feedRepository
                            .getHistoryPage(
                                searchQuery,
                                offset = 0,
                                limit = 100,
                                _historyScreenPagingState.value.historyGrouping,
                            )
                            .onOk { page ->
                                _historyScreenPagingState.update {
                                    it.copy(
                                        searchQuery = searchQuery,
                                        searchHistoryFeedMangaList = page.items.toFeedMangaList(),
                                    )
                                }
                            }
                    }
                    FeedScreenType.Updates -> {
                        readUpdates(
                                offset = 0,
                                sortedByFetch =
                                    _updatesScreenPagingState.value.updatesSortedByFetch,
                                searchQuery = searchQuery,
                                limit = 100,
                            )
                            .onOk { page ->
                                _updatesScreenPagingState.update {
                                    it.copy(
                                        searchQuery = searchQuery,
                                        searchUpdatesFeedMangaList = page.items,
                                    )
                                }
                            }
                    }
                }
            }
        }
    }

    /** Runs the search of the open list again. */
    private fun refreshSearch() {
        // A search that is still running is newer than the one on screen.
        if (searchJob?.isActive == true) return
        when (_feedScreenState.value.feedScreenType) {
            FeedScreenType.Summary -> Unit
            FeedScreenType.History -> search(_historyScreenPagingState.value.searchQuery)
            FeedScreenType.Updates -> search(_updatesScreenPagingState.value.searchQuery)
        }
    }

    fun downloadChapter(
        chapterItem: ChapterItem,
        feedManga: FeedManga,
        downloadAction: DownloadAction,
    ) {
        viewModelScope.launchIO {
            val isRemovalOrCancel =
                downloadAction == DownloadAction.Remove || downloadAction == DownloadAction.Cancel
            if (!isRemovalOrCancel) {
                when (
                    val eligibility =
                        validateChapterDownloadUseCase(
                            chapterItem.chapter.scanlator,
                            chapterItem.chapter.isUnavailable,
                        )
                ) {
                    is DownloadEligibility.UnsupportedGroup -> {
                        _uiEvents.send(
                            UiText.StringResource(
                                R.string.scanlator_not_supported_try_webview,
                                eligibility.groupName,
                            ),
                        )
                        return@launchIO
                    }
                    DownloadEligibility.Unavailable -> {
                        _uiEvents.send(UiText.StringResource(R.string.chapter_not_available))
                        return@launchIO
                    }
                    DownloadEligibility.Eligible -> Unit
                }
            }

            feedRepository.downloadChapter(feedManga.toFeedItem(), chapterItem, downloadAction)
            if (isRemovalOrCancel) {
                updateDownloadOnFeed(chapterItem.chapter.id, null)
            }
        }
    }

    fun onDownloadRowAction(action: DownloadRowAction) {
        viewModelScope.launchIO {
            when (action) {
                is DownloadRowAction.DeleteDownload -> {
                    val downloadItem =
                        _rawDownloads.value.firstOrNull {
                            it.chapterItem.chapter.id == action.chapterId
                        }
                    if (downloadItem != null) {
                        downloadManager.deletePendingDownloadsItems(listOf(downloadItem))
                    } else {
                        val downloadsToDelete =
                            downloadManager.queueState.value.filter { download ->
                                download.chapterItem.id == action.chapterId
                            }
                        if (downloadsToDelete.isNotEmpty()) {
                            downloadManager.deletePendingDownloads(downloadsToDelete)
                        }
                    }
                }
                is DownloadRowAction.MoveDownload -> {
                    downloadManager.reorderQueue { queue ->
                        queue.withChapterMoved(action.chapterId, action.direction)
                    }
                }
                is DownloadRowAction.MoveSeries -> {
                    downloadManager.reorderQueue { queue ->
                        queue.withSeriesMoved(action.mangaId, action.direction)
                    }
                }
                is DownloadRowAction.CancelSeries -> {
                    val downloadsToDelete =
                        downloadManager.queueState.value.filter { download ->
                            download.mangaItem.id == action.mangaId
                        }
                    downloadManager.deletePendingDownloads(downloadsToDelete)
                }
            }
        }
    }

    fun cancelDownloadSource(sourceName: String) {
        viewModelScope.launchIO {
            val downloadsToDelete =
                downloadManager.queueState.value.filter { download ->
                    download.source.name == sourceName
                }
            downloadManager.deletePendingDownloads(downloadsToDelete)
        }
    }

    fun toggleDownloadOnUnmetered() {
        viewModelScope.launchIO { preferences.downloadOnlyOverUnmetered().toggle() }
    }

    private fun onUpdateManga(mangaId: Long?) {
        when (mangaId) {
            null -> _feedScreenState.update { it.copy(isRefreshing = false) }
            LibraryUpdateJob.STARTING_UPDATE_SOURCE ->
                _feedScreenState.update { it.copy(isRefreshing = true) }
            else -> Unit
        }
    }

    private fun refreshUpdatesFeed() {
        refreshUpdatesJob?.cancel()
        refreshUpdatesJob = viewModelScope.launchIO { reloadUpdatesPages() }
    }

    private fun refreshHistoryFeed() {
        refreshHistoryJob?.cancel()
        refreshHistoryJob = viewModelScope.launchIO { reloadHistoryPages() }
    }

    /**
     * Reads the page of Updates at [offset], and the pages after it while there is no chapter to
     * show. All chapters of a page can be from blocked groups, and the screen asks for the next
     * page only when the user scrolls to the end of the list.
     */
    private suspend fun readUpdates(
        offset: Int,
        sortedByFetch: Boolean,
        searchQuery: String = "",
        limit: Int = UPDATES_ENDLESS_LIMIT,
    ): Result<UpdatesPage, ResultError.Generic> {
        var nextOffset = offset
        var page: FeedPage
        do {
            page =
                feedRepository
                    .getUpdatesPage(searchQuery, nextOffset, limit, sortedByFetch)
                    .getOrElse { error ->
                        return Err(error)
                    }
            nextOffset += limit
        } while (page.items.isEmpty() && page.hasNextPage)
        return Ok(UpdatesPage(page.items.toFeedMangaList(), page.hasNextPage, nextOffset))
    }

    /** Empties Updates and loads its first page. */
    private fun restartUpdatesFeed() {
        viewModelScope.launchIO {
            updatesMutex.withLock {
                _updatesScreenPagingState.update { state ->
                    state.copy(offset = 0, updatesFeedMangaList = listOf())
                }
                updatesPaginator.reset()
                updatesPaginator.loadNextItems()
            }
        }
    }

    /** Empties the history and loads its first page. */
    private fun restartHistoryFeed() {
        viewModelScope.launchIO {
            historyMutex.withLock {
                _historyScreenPagingState.update { state ->
                    state.copy(offset = 0, historyFeedMangaList = listOf())
                }
                historyPaginator.reset()
                historyPaginator.loadNextItems()
            }
        }
    }

    /** Reads the loaded pages of Updates again, or the first page when none is loaded. */
    private suspend fun reloadUpdatesPages() {
        updatesMutex.withLock {
            val currentState = _updatesScreenPagingState.value
            val mutableFeedManga = mutableListOf<FeedManga>()
            var offset = 0
            var fetchFailed = false
            var lastHasNextPage = true

            do {
                readUpdates(offset, currentState.updatesSortedByFetch)
                    .onOk { page ->
                        mutableFeedManga.addAll(page.items)
                        lastHasNextPage = page.hasNextPage
                        offset = page.nextOffset
                    }
                    .onErr { error ->
                        TimberKt.e { "Failed to refresh updates page at offset $offset: $error" }
                        fetchFailed = true
                    }
            } while (!fetchFailed && lastHasNextPage && offset < currentState.offset)

            if (!fetchFailed) {
                _updatesScreenPagingState.update { state ->
                    state.copy(
                        updatesFeedMangaList = mutableFeedManga.toList(),
                        hasMoreResults = lastHasNextPage,
                        offset = offset,
                    )
                }
            }
        }
    }

    /** Reads the loaded pages of the history again, or the first page when none is loaded. */
    private suspend fun reloadHistoryPages() {
        historyMutex.withLock {
            val currentState = _historyScreenPagingState.value
            val mutableFeedManga = mutableListOf<FeedManga>()
            val limit = HISTORY_ENDLESS_LIMIT
            val targetOffset = maxOf(limit, currentState.offset)
            var fetchFailed = false
            var lastHasNextPage = true

            for (i in 0 until targetOffset step limit) {
                val isSeriesGrouping =
                    i > 0 && currentState.historyGrouping == FeedHistoryGroup.Series
                val seenIds =
                    if (isSeriesGrouping) {
                        mutableFeedManga.map { it.mangaId }.toSet()
                    } else {
                        emptySet()
                    }
                val seenUrls =
                    if (isSeriesGrouping) {
                        mutableFeedManga
                            .mapNotNull { it.mangaUrl.takeIf { url -> url.isNotBlank() } }
                            .toSet()
                    } else {
                        emptySet()
                    }
                feedRepository
                    .getHistoryPage(
                        offset = i,
                        limit = limit,
                        group = currentState.historyGrouping,
                        seenMangaIds = seenIds,
                        seenMangaUrls = seenUrls,
                    )
                    .onOk { page ->
                        mutableFeedManga.addAll(page.items.toFeedMangaList())
                        lastHasNextPage = page.hasNextPage
                    }
                    .onErr { error ->
                        TimberKt.e { "Failed to refresh history page at offset $i: $error" }
                        fetchFailed = true
                    }
                if (fetchFailed) break
            }

            if (!fetchFailed) {
                _historyScreenPagingState.update { state ->
                    state.copy(
                        historyFeedMangaList = mutableFeedManga.toList(),
                        hasMoreResults = lastHasNextPage,
                        offset = targetOffset,
                    )
                }
            }
        }
    }

    fun updateMangaForChanges() {
        if (!_feedScreenState.value.firstLoad) {
            viewModelScope.launchIO {
                delay(500L)
                refreshSearch()
                when (feedScreenState.value.feedScreenType) {
                    FeedScreenType.Summary -> loadSummaryPage()
                    FeedScreenType.History -> refreshHistoryFeed()
                    FeedScreenType.Updates -> refreshUpdatesFeed()
                }
            }
        }
    }

    private fun updateReadOnFeed(chapterItem: ChapterItem) {
        val chapter = chapterItem.chapter
        updateChapterOnFeed(chapter.id) {
            // Only the history knows when the chapter was read, and it needs that for its dates.
            it.copy(chapter = chapter.copy(lastRead = it.chapter.lastRead))
        }

        val summary = _summaryScreenPagingState.value
        val isOnSummary =
            listOf(
                    summary.updatesFeedMangaList,
                    summary.newlyAddedFeedMangaList,
                    summary.continueReadingList,
                )
                .any { list -> list.any { it.hasChapter(chapter.id) } }
        if (isOnSummary) {
            loadSummaryPage()
        }
    }

    private fun updateDownloadOnFeed(chapterId: Long, download: Download?) {
        updateChapterOnFeed(chapterId) {
            it.copy(
                downloadState = download?.status ?: Download.State.NOT_DOWNLOADED,
                downloadProgress = download?.progress ?: 0,
            )
        }
    }

    /** Changes the chapter in every list of the Feed that has it. */
    private fun updateChapterOnFeed(chapterId: Long, change: (ChapterItem) -> ChapterItem) {
        _historyScreenPagingState.update {
            it.copy(
                historyFeedMangaList = it.historyFeedMangaList.updateChapter(chapterId, change),
                searchHistoryFeedMangaList =
                    it.searchHistoryFeedMangaList.updateChapter(chapterId, change),
            )
        }
        _updatesScreenPagingState.update {
            it.copy(
                updatesFeedMangaList = it.updatesFeedMangaList.updateChapter(chapterId, change),
                searchUpdatesFeedMangaList =
                    it.searchUpdatesFeedMangaList.updateChapter(chapterId, change),
            )
        }
        _summaryScreenPagingState.update {
            it.copy(
                updatesFeedMangaList = it.updatesFeedMangaList.updateChapter(chapterId, change),
                newlyAddedFeedMangaList =
                    it.newlyAddedFeedMangaList.updateChapter(chapterId, change),
                continueReadingList = it.continueReadingList.updateChapter(chapterId, change),
            )
        }
    }

    private fun updateDownloadQueue(download: Download) {
        _rawDownloads.update { current ->
            val indexOfDownload = current.indexOfFirst {
                it.chapterItem.chapter.id == download.chapterItem.id
            }
            if (indexOfDownload < 0) {
                current
            } else {
                current.toMutableList().apply {
                    if (download.status == Download.State.DOWNLOADED) {
                        removeAt(indexOfDownload)
                    } else {
                        this[indexOfDownload] =
                            this[indexOfDownload].copy(
                                chapterItem =
                                    download.chapterItem.toChapterItem(
                                        download.status,
                                        download.progress,
                                    ),
                            )
                    }
                }
            }
        }
    }

    private fun observeDownloads() {
        _rawDownloads
            .map(DownloadUiModelMapper::map)
            .flowOn(Dispatchers.Default)
            .onEach { uiModel ->
                _feedScreenState.update { it.copy(downloadScreenUiModel = uiModel) }
            }
            .launchIn(viewModelScope)

        viewModelScope.launchIO {
            downloadManager.queueState.debounce(100).collectLatest { queueDownloads ->
                val downloads =
                    queueDownloads
                        .map { download ->
                            DownloadItem(
                                mangaItem = download.mangaItem,
                                chapterItem =
                                    download.chapterItem.toChapterItem(
                                        download.status,
                                        download.progress,
                                    ),
                            )
                        }
                        .toList()

                _rawDownloads.value = downloads
            }
        }

        viewModelScope.launchIO {
            combine(
                    preferences.downloadOnlyOverUnmetered().changes().distinctUntilChanged(),
                    downloadManager.isDownloaderRunning,
                    downloadManager.networkStateFlow(),
                ) { downloadOnlyOverWifi, downloadRunning, networkStateFlow ->
                    Triple(downloadOnlyOverWifi, downloadRunning, networkStateFlow)
                }
                .collectLatest { results ->
                    val result =
                        if (!results.third.isUnmetered && results.first) {
                            DownloaderStatus.NetworkPaused
                        } else if (results.second) {
                            DownloaderStatus.Running
                        } else {
                            DownloaderStatus.Paused
                        }
                    _feedScreenState.update { it.copy(downloaderStatus = result) }
                }
        }

        viewModelScope.launchIO {
            downloadManager
                .statusFlow()
                .catch { error -> TimberKt.e(error) }
                .collect { download ->
                    updateDownloadOnFeed(download.chapterItem.id, download)
                    updateDownloadQueue(download)
                }
        }

        viewModelScope.launchIO {
            downloadManager
                .progressFlow()
                .catch { error -> TimberKt.e(error) }
                .collect { download ->
                    updateDownloadOnFeed(download.chapterItem.id, download)
                    updateDownloadQueue(download)
                }
        }
    }

    fun populateItems() {
        val cachedUpdates = lastUpdatesFeedMangaList
        val cachedHistory = lastHistoryFeedMangaList
        val cachedUpdatesOffset = lastUpdatesOffset
        val cachedHistoryOffset = lastHistoryOffset
        val cachedSummaryUpdates = lastSummaryUpdatesFeedMangaList
        val cachedContinueReading = lastContinueReadingList
        val cachedNewlyAdded = lastSummaryNewlyAddedFeedMangaList

        lastUpdatesFeedMangaList = null
        lastHistoryFeedMangaList = null
        lastUpdatesOffset = null
        lastHistoryOffset = null
        lastSummaryUpdatesFeedMangaList = null
        lastContinueReadingList = null
        lastSummaryNewlyAddedFeedMangaList = null

        // An empty list is not restored. Its tab loads the first page when it opens.
        if (!cachedUpdates.isNullOrEmpty()) {
            _updatesScreenPagingState.update {
                it.copy(
                    updatesFeedMangaList = cachedUpdates,
                    offset = cachedUpdatesOffset ?: it.offset,
                )
            }
            refreshUpdatesFeed()
        }
        if (!cachedHistory.isNullOrEmpty()) {
            _historyScreenPagingState.update {
                it.copy(
                    historyFeedMangaList = cachedHistory,
                    offset = cachedHistoryOffset ?: it.offset,
                )
            }
            refreshHistoryFeed()
        }
        if (
            cachedSummaryUpdates != null ||
                cachedContinueReading != null ||
                cachedNewlyAdded != null
        ) {
            _summaryScreenPagingState.update {
                it.copy(
                    updatesFeedMangaList = cachedSummaryUpdates ?: it.updatesFeedMangaList,
                    continueReadingList = cachedContinueReading ?: it.continueReadingList,
                    newlyAddedFeedMangaList = cachedNewlyAdded ?: it.newlyAddedFeedMangaList,
                )
            }
        }

        loadSummaryPage()
    }

    /** Chapters of Updates, and the offset of the chapters after them. */
    private class UpdatesPage(
        val items: List<FeedManga>,
        val hasNextPage: Boolean,
        val nextOffset: Int,
    )

    companion object {

        private var lastUpdatesFeedMangaList: List<FeedManga>? = null
        private var lastHistoryFeedMangaList: List<FeedManga>? = null
        private var lastUpdatesOffset: Int? = null
        private var lastHistoryOffset: Int? = null
        private var lastSummaryUpdatesFeedMangaList: List<FeedManga>? = null
        private var lastContinueReadingList: List<FeedManga>? = null
        private var lastSummaryNewlyAddedFeedMangaList: List<FeedManga>? = null

        fun onLowMemory() {
            lastUpdatesFeedMangaList = null
            lastHistoryFeedMangaList = null
            lastUpdatesOffset = null
            lastHistoryOffset = null
            lastSummaryUpdatesFeedMangaList = null
            lastContinueReadingList = null
            lastSummaryNewlyAddedFeedMangaList = null
        }

        const val HISTORY_ENDLESS_LIMIT = 15
        const val UPDATES_ENDLESS_LIMIT = 200
    }
}

private fun FeedManga.hasChapter(chapterId: Long): Boolean = chapters.any {
    it.chapter.id == chapterId
}

/** Changes the chapter in every entry that has it. A manga can have more than one entry. */
private fun List<FeedManga>.updateChapter(
    chapterId: Long,
    change: (ChapterItem) -> ChapterItem,
): List<FeedManga> = map { feedManga ->
    if (feedManga.hasChapter(chapterId)) {
        feedManga.copy(
            chapters =
                feedManga.chapters.map { if (it.chapter.id == chapterId) change(it) else it },
        )
    } else {
        feedManga
    }
}

/**
 * The queue with [chapterId]'s download moved to the top or bottom, or null when that chapter is no
 * longer queued or is already there, so the downloader is not paused and restarted for nothing. The
 * download list on screen can still show a chapter that has just finished or been removed.
 */
internal fun List<Download>.withChapterMoved(
    chapterId: Long,
    direction: MoveDownloadDirection,
): List<Download>? {
    val (moved, rest) = partition { download -> download.chapterItem.id == chapterId }
    if (moved.isEmpty()) return null
    val reordered =
        when (direction) {
            MoveDownloadDirection.Top -> moved + rest
            MoveDownloadDirection.Bottom -> rest + moved
        }
    return reordered.takeIf { it != this }
}

/**
 * The queue with [mangaId]'s downloads moved to the top or bottom, or null when none of them is
 * queued anymore or they are already there, so the downloader is not paused and restarted for
 * nothing.
 */
internal fun List<Download>.withSeriesMoved(
    mangaId: Long,
    direction: MoveDownloadDirection,
): List<Download>? {
    val (moved, rest) = partition { download -> download.mangaItem.id == mangaId }
    if (moved.isEmpty()) return null
    val reordered =
        when (direction) {
            MoveDownloadDirection.Top -> moved + rest
            MoveDownloadDirection.Bottom -> rest + moved
        }
    return reordered.takeIf { it != this }
}
