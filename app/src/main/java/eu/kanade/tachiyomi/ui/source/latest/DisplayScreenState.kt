package eu.kanade.tachiyomi.ui.source.latest

import androidx.compose.runtime.Immutable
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

    /** The screen shows rows in place of a cover grid. Found authors and groups are always rows. */
    val showsRows: Boolean
        get() = isDisplayResult || isList
}

sealed interface DisplayNavigationEvent {
    data class NavigateToDisplay(val displayScreenType: SerializableDisplayScreenType) :
        DisplayNavigationEvent
}
