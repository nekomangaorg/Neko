package org.nekomanga.presentation.screens.feed.controller

import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.presentation.screens.feed.SummaryScreenPagingState

/** Manages summary feed loading, chapter updates, and in-memory summary caching. */
interface FeedSummaryController {
    val state: StateFlow<SummaryScreenPagingState>

    /** Loads all summary lists asynchronously. */
    fun loadSummaryPage()

    /** Reads the lists of the summary again so each one updates as soon as it arrives. */
    suspend fun reloadSummary()

    /** Removes [mangaId] from the continue reading list immediately. */
    fun removeContinueReadingManga(mangaId: Long)

    /** Returns true when any summary list currently contains [chapterId]. */
    fun hasChapter(chapterId: Long): Boolean

    /** Applies [change] to every occurrence of [chapterId] across all summary lists. */
    fun updateChapter(chapterId: Long, change: (ChapterItem) -> ChapterItem)

    /** Saves the current summary lists into the in-memory cache. */
    fun saveCache()

    /** Restores cached summary lists if present. */
    fun restoreCache()
}
