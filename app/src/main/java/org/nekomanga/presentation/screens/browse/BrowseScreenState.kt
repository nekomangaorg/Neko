package org.nekomanga.presentation.screens.browse

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.ui.source.latest.DisplayScreenType
import org.nekomanga.R
import org.nekomanga.domain.DisplayResult
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.filter.DexFilters
import org.nekomanga.domain.filter.Filter
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.presentation.components.UiText
import org.nekomanga.util.paging.PagedListState

@Immutable
data class BrowseScreenState(
    /** The tabs that load now. The user can open another tab before a load ends. */
    val loadingTabs: Set<BrowseScreenType> = setOf(),
    /** The tabs whose last load failed. */
    val tabErrors: Map<BrowseScreenType, UiText> = mapOf(),
    val useVividColorHeaders: Boolean = true,
    val title: UiText = UiText.StringResource(R.string.browse),
    val hideFooterButton: Boolean = false,
    override val pageLoading: Boolean = false,
    val isLoggedIn: Boolean = false,
    val incognitoMode: Boolean = false,
    val screenType: BrowseScreenType = BrowseScreenType.Homepage,
    val displayMangaHolder: DisplayMangaHolder = DisplayMangaHolder(),
    /**
     * The number of the list in [displayMangaHolder]. My follows and Search share that list, and
     * each of their loads starts a new one. An answer for an older list is not used.
     */
    val listId: Int = 0,
    val homePageManga: List<HomePageManga> = listOf(),
    val otherResults: List<DisplayResult> = listOf(),
    override val endReached: Boolean = false,
    override val pagesWithoutNewItem: Int = 0,
    val page: Int = 1,
    val deepLinkHandled: Boolean = false,
    val isList: Boolean,
    val libraryEntryVisibility: Int,
    val outlineCovers: Boolean,
    val dynamicCovers: Boolean,
    val isComfortableGrid: Boolean,
    val rawColumnCount: Float,
    val promptForCategories: Boolean = false,
    val filters: DexFilters,
    /**
     * The filters of the search on the Search tab. Starts equal to [filters]. The filter sheet
     * changes only [filters], and a new title search copies them here.
     */
    val searchFilters: DexFilters = filters,
    val defaultContentRatings: Set<String>,
    val firstLoad: Boolean = true,
    val savedFilters: List<SavedFilterUiModel> = listOf(),
    val categories: List<CategoryItem> = listOf(),
) : PagedListState {
    override val visibleItemCount: Int
        get() = displayMangaHolder.filteredDisplayManga.size

    /** Only the Search tab has pages. The tab is in [loadingTabs] while its first page loads. */
    override val needsNextPage: Boolean
        get() =
            screenType == BrowseScreenType.Filter &&
                screenType !in loadingTabs &&
                error == null &&
                super.needsNextPage

    /** The open tab shows a loading indicator in place of its content. */
    val initialLoading: Boolean
        get() = screenType in loadingTabs || (needsNextPage && visibleItemCount == 0)

    /** The open tab shows this error in place of its content. */
    val error: UiText?
        get() = tabErrors[screenType]

    fun withError(tab: BrowseScreenType, error: UiText): BrowseScreenState =
        copy(loadingTabs = loadingTabs - tab, tabErrors = tabErrors + (tab to error))

    /** Starts a list for [tab]. This ends the loads of the old list, whatever tab started them. */
    fun withNewList(tab: BrowseScreenType): BrowseScreenState =
        copy(
            listId = listId + 1,
            loadingTabs =
                loadingTabs - setOf(BrowseScreenType.Follows, BrowseScreenType.Filter) + tab,
            tabErrors = tabErrors - tab,
            pageLoading = false,
        )
}

@Immutable
data class SavedFilterUiModel(
    val id: Long,
    val name: String,
    val isDefault: Boolean,
    val isSelected: Boolean = false,
)

@Immutable
data class HomePageManga(
    val displayScreenType: DisplayScreenType,
    val displayManga: List<DisplayManga> = listOf(),
)

@Immutable
data class DisplayMangaHolder(
    val resultType: BrowseScreenType = BrowseScreenType.None,
    val allDisplayManga: List<DisplayManga> = listOf(),
    val filteredDisplayManga: List<DisplayManga> = listOf(),
    val groupedDisplayManga: Map<Int, List<DisplayManga>> = mapOf(),
)

object LibraryEntryVisibility {
    const val SHOW_ALL = 0
    const val SHOW_NOT_IN_LIBRARY = 1
    const val SHOW_IN_LIBRARY = 2
}

enum class BrowseScreenType {
    Homepage,
    Filter,
    Follows,
    None,
}

@Immutable
data class FilterActions(
    val filterClick: () -> Unit,
    val saveFilterClick: (String) -> Unit,
    val deleteFilterClick: (String) -> Unit,
    val filterDefaultClick: (String, Boolean) -> Unit,
    val loadFilter: (String) -> Unit,
    val resetClick: () -> Unit,
    val filterChanged: (Filter) -> Unit,
)

sealed class NavigationEvent {
    data class NavigateToDisplay(val displayScreenType: DisplayScreenType) : NavigationEvent()
}
