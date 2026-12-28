package eu.kanade.tachiyomi.ui.source.latest

import androidx.compose.runtime.Immutable
import org.nekomanga.R
import org.nekomanga.domain.DisplayResult
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.presentation.components.UiText
import org.nekomanga.util.paging.PagedListState

@Immutable
data class DisplayScreenState(
    val isLoading: Boolean = false,
    val incognitoMode: Boolean = false,
    val title: UiText = UiText.String(""),
    val alternativeDisplay: List<DisplayResult> = listOf(),
    val allDisplayManga: List<DisplayManga> = listOf(),
    val filteredDisplayManga: List<DisplayManga> = listOf(),
    val error: String? = null,
    override val endReached: Boolean = false,
    override val pagesWithoutNewItem: Int = 0,
    val page: Int = 1,
    val isList: Boolean,
    val isDisplayResult: Boolean = false,
    val outlineCovers: Boolean,
    val dynamicCovers: Boolean,
    val isComfortableGrid: Boolean,
    val rawColumnCount: Float,
    val promptForCategories: Boolean = false,
    val libraryEntryVisibility: Int,
    val categories: List<CategoryItem> = listOf(),
) : PagedListState {
    override val pageLoading: Boolean
        get() = isLoading

    override val visibleItemCount: Int
        get() = if (isDisplayResult) alternativeDisplay.size else filteredDisplayManga.size

    override val needsNextPage: Boolean
        get() = error == null && super.needsNextPage

    /** The screen shows a loading indicator in place of the list. */
    val initialLoading: Boolean
        get() = needsNextPage && visibleItemCount == 0
}

@Immutable
data class DisplayPageResult(
    val hasNextPage: Boolean = false,
    val displayResult: List<DisplayResult> = listOf(),
    val displayManga: List<DisplayManga> = listOf(),
)

sealed interface DisplayScreenType {
    // All types now have a common `title` property
    val title: UiText

    object LatestChapters : DisplayScreenType {
        override val title = UiText.StringResource(R.string.latest)
    }

    object FeedUpdates : DisplayScreenType {
        override val title = UiText.StringResource(R.string.feed_updates)
    }

    object RecentlyAdded : DisplayScreenType {
        override val title = UiText.StringResource(R.string.recently_added)
    }

    object PopularNewTitles : DisplayScreenType {
        override val title = UiText.StringResource(R.string.popular_new_titles)
    }

    data class List(override val title: UiText.String, val listUUID: String) : DisplayScreenType

    data class AuthorByName(override val title: UiText.String) : DisplayScreenType

    data class Tag(override val title: UiText.String) : DisplayScreenType

    data class AuthorWithUuid(override val title: UiText.String, val authorUUID: String) :
        DisplayScreenType

    data class GroupByName(override val title: UiText.String) : DisplayScreenType

    data class GroupByUuid(override val title: UiText.String, val groupUUID: String) :
        DisplayScreenType
}

sealed interface DisplayNavigationEvent {
    data class NavigateToDisplay(val displayScreenType: SerializableDisplayScreenType) :
        DisplayNavigationEvent
}
