package org.nekomanga.presentation.screens.feed.controller

import com.github.michaelbull.result.map
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.presentation.screens.feed.HistoryScreenPagingState
import org.nekomanga.presentation.screens.feed.toFeedMangaList
import org.nekomanga.presentation.screens.feed.updateChapter
import org.nekomanga.util.paging.DefaultPaginator
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [FeedHistoryController] scoped to the feed screen. */
@Suppress("TooManyFunctions")
class FeedHistoryControllerImpl(
    private val scope: CoroutineScope,
    private val onRefreshSearch: () -> Unit,
    private val onRefreshSummary: () -> Unit,
    private val onRemoveFromSummaryContinueReading: (mangaId: Long) -> Unit,
    private val preferences: PreferencesHelper = Injekt.get(),
    private val feedRepository: FeedRepository = Injekt.get(),
) : FeedHistoryController {

    private val _state =
        MutableStateFlow(
            HistoryScreenPagingState(historyGrouping = preferences.historyChapterGrouping().get()),
        )
    override val state: StateFlow<HistoryScreenPagingState> = _state.asStateFlow()

    private var refreshHistoryJob: Job? = null

    /**
     * Only one load of a list runs at a time. Two at once can lose a page or bring back old
     * entries.
     */
    private val historyMutex = Mutex()

    private val historyPaginator =
        DefaultPaginator(
            initialKey = _state.value.offset,
            onLoadUpdated = { _state.update { state -> state.copy(pageLoading = it) } },
            onRequest = {
                val offset = _state.value.offset
                val isSeriesGrouping =
                    offset > 0 && _state.value.historyGrouping == FeedHistoryGroup.Series
                val seenIds =
                    if (isSeriesGrouping) {
                        _state.value.historyFeedMangaList.map { it.mangaId }.toSet()
                    } else {
                        emptySet()
                    }
                val seenUrls =
                    if (isSeriesGrouping) {
                        _state.value.historyFeedMangaList
                            .mapNotNull { it.mangaUrl.takeIf { url -> url.isNotBlank() } }
                            .toSet()
                    } else {
                        emptySet()
                    }
                feedRepository
                    .getHistoryPage(
                        offset = offset,
                        limit = FeedViewModel.HISTORY_ENDLESS_LIMIT,
                        group = _state.value.historyGrouping,
                        seenMangaIds = seenIds,
                        seenMangaUrls = seenUrls,
                    )
                    .map { page -> Pair(page.hasNextPage, page.items.toFeedMangaList()) }
            },
            getNextKey = { _state.value.offset + FeedViewModel.HISTORY_ENDLESS_LIMIT },
            onError = { _state.update { state -> state.copy(pageLoading = false) } },
            onSuccess = { hasNextPage, items, newKey ->
                _state.update { state ->
                    state.copy(
                        offset = newKey,
                        pageLoading = false,
                        hasMoreResults = hasNextPage,
                        // Empty the list before adding the first page in case it was loaded from
                        // cache.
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

    init {
        preferences.historyChapterGrouping().changes().drop(1).observeAndUpdate(scope) { grouping ->
            _state.update { state -> state.copy(historyGrouping = grouping) }
            restartHistoryFeed()
            onRefreshSearch()
        }
    }

    override fun loadNextPage() {
        scope.launchIO { historyMutex.withLock { historyPaginator.loadNextItems() } }
    }

    override fun resetAndLoadNextPage() {
        scope.launchIO {
            historyMutex.withLock {
                _state.update { state -> state.copy(offset = 0) }
                historyPaginator.reset()
                historyPaginator.loadNextItems()
            }
        }
    }

    override fun refreshHistoryFeed() {
        refreshHistoryJob?.cancel()
        refreshHistoryJob = scope.launchIO { reloadHistoryPages() }
    }

    override fun restartHistoryFeed() {
        scope.launchIO {
            historyMutex.withLock {
                _state.update { state ->
                    state.copy(offset = 0, historyFeedMangaList = listOf())
                }
                historyPaginator.reset()
                historyPaginator.loadNextItems()
            }
        }
    }

    override suspend fun reloadHistoryPages() {
        historyMutex.withLock {
            val currentState = _state.value
            val mutableFeedManga = mutableListOf<FeedManga>()
            val limit = FeedViewModel.HISTORY_ENDLESS_LIMIT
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
                _state.update { state ->
                    state.copy(
                        historyFeedMangaList = mutableFeedManga.toList(),
                        hasMoreResults = lastHasNextPage,
                        offset = targetOffset,
                    )
                }
            }
        }
    }

    override suspend fun search(searchQuery: String) {
        feedRepository
            .getHistoryPage(
                searchQuery,
                offset = 0,
                limit = 100,
                _state.value.historyGrouping,
            )
            .onOk { page ->
                _state.update {
                    it.copy(
                        searchQuery = searchQuery,
                        searchHistoryFeedMangaList = page.items.toFeedMangaList(),
                    )
                }
            }
    }

    override fun clearSearch() {
        _state.update { state ->
            state.copy(
                searchHistoryFeedMangaList = listOf(),
                searchQuery = "",
            )
        }
    }

    override fun deleteHistory(feedManga: FeedManga, simpleChapter: SimpleChapter) {
        scope.launchIO {
            if (!simpleChapter.isRemoved) {
                feedRepository.markChapter(
                    simpleChapter.toChapterItem(),
                    ChapterMarkActions.Unread(),
                )
            }

            feedRepository.deleteHistoryForChapter(simpleChapter.url)

            onRemoveFromSummaryContinueReading(feedManga.mangaId)
            onHistoryRemoved { entry ->
                entry
                    .copy(chapters = entry.chapters.filter { it.chapter.url != simpleChapter.url })
                    .takeIf { it.chapters.isNotEmpty() }
            }
        }
    }

    override fun deleteAllHistory(feedManga: FeedManga) {
        scope.launchIO {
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

    override fun deleteAllHistoryForAllManga() {
        refreshHistoryJob?.cancel()
        scope.launchIO {
            historyMutex.withLock {
                _state.update {
                    it.copy(
                        offset = 0,
                        historyFeedMangaList = listOf(),
                        searchHistoryFeedMangaList = listOf(),
                        searchQuery = "",
                    )
                }
                feedRepository.deleteAllHistory()
                historyPaginator.reset()
                historyPaginator.loadNextItems()
            }
            onRefreshSummary()
        }
    }

    override fun toggleGroupHistoryType(historyGrouping: FeedHistoryGroup) {
        scope.launchIO { preferences.historyChapterGrouping().set(historyGrouping) }
    }

    override fun updateChapter(chapterId: Long, change: (ChapterItem) -> ChapterItem) {
        _state.update {
            it.copy(
                historyFeedMangaList = it.historyFeedMangaList.updateChapter(chapterId, change),
                searchHistoryFeedMangaList =
                    it.searchHistoryFeedMangaList.updateChapter(chapterId, change),
            )
        }
    }

    override fun saveCache() {
        lastHistoryFeedMangaList = _state.value.historyFeedMangaList
        lastHistoryOffset = _state.value.offset
    }

    override fun restoreCache() {
        val cachedHistory = lastHistoryFeedMangaList
        val cachedHistoryOffset = lastHistoryOffset

        lastHistoryFeedMangaList = null
        lastHistoryOffset = null

        // An empty list is not restored. Its tab loads the first page when it opens.
        if (!cachedHistory.isNullOrEmpty()) {
            _state.update {
                it.copy(
                    historyFeedMangaList = cachedHistory,
                    offset = cachedHistoryOffset ?: it.offset,
                )
            }
            refreshHistoryFeed()
        }
    }

    /**
     * Shows the removal at once with [withoutRemoved], which returns null for an entry that is
     * gone. The refresh is needed as well: the next page starts earlier now, and a series can move
     * down.
     */
    private fun onHistoryRemoved(withoutRemoved: (FeedManga) -> FeedManga?) {
        _state.update {
            it.copy(
                historyFeedMangaList = it.historyFeedMangaList.mapNotNull(withoutRemoved),
                searchHistoryFeedMangaList =
                    it.searchHistoryFeedMangaList.mapNotNull(withoutRemoved),
            )
        }
        refreshHistoryFeed()
        onRefreshSearch()
        onRefreshSummary()
    }

    companion object {
        private var lastHistoryFeedMangaList: List<FeedManga>? = null
        private var lastHistoryOffset: Int? = null

        /** Clears the in-memory history cache under low-memory pressure. */
        fun clearCache() {
            lastHistoryFeedMangaList = null
            lastHistoryOffset = null
        }
    }
}
