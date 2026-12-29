package org.nekomanga.domain.browse

sealed interface DisplayScreenType {
    data object LatestChapters : DisplayScreenType

    data object FeedUpdates : DisplayScreenType

    data object RecentlyAdded : DisplayScreenType

    data object PopularNewTitles : DisplayScreenType

    data class List(val title: String, val listUUID: String) : DisplayScreenType

    data class AuthorByName(val title: String) : DisplayScreenType

    data class Tag(val title: String) : DisplayScreenType

    data class AuthorWithUuid(val title: String, val authorUUID: String) : DisplayScreenType

    data class GroupByName(val title: String) : DisplayScreenType

    data class GroupByUuid(val title: String, val groupUUID: String) : DisplayScreenType
}
