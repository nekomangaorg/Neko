package org.nekomanga.presentation.screens.feed.controller

import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.presentation.screens.feed.UpdatesScreenPagingState

/** Manages updates feed paging, search, sorting, grouping, and chapter read toggles. */
@Suppress("TooManyFunctions")
interface FeedUpdatesController {
    val state: StateFlow<UpdatesScreenPagingState>

    /** Loads the next page of updates. */
    fun loadNextPage()

    /** Resets the updates paginator offset to zero and loads the first page. */
    fun resetAndLoadNextPage()

    /** Cancels any active updates refresh and reloads all currently loaded pages. */
    fun refreshUpdatesFeed()

    /** Empties the updates list and loads the first page. */
    fun restartUpdatesFeed()

    /** Reads all loaded pages of updates again, or the first page when none is loaded. */
    suspend fun reloadUpdatesPages()

    /** Searches updates for [searchQuery] and updates the search results state. */
    suspend fun search(searchQuery: String)

    /** Clears the active updates search query and search results. */
    fun clearSearch()

    /** Toggles the read state of [chapterItem] and removes it if configured. */
    fun toggleChapterRead(chapterItem: ChapterItem)

    /** Toggles whether chapters are grouped in the updates feed. */
    fun togglerGroupUpdateChapters()

    /** Toggles whether updates are sorted by fetch time or upload time. */
    fun toggleUploadsSortOrder()

    /** Applies [change] to every occurrence of [chapterId] in updates and search lists. */
    fun updateChapter(chapterId: Long, change: (ChapterItem) -> ChapterItem)

    /** Saves the current updates list and offset into the in-memory cache. */
    fun saveCache()

    /** Restores cached updates items and offset if present and triggers a background refresh. */
    fun restoreCache()
}
