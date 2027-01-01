package org.nekomanga.presentation.screens.feed.controller

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import com.github.michaelbull.result.getOrElse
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
import org.nekomanga.core.preferences.toggle
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.feed.FeedPage
import org.nekomanga.domain.network.ResultError
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.presentation.screens.feed.UpdatesScreenPagingState
import org.nekomanga.presentation.screens.feed.toFeedMangaList
import org.nekomanga.presentation.screens.feed.updateChapter
import org.nekomanga.util.paging.DefaultPaginator
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [FeedUpdatesController] scoped to the feed screen. */
@Suppress("TooManyFunctions")
class FeedUpdatesControllerImpl(
    private val scope: CoroutineScope,
    private val onRefreshSearch: () -> Unit,
    private val onUpdateChapterOnFeed:
        (chapterId: Long, change: (ChapterItem) -> ChapterItem) -> Unit,
    private val onRefreshSummaryIfHasChapter: (chapterId: Long) -> Unit,
    private val preferences: PreferencesHelper = Injekt.get(),
    private val feedRepository: FeedRepository = Injekt.get(),
) : FeedUpdatesController {

    private val _state =
        MutableStateFlow(
            UpdatesScreenPagingState(updatesSortedByFetch = preferences.sortFetchedTime().get()),
        )
    override val state: StateFlow<UpdatesScreenPagingState> = _state.asStateFlow()

    private var refreshUpdatesJob: Job? = null

    /**
     * Only one load of a list runs at a time. Two at once can lose a page or bring back old
     * entries.
     */
    private val updatesMutex = Mutex()

    private val updatesPaginator =
        DefaultPaginator(
            initialKey = _state.value.offset,
            onLoadUpdated = { _state.update { state -> state.copy(pageLoading = it) } },
            onRequest = {
                val currentState = _state.value
                readUpdates(currentState.offset, currentState.updatesSortedByFetch).map { page ->
                    Pair(page.hasNextPage, listOf(page))
                }
            },
            getNextKey = { pages -> pages.first().nextOffset },
            onError = { _state.update { state -> state.copy(pageLoading = false) } },
            onSuccess = { hasNextPage, pages, newKey ->
                val items = pages.first().items
                _state.update { state ->
                    state.copy(
                        offset = newKey,
                        pageLoading = false,
                        hasMoreResults = hasNextPage,
                        // Empty the list before adding the first page in case it was loaded from
                        // cache.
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

    init {
        preferences.sortFetchedTime().changes().drop(1).observeAndUpdate(scope) { sortedByFetch ->
            _state.update { state -> state.copy(updatesSortedByFetch = sortedByFetch) }
            restartUpdatesFeed()
            onRefreshSearch()
        }
    }

    override fun loadNextPage() {
        scope.launchIO { updatesMutex.withLock { updatesPaginator.loadNextItems() } }
    }

    override fun resetAndLoadNextPage() {
        scope.launchIO {
            updatesMutex.withLock {
                _state.update { state -> state.copy(offset = 0) }
                updatesPaginator.reset()
                updatesPaginator.loadNextItems()
            }
        }
    }

    override fun refreshUpdatesFeed() {
        refreshUpdatesJob?.cancel()
        refreshUpdatesJob = scope.launchIO { reloadUpdatesPages() }
    }

    override fun restartUpdatesFeed() {
        scope.launchIO {
            updatesMutex.withLock {
                _state.update { state ->
                    state.copy(offset = 0, updatesFeedMangaList = listOf())
                }
                updatesPaginator.reset()
                updatesPaginator.loadNextItems()
            }
        }
    }

    override suspend fun reloadUpdatesPages() {
        updatesMutex.withLock {
            val currentState = _state.value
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
                _state.update { state ->
                    state.copy(
                        updatesFeedMangaList = mutableFeedManga.toList(),
                        hasMoreResults = lastHasNextPage,
                        offset = offset,
                    )
                }
            }
        }
    }

    override suspend fun search(searchQuery: String) {
        readUpdates(
                offset = 0,
                sortedByFetch = _state.value.updatesSortedByFetch,
                searchQuery = searchQuery,
                limit = 100,
            )
            .onOk { page ->
                _state.update {
                    it.copy(
                        searchQuery = searchQuery,
                        searchUpdatesFeedMangaList = page.items,
                    )
                }
            }
    }

    override fun clearSearch() {
        _state.update { state ->
            state.copy(
                searchUpdatesFeedMangaList = listOf(),
                searchQuery = "",
            )
        }
    }

    override fun toggleChapterRead(chapterItem: ChapterItem) {
        scope.launchIO {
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

    override fun togglerGroupUpdateChapters() {
        scope.launchIO { preferences.groupChaptersUpdates().toggle() }
    }

    override fun toggleUploadsSortOrder() {
        scope.launchIO { preferences.sortFetchedTime().toggle() }
    }

    override fun updateChapter(chapterId: Long, change: (ChapterItem) -> ChapterItem) {
        _state.update {
            it.copy(
                updatesFeedMangaList = it.updatesFeedMangaList.updateChapter(chapterId, change),
                searchUpdatesFeedMangaList =
                    it.searchUpdatesFeedMangaList.updateChapter(chapterId, change),
            )
        }
    }

    override fun saveCache() {
        lastUpdatesFeedMangaList = _state.value.updatesFeedMangaList
        lastUpdatesOffset = _state.value.offset
    }

    override fun restoreCache() {
        val cachedUpdates = lastUpdatesFeedMangaList
        val cachedUpdatesOffset = lastUpdatesOffset

        lastUpdatesFeedMangaList = null
        lastUpdatesOffset = null

        // An empty list is not restored. Its tab loads the first page when it opens.
        if (!cachedUpdates.isNullOrEmpty()) {
            _state.update {
                it.copy(
                    updatesFeedMangaList = cachedUpdates,
                    offset = cachedUpdatesOffset ?: it.offset,
                )
            }
            refreshUpdatesFeed()
        }
    }

    private fun updateReadOnFeed(chapterItem: ChapterItem) {
        val chapter = chapterItem.chapter
        onUpdateChapterOnFeed(chapter.id) {
            // Only the history knows when the chapter was read, and it needs that for its dates.
            it.copy(chapter = chapter.copy(lastRead = it.chapter.lastRead))
        }
        onRefreshSummaryIfHasChapter(chapter.id)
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
        limit: Int = FeedViewModel.UPDATES_ENDLESS_LIMIT,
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

    /** Chapters of Updates, and the offset of the chapters after them. */
    private class UpdatesPage(
        val items: List<FeedManga>,
        val hasNextPage: Boolean,
        val nextOffset: Int,
    )

    companion object {
        private var lastUpdatesFeedMangaList: List<FeedManga>? = null
        private var lastUpdatesOffset: Int? = null

        /** Clears the in-memory updates cache under low-memory pressure. */
        fun clearCache() {
            lastUpdatesFeedMangaList = null
            lastUpdatesOffset = null
        }
    }
}
