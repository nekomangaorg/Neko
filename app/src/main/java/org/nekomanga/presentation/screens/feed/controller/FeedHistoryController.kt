package org.nekomanga.presentation.screens.feed.controller

import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.HistoryScreenPagingState

/** Manages history feed paging, search, grouping, and history removal actions. */
@Suppress("TooManyFunctions")
interface FeedHistoryController {
    val state: StateFlow<HistoryScreenPagingState>

    /** Loads the next page of history. */
    fun loadNextPage()

    /** Resets the history paginator offset to zero and loads the first page. */
    fun resetAndLoadNextPage()

    /** Cancels any active history refresh and reloads all currently loaded pages. */
    fun refreshHistoryFeed()

    /** Empties the history list and loads the first page. */
    fun restartHistoryFeed()

    /** Reads all loaded pages of history again, or the first page when none is loaded. */
    suspend fun reloadHistoryPages()

    /** Searches history for [searchQuery] and updates the search results state. */
    suspend fun search(searchQuery: String)

    /** Clears the active history search query and search results. */
    fun clearSearch()

    /** Deletes history for [simpleChapter] and marks it unread when still available. */
    fun deleteHistory(feedManga: FeedManga, simpleChapter: SimpleChapter)

    /** Deletes all history entries for [feedManga]. */
    fun deleteAllHistory(feedManga: FeedManga)

    /** Deletes all history entries across all manga and resets history state. */
    fun deleteAllHistoryForAllManga()

    /** Sets the history grouping mode to [historyGrouping]. */
    fun toggleGroupHistoryType(historyGrouping: FeedHistoryGroup)

    /** Applies [change] to every occurrence of [chapterId] in history and search lists. */
    fun updateChapter(chapterId: Long, change: (ChapterItem) -> ChapterItem)

    /** Saves the current history list and offset into the in-memory cache. */
    fun saveCache()

    /** Restores cached history items and offset if present and triggers a background refresh. */
    fun restoreCache()
}
