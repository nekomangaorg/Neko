package org.nekomanga.presentation.screens.feed.controller

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.download.DownloadScreenUiModel
import org.nekomanga.presentation.screens.feed.DownloaderStatus
import org.nekomanga.presentation.screens.feed.FeedManga

/** Holds download queue, status, and display preferences for the feed screen. */
@Immutable
data class FeedDownloadsState(
    val showingDownloads: Boolean = false,
    val downloadScreenUiModel: DownloadScreenUiModel = DownloadScreenUiModel(),
    val downloaderStatus: DownloaderStatus = DownloaderStatus.Paused,
    val downloadOnlyOnUnmetered: Boolean = false,
)

/** Manages download queue observation, download actions, and downloader controls for the feed. */
interface FeedDownloadsController {
    val state: StateFlow<FeedDownloadsState>

    /** Validates eligibility and queues, cancels, or removes a chapter download. */
    fun downloadChapter(
        chapterItem: ChapterItem,
        feedManga: FeedManga,
        downloadAction: DownloadAction,
    )

    /** Handles row actions in the download queue sheet such as delete, reorder, or cancel. */
    fun onDownloadRowAction(action: DownloadRowAction)

    /** Cancels all pending downloads belonging to [sourceName]. */
    fun cancelDownloadSource(sourceName: String)

    /** Clears all pending downloads from the download queue. */
    fun clearDownloadQueue()

    /** Pauses the downloader if it is running, or starts it if it is paused. */
    fun toggleDownloader()

    /** Toggles whether the download queue view is shown on the feed screen. */
    fun toggleShowingDownloads()

    /** Toggles the preference that restricts downloads to unmetered networks. */
    fun toggleDownloadOnUnmetered()
}
