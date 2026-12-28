package org.nekomanga.presentation.screens.feed.history

import android.text.format.DateUtils
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import java.util.Date
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.domain.feed.FeedHistoryGroup
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.EmptyScreen
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.FeedScreenActions
import org.nekomanga.presentation.theme.Size

@Composable
fun FeedHistoryPage(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    feedHistoryMangaList: List<FeedManga> = listOf(),
    outlineCovers: Boolean,
    dynamicCovers: Boolean,
    outlineCards: Boolean,
    hasMoreResults: Boolean,
    loadingResults: Boolean,
    feedScreenActions: FeedScreenActions,
    loadNextPage: () -> Unit,
    historyGrouping: FeedHistoryGroup,
) {
    if (feedHistoryMangaList.isEmpty()) {
        if (!loadingResults) {
            EmptyScreen(message = UiText.StringResource(R.string.no_results_found))
        }
        return
    }
    val scrollState = rememberLazyListState()

    // Optimize: Observe scroll state via snapshotFlow instead of attaching
    // LaunchedEffect to individual LazyColumn items. This avoids unnecessary
    // composition overhead and redundant pagination triggers.
    if (hasMoreResults && !loadingResults) {
        LaunchedEffect(scrollState) {
            snapshotFlow {
                val layoutInfo = scrollState.layoutInfo
                val totalItems = layoutInfo.totalItemsCount
                val lastVisibleItemIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisibleItemIndex >= (totalItems - 5)
            }
                .collect { isAtEnd ->
                    if (isAtEnd) {
                        loadNextPage()
                    }
                }
        }
    }

    val now = Date().time

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = scrollState,
        contentPadding = contentPadding,
    ) {
        var timeSpan = ""
        val seenKeys = HashMap<String, Int>()
        feedHistoryMangaList.forEach { feedManga ->
            val firstChapter = feedManga.chapters.firstOrNull()?.chapter
            val mangaKey = feedManga.mangaUrl.ifBlank { feedManga.mangaId.toString() }
            val baseKey =
                "$mangaKey-${firstChapter?.url.orEmpty()}-${firstChapter?.lastRead ?: feedManga.date}"
            val occurrence = (seenKeys[baseKey] ?: 0) + 1
            seenKeys[baseKey] = occurrence
            val itemKey = if (occurrence == 1) baseKey else "$baseKey-$occurrence"

            val dateString =
                getDateString(firstChapter?.lastRead ?: feedManga.date, now, historyGrouping)
            if (dateString.isNotEmpty() && timeSpan != dateString) {
                timeSpan = dateString

                // A date can come twice. An entry that loses its first chapter can get an older
                // date, and it keeps its place until the refresh.
                item(key = "header-$itemKey") {
                    Text(
                        text = dateString,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.fillMaxWidth().padding(Size.small),
                    )
                }
            } else {
                item(key = "gap-$itemKey") { Gap(Size.small) }
            }

            item(key = itemKey) {
                HistoryCard(
                    feedManga = feedManga,
                    outlineCover = outlineCovers,
                    dynamicCover = dynamicCovers,
                    outlineCard = outlineCards,
                    groupedBySeries = historyGrouping == FeedHistoryGroup.Series,
                    mangaClick = {
                        if (feedManga.isMangaRemoved) {
                            feedScreenActions.removedMangaClick()
                        } else {
                            feedScreenActions.mangaClick(feedManga.mangaId)
                        }
                    },
                    chapterClick = { simpleChapter ->
                        if (feedManga.isMangaRemoved) {
                            feedScreenActions.removedMangaClick()
                        } else if (simpleChapter.isRemoved) {
                            feedScreenActions.removedChapterClick()
                        } else {
                            feedScreenActions.chapterClick(feedManga.mangaId, simpleChapter.id)
                        }
                    },
                    deleteAllHistoryClick = { feedScreenActions.deleteAllHistoryClick(feedManga) },
                    deleteHistoryClick = { chp ->
                        feedScreenActions.deleteHistoryClick(feedManga, chp)
                    },
                )
                Gap(Size.tiny)
            }
        }
    }
}

private fun getDateString(
    date: Long,
    currentDate: Long,
    historyGroupType: FeedHistoryGroup = FeedHistoryGroup.Day,
): String {
    if (historyGroupType == FeedHistoryGroup.No || historyGroupType == FeedHistoryGroup.Series) {
        return ""
    }

    val dateType =
        if (historyGroupType == FeedHistoryGroup.Day) {
            DateUtils.DAY_IN_MILLIS
        } else {
            DateUtils.WEEK_IN_MILLIS
        }

    val dateString = DateUtils.getRelativeTimeSpanString(date, currentDate, dateType).toString()
    return if (dateString == "0 weeks ago") {
        "This week"
    } else {
        dateString
    }
}
