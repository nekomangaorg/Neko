package org.nekomanga.presentation.screens.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.withIOContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.preferences.toggle
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedScreenType
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.feed.controller.FeedDownloadsController
import org.nekomanga.presentation.screens.feed.controller.FeedDownloadsControllerImpl
import org.nekomanga.presentation.screens.feed.controller.FeedHistoryController
import org.nekomanga.presentation.screens.feed.controller.FeedHistoryControllerImpl
import org.nekomanga.presentation.screens.feed.controller.FeedSummaryController
import org.nekomanga.presentation.screens.feed.controller.FeedSummaryControllerImpl
import org.nekomanga.presentation.screens.feed.controller.FeedUpdatesController
import org.nekomanga.presentation.screens.feed.controller.FeedUpdatesControllerImpl
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Coordinates feed screen state across downloads, updates, history, and summary domains. */
class FeedViewModel
@Suppress("LongParameterList")
@JvmOverloads
constructor(
    private val updateLibraryUseCase: UpdateLibraryUseCase = Injekt.get(),
    private val validateChapterDownloadUseCase: ValidateChapterDownloadUseCase = Injekt.get(),
    val preferences: PreferencesHelper = Injekt.get(),
    val libraryPreferences: LibraryPreferences = Injekt.get(),
    val securityPreferences: SecurityPreferences = Injekt.get(),
    val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    downloadsController: FeedDownloadsController? = null,
    updatesController: FeedUpdatesController? = null,
    historyController: FeedHistoryController? = null,
    summaryController: FeedSummaryController? = null,
) : ViewModel() {

    private val _uiEvents = Channel<UiText>(Channel.BUFFERED)
    val uiEvents: Flow<UiText> = _uiEvents.receiveAsFlow()

    private val initialFeedScreenState =
        FeedScreenState(
            feedScreenType = preferences.feedViewType().get(),
            outlineCovers = libraryPreferences.outlineOnCovers().get(),
            dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
            outlineCards = preferences.feedViewOutlineCards().get(),
            incognitoMode = securityPreferences.incognitoMode().get(),
            groupUpdateChapters = preferences.groupChaptersUpdates().get(),
            downloadOnlyOnUnmetered = preferences.downloadOnlyOverUnmetered().get(),
            swipeRefreshEnabled = preferences.swipeRefreshFeedScreen().get(),
        )

    private val _baseFeedScreenState = MutableStateFlow(initialFeedScreenState)

    private var searchJob: Job? = null

    private val summaryController: FeedSummaryController =
        summaryController
            ?: FeedSummaryControllerImpl(
                scope = viewModelScope,
            )

    private val updatesController: FeedUpdatesController =
        updatesController
            ?: FeedUpdatesControllerImpl(
                scope = viewModelScope,
                onRefreshSearch = ::refreshSearch,
                onUpdateChapterOnFeed = ::updateChapterOnFeed,
                onRefreshSummaryIfHasChapter = { chapterId ->
                    if (this.summaryController.hasChapter(chapterId)) {
                        this.summaryController.loadSummaryPage()
                    }
                },
                preferences = preferences,
            )

    private val historyController: FeedHistoryController =
        historyController
            ?: FeedHistoryControllerImpl(
                scope = viewModelScope,
                onRefreshSearch = ::refreshSearch,
                onRefreshSummary = this.summaryController::loadSummaryPage,
                onRemoveFromSummaryContinueReading =
                    this.summaryController::removeContinueReadingManga,
                preferences = preferences,
            )

    private val downloadsController: FeedDownloadsController =
        downloadsController
            ?: FeedDownloadsControllerImpl(
                scope = viewModelScope,
                onDownloadChanged = ::updateDownloadOnFeed,
                emitUiEvent = { _uiEvents.send(it) },
                preferences = preferences,
                validateChapterDownloadUseCase = validateChapterDownloadUseCase,
            )

    val feedScreenState: StateFlow<FeedScreenState> =
        combine(_baseFeedScreenState, this.downloadsController.state) { base, downloads ->
                base.copy(
                    showingDownloads = downloads.showingDownloads,
                    downloadScreenUiModel = downloads.downloadScreenUiModel,
                    downloaderStatus = downloads.downloaderStatus,
                    downloadOnlyOnUnmetered = downloads.downloadOnlyOnUnmetered,
                )
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, initialFeedScreenState)

    val updatesScreenPagingState: StateFlow<UpdatesScreenPagingState> = this.updatesController.state

    val historyScreenPagingState: StateFlow<HistoryScreenPagingState> = this.historyController.state

    val summaryScreenPagingState: StateFlow<SummaryScreenPagingState> = this.summaryController.state

    override fun onCleared() {
        saveItems()
        super.onCleared()
    }

    fun saveItems() {
        updatesController.saveCache()
        historyController.saveCache()
        summaryController.saveCache()
    }

    init {
        populateItems()

        LibraryUpdateJob.updateFlow
            .onEach(::onUpdateManga)
            .filter { it != null && it != LibraryUpdateJob.STARTING_UPDATE_SOURCE }
            // One refresh covers all manga that were updated while the last refresh was running.
            .conflate()
            .onEach {
                withIOContext {
                    this@FeedViewModel.updatesController.reloadUpdatesPages()
                    if (_baseFeedScreenState.value.feedScreenType == FeedScreenType.Summary) {
                        this@FeedViewModel.summaryController.reloadSummary()
                    }
                }
            }
            .launchIn(viewModelScope)

        if (_baseFeedScreenState.value.firstLoad) {
            _baseFeedScreenState.update { state -> state.copy(firstLoad = false) }
            viewModelScope.launchIO {
                val hasExistingItems =
                    when (_baseFeedScreenState.value.feedScreenType) {
                        FeedScreenType.Summary -> true
                        FeedScreenType.History ->
                            this@FeedViewModel.historyController.state.value.historyFeedMangaList
                                .isNotEmpty()
                        FeedScreenType.Updates ->
                            this@FeedViewModel.updatesController.state.value.updatesFeedMangaList
                                .isNotEmpty()
                    }
                if (!hasExistingItems) {
                    loadNextPage()
                }
            }
        }

        preferences.useVividColorHeaders().changes().observeAndUpdate(viewModelScope) { enabled ->
            _baseFeedScreenState.update { it.copy(useVividColorHeaders = enabled) }
        }

        securityPreferences.incognitoMode().changes().observeAndUpdate(viewModelScope) { incognito
            ->
            _baseFeedScreenState.update { state -> state.copy(incognitoMode = incognito) }
        }

        preferences.feedViewOutlineCards().changes().observeAndUpdate(viewModelScope) {
            _baseFeedScreenState.update { state -> state.copy(outlineCards = it) }
        }

        libraryPreferences.outlineOnCovers().changes().observeAndUpdate(viewModelScope) {
            _baseFeedScreenState.update { state -> state.copy(outlineCovers = it) }
        }

        preferences.groupChaptersUpdates().changes().observeAndUpdate(viewModelScope) {
            _baseFeedScreenState.update { state -> state.copy(groupUpdateChapters = it) }
        }

        preferences.feedViewType().changes().drop(1).observeAndUpdate(viewModelScope) { type ->
            when (type) {
                FeedScreenType.Summary -> Unit
                FeedScreenType.History -> this.historyController.clearSearch()
                FeedScreenType.Updates -> this.updatesController.clearSearch()
            }

            _baseFeedScreenState.update { state -> state.copy(feedScreenType = type) }
            when (type) {
                FeedScreenType.Summary -> this.summaryController.loadSummaryPage()
                FeedScreenType.History -> {
                    if (this.historyController.state.value.historyFeedMangaList.isEmpty()) {
                        this.historyController.resetAndLoadNextPage()
                    } else {
                        this.historyController.refreshHistoryFeed()
                    }
                }
                FeedScreenType.Updates -> {
                    if (this.updatesController.state.value.updatesFeedMangaList.isEmpty()) {
                        this.updatesController.resetAndLoadNextPage()
                    } else {
                        this.updatesController.refreshUpdatesFeed()
                    }
                }
            }
        }

        preferences.swipeRefreshFeedScreen().changes().observeAndUpdate(viewModelScope) {
            _baseFeedScreenState.update { state -> state.copy(swipeRefreshEnabled = it) }
        }
    }

    fun loadNextPage() {
        when (_baseFeedScreenState.value.feedScreenType) {
            FeedScreenType.Summary -> summaryController.loadSummaryPage()
            FeedScreenType.History -> historyController.loadNextPage()
            FeedScreenType.Updates -> updatesController.loadNextPage()
        }
    }

    fun switchViewType(feedScreenType: FeedScreenType) {
        viewModelScope.launchIO { preferences.feedViewType().set(feedScreenType) }
    }

    fun toggleSwipeRefresh() {
        viewModelScope.launchIO { preferences.swipeRefreshFeedScreen().toggle() }
    }

    fun toggleChapterRead(chapterItem: ChapterItem) {
        updatesController.toggleChapterRead(chapterItem)
    }

    fun togglerGroupUpdateChapters() {
        updatesController.togglerGroupUpdateChapters()
    }

    fun toggleGroupHistoryType(historyGrouping: FeedHistoryGroup) {
        historyController.toggleGroupHistoryType(historyGrouping)
    }

    fun toggleOutlineCards() {
        viewModelScope.launchIO { preferences.feedViewOutlineCards().toggle() }
    }

    fun toggleOutlineCovers() {
        viewModelScope.launchIO { libraryPreferences.outlineOnCovers().toggle() }
    }

    fun toggleShowingDownloads() {
        downloadsController.toggleShowingDownloads()
    }

    fun toggleDownloader() {
        downloadsController.toggleDownloader()
    }

    fun clearDownloadQueue() {
        downloadsController.clearDownloadQueue()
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
        updatesController.toggleUploadsSortOrder()
    }

    fun deleteAllHistoryForAllManga() {
        historyController.deleteAllHistoryForAllManga()
    }

    fun deleteAllHistory(feedManga: FeedManga) {
        historyController.deleteAllHistory(feedManga)
    }

    fun deleteHistory(feedManga: FeedManga, simpleChapter: SimpleChapter) {
        historyController.deleteHistory(feedManga, simpleChapter)
    }

    fun loadSummaryPage() {
        summaryController.loadSummaryPage()
    }

    fun search(searchQuery: String?) {
        searchJob?.cancel()
        searchJob = viewModelScope.launchIO {
            if (searchQuery.isNullOrBlank()) {
                when (_baseFeedScreenState.value.feedScreenType) {
                    FeedScreenType.Summary -> Unit
                    FeedScreenType.History -> historyController.clearSearch()
                    FeedScreenType.Updates -> updatesController.clearSearch()
                }
            } else {
                when (_baseFeedScreenState.value.feedScreenType) {
                    FeedScreenType.Summary -> Unit
                    FeedScreenType.History -> historyController.search(searchQuery)
                    FeedScreenType.Updates -> updatesController.search(searchQuery)
                }
            }
        }
    }

    /** Runs the search of the open list again. */
    private fun refreshSearch() {
        // A search that is still running is newer than the one on screen.
        if (searchJob?.isActive == true) return
        when (_baseFeedScreenState.value.feedScreenType) {
            FeedScreenType.Summary -> Unit
            FeedScreenType.History -> search(historyController.state.value.searchQuery)
            FeedScreenType.Updates -> search(updatesController.state.value.searchQuery)
        }
    }

    fun downloadChapter(
        chapterItem: ChapterItem,
        feedManga: FeedManga,
        downloadAction: DownloadAction,
    ) {
        downloadsController.downloadChapter(chapterItem, feedManga, downloadAction)
    }

    fun onDownloadRowAction(action: DownloadRowAction) {
        downloadsController.onDownloadRowAction(action)
    }

    fun cancelDownloadSource(sourceName: String) {
        downloadsController.cancelDownloadSource(sourceName)
    }

    fun toggleDownloadOnUnmetered() {
        downloadsController.toggleDownloadOnUnmetered()
    }

    private fun onUpdateManga(mangaId: Long?) {
        when (mangaId) {
            null -> _baseFeedScreenState.update { it.copy(isRefreshing = false) }
            LibraryUpdateJob.STARTING_UPDATE_SOURCE ->
                _baseFeedScreenState.update { it.copy(isRefreshing = true) }
            else -> Unit
        }
    }

    fun updateMangaForChanges() {
        if (!_baseFeedScreenState.value.firstLoad) {
            viewModelScope.launchIO {
                delay(500L)
                refreshSearch()
                when (_baseFeedScreenState.value.feedScreenType) {
                    FeedScreenType.Summary -> summaryController.loadSummaryPage()
                    FeedScreenType.History -> historyController.refreshHistoryFeed()
                    FeedScreenType.Updates -> updatesController.refreshUpdatesFeed()
                }
            }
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
        historyController.updateChapter(chapterId, change)
        updatesController.updateChapter(chapterId, change)
        summaryController.updateChapter(chapterId, change)
    }

    fun populateItems() {
        updatesController.restoreCache()
        historyController.restoreCache()
        summaryController.restoreCache()
        summaryController.loadSummaryPage()
    }

    companion object {
        fun onLowMemory() {
            FeedUpdatesControllerImpl.clearCache()
            FeedHistoryControllerImpl.clearCache()
            FeedSummaryControllerImpl.clearCache()
        }

        const val HISTORY_ENDLESS_LIMIT = 15
        const val UPDATES_ENDLESS_LIMIT = 200
    }
}

internal fun FeedManga.hasChapter(chapterId: Long): Boolean = chapters.any {
    it.chapter.id == chapterId
}

/** Changes the chapter in every entry that has it. A manga can have more than one entry. */
internal fun List<FeedManga>.updateChapter(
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
