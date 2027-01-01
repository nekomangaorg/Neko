package org.nekomanga.presentation.screens.library.controller

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.manga.DisplayManga

/** Holds category state for the library screen. */
@Immutable
data class LibraryCategoryState(
    val userCategories: List<CategoryItem> = emptyList(),
)

/** Manages category observation, creation, editing, sorting, collapse state, and refresh. */
interface LibraryCategoryController {
    val state: StateFlow<LibraryCategoryState>

    /** Emits all categories including the system default category, sorted by order. */
    val categoryListFlow: Flow<List<CategoryItem>>

    /** Emits collapsed standard category IDs and collapsed dynamic category keys. */
    val collapsedStateFlow: Flow<Pair<Set<String>, Set<String>>>

    /** Builds the preference key for a dynamic category header. */
    fun dynamicCategoryName(groupType: Int, categoryName: String): String

    /** Toggles the collapsed state of [category]. */
    fun categoryItemClick(category: CategoryItem)

    /** Adds a new user category with [newCategory] as its name. */
    fun addNewCategory(newCategory: String)

    /** Assigns [categories] to every manga in [mangaList] and clears selection. */
    fun editCategories(mangaList: List<DisplayManga>, categories: List<CategoryItem>)

    /** Toggles ascending or descending sort order for [category]. */
    fun categoryAscendingClick(category: CategoryItem)

    /** Updates the sort mode for [category] to [librarySort]. */
    fun categoryItemLibrarySortClick(category: CategoryItem, librarySort: LibrarySort)

    /** Collapses or expands all visible categories. */
    fun collapseExpandAllCategories()

    /** Starts a library update for [categoryItem]. */
    fun refreshCategory(categoryItem: CategoryItem)
}
