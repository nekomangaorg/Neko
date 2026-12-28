package org.nekomanga.domain.display

import org.nekomanga.domain.DisplayResult
import org.nekomanga.domain.manga.DisplayManga

data class DisplayPageResult(
    val hasNextPage: Boolean = false,
    val displayResult: List<DisplayResult> = emptyList(),
    val displayManga: List<DisplayManga> = emptyList(),
)

sealed interface DisplayPageQuery {
    data object LatestChapters : DisplayPageQuery

    data object FeedUpdates : DisplayPageQuery

    data object RecentlyAdded : DisplayPageQuery

    data object PopularNewTitles : DisplayPageQuery

    data class MangaList(val listUuid: String) : DisplayPageQuery

    data class AuthorByName(val name: String) : DisplayPageQuery

    data class AuthorByUuid(val authorUuid: String) : DisplayPageQuery

    data class GroupByName(val name: String) : DisplayPageQuery

    data class GroupByUuid(val groupUuid: String) : DisplayPageQuery

    data class Tag(val tag: String) : DisplayPageQuery
}
