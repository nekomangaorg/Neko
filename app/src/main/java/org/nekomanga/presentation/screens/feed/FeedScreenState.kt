package org.nekomanga.presentation.screens.feed

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.domain.feed.FeedItem
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.download.DownloadScreenUiModel

@Immutable
data class FeedScreenState(
    val firstLoad: Boolean = true,
    val isRefreshing: Boolean = false,
    val feedScreenType: FeedScreenType = FeedScreenType.Updates,
    val showingDownloads: Boolean = false,
    val outlineCovers: Boolean,
    val dynamicCovers: Boolean,
    val outlineCards: Boolean,
    val groupUpdateChapters: Boolean = false,
    val incognitoMode: Boolean = false,
    val useVividColorHeaders: Boolean = true,
    val swipeRefreshEnabled: Boolean = true,
    val downloadScreenUiModel: DownloadScreenUiModel = DownloadScreenUiModel(),
    val downloaderStatus: DownloaderStatus = DownloaderStatus.Paused,
    val downloadOnlyOnUnmetered: Boolean,
)

@Immutable
data class HistoryScreenPagingState(
    val offset: Int = 0,
    val hasMoreResults: Boolean = true,
    val pageLoading: Boolean = false,
    val historyGrouping: FeedHistoryGroup,
    val historyFeedMangaList: List<FeedManga> = listOf(),
    val searchHistoryFeedMangaList: List<FeedManga> = listOf(),
    val searchQuery: String = "",
) {
    /** The results while a search is active, also when there are none. */
    val shownFeedMangaList: List<FeedManga>
        get() = if (searchQuery.isBlank()) historyFeedMangaList else searchHistoryFeedMangaList

    val shownHasMoreResults: Boolean
        get() = searchQuery.isBlank() && hasMoreResults
}

@Immutable
data class UpdatesScreenPagingState(
    val offset: Int = 0,
    val hasMoreResults: Boolean = true,
    val pageLoading: Boolean = false,
    val updatesSortedByFetch: Boolean,
    val updatesFeedMangaList: List<FeedManga> = listOf(),
    val searchUpdatesFeedMangaList: List<FeedManga> = listOf(),
    val searchQuery: String = "",
) {
    /** The results while a search is active, also when there are none. */
    val shownFeedMangaList: List<FeedManga>
        get() = if (searchQuery.isBlank()) updatesFeedMangaList else searchUpdatesFeedMangaList

    val shownHasMoreResults: Boolean
        get() = searchQuery.isBlank() && hasMoreResults
}

@Immutable
data class SummaryScreenPagingState(
    val updatingUpdates: Boolean = true,
    val updatesFeedMangaList: List<FeedManga> = listOf(),
    val updatingContinueReading: Boolean = true,
    val continueReadingList: List<FeedManga> = listOf(),
    val updatingNewlyAdded: Boolean = true,
    val newlyAddedFeedMangaList: List<FeedManga> = listOf(),
)

enum class FeedScreenType {
    Summary,
    History,
    Updates,
}

enum class DownloaderStatus {
    Running,
    Paused,
    NetworkPaused,
}

@Immutable
data class FeedSettingActions(
    val groupHistoryClick: (FeedHistoryGroup) -> Unit,
    val clearHistoryClick: () -> Unit,
    val switchUploadsSortOrder: () -> Unit,
    val outlineCoversClick: () -> Unit,
    val outlineCardsClick: () -> Unit,
    val clearDownloadQueueClick: () -> Unit,
    val toggleDownloadOnUnmetered: () -> Unit,
    val toggleGroupUpdateChapters: () -> Unit,
    val toggleSwipeRefresh: () -> Unit,
)

@Immutable
data class FeedScreenActions(
    val mangaClick: (Long) -> Unit,
    val chapterClick: (Long, Long) -> Unit,
    val chapterSwipe: (ChapterItem) -> Unit,
    val switchViewType: (FeedScreenType) -> Unit,
    val toggleShowingDownloads: () -> Unit,
    val deleteHistoryClick: (FeedManga, SimpleChapter) -> Unit,
    val deleteAllHistoryClick: (FeedManga) -> Unit,
    val search: (String?) -> Unit,
    val downloadClick: (ChapterItem, FeedManga, MangaConstants.DownloadAction) -> Unit,
    val updateLibrary: (Boolean) -> Unit,
    val removedMangaClick: () -> Unit = {},
    val removedChapterClick: () -> Unit = {},
)

@Immutable
data class DownloadScreenActions(
    val onRowAction: (DownloadRowAction) -> Unit,
    val clearSourceClick: (String) -> Unit,
    val fabClick: () -> Unit,
)

enum class MoveDownloadDirection {
    Top,
    Bottom,
}

@Immutable
data class FeedManga(
    val mangaTitle: String,
    val date: Long,
    val mangaId: Long,
    val artwork: Artwork,
    val chapters: List<ChapterItem>,
    val lastReadChapter: String = "",
    val mangaUrl: String = "",
    val isMangaRemoved: Boolean = false,
)

fun FeedItem.toFeedManga(): FeedManga =
    FeedManga(
        mangaTitle = mangaTitle,
        date = date,
        mangaId = mangaId,
        artwork = artwork,
        chapters = chapters,
        lastReadChapter = lastReadChapter,
        mangaUrl = mangaUrl,
        isMangaRemoved = isMangaRemoved,
    )

fun List<FeedItem>.toFeedMangaList(): List<FeedManga> = map { it.toFeedManga() }

fun FeedManga.toFeedItem(): FeedItem =
    FeedItem(
        mangaId = mangaId,
        mangaTitle = mangaTitle,
        date = date,
        artwork = artwork,
        chapters = chapters,
        lastReadChapter = lastReadChapter,
        mangaUrl = mangaUrl,
        isMangaRemoved = isMangaRemoved,
    )
