package org.nekomanga.presentation.screens.library.controller

import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.category.toCategoryItem
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.library.LibraryCategoryItem
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [LibraryCategoryController] scoped to the library screen. */
class LibraryCategoryControllerImpl
@Suppress("LongParameterList")
constructor(
    private val scope: CoroutineScope,
    private val getLibraryItems: () -> List<LibraryCategoryItem>,
    private val getAllCollapsed: () -> Boolean,
    private val onClearSelectedManga: () -> Unit,
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val categoryUseCases: CategoryUseCases = Injekt.get(),
    private val updateLibraryUseCase: UpdateLibraryUseCase = Injekt.get(),
) : LibraryCategoryController {

    override val categoryListFlow: Flow<List<CategoryItem>> =
        combine(
                libraryPreferences.sortingMode().changes(),
                libraryPreferences.sortAscending().changes(),
                categoryUseCases.getCategories.observe(),
            ) { sortingMode, sortAscending, categories ->
                val librarySort = LibrarySort.valueOf(sortingMode)
                val defaultCategory = Category.createSystemCategory().toCategoryItem()
                val updatedDefaultCategory =
                    defaultCategory.copy(sortOrder = librarySort, isAscending = sortAscending)
                (listOf(updatedDefaultCategory) + categories).sortedBy { it.order }
            }
            .distinctUntilChanged()
            .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    override val state: StateFlow<LibraryCategoryState> =
        categoryListFlow
            .map { categories ->
                LibraryCategoryState(
                    userCategories = categories.filterNot { it.isSystemCategory }.toList(),
                )
            }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(5000), LibraryCategoryState())

    override val collapsedStateFlow: Flow<Pair<Set<String>, Set<String>>> =
        combine(
                libraryPreferences.collapsedCategories().changes(),
                libraryPreferences.collapsedDynamicCategories().changes(),
            ) { collapsedCategories, collapsedDynamicCategories ->
                Pair(collapsedCategories, collapsedDynamicCategories)
            }
            .distinctUntilChanged()
            .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    override fun dynamicCategoryName(groupType: Int, categoryName: String): String {
        return groupType.toString() + DYNAMIC_CATEGORY_SPLITTER + categoryName
    }

    override fun categoryItemClick(category: CategoryItem) {
        scope.launchIO {
            when (category.isDynamic) {
                true -> {
                    val collapsedDynamicCategorySet =
                        libraryPreferences.collapsedDynamicCategories().get().toMutableSet()
                    val dynamicName =
                        dynamicCategoryName(libraryPreferences.groupBy().get().type, category.name)

                    if (dynamicName in collapsedDynamicCategorySet) {
                        collapsedDynamicCategorySet.remove(dynamicName)
                    } else {
                        collapsedDynamicCategorySet.add(dynamicName)
                    }
                    libraryPreferences
                        .collapsedDynamicCategories()
                        .set(collapsedDynamicCategorySet.toSet())
                }
                false -> {
                    val collapsedCategory =
                        libraryPreferences
                            .collapsedCategories()
                            .get()
                            .mapNotNull { it.toIntOrNull() }
                            .toMutableSet()

                    if (category.id in collapsedCategory) {
                        collapsedCategory.remove(category.id)
                    } else {
                        collapsedCategory.add(category.id)
                    }
                    libraryPreferences
                        .collapsedCategories()
                        .set(collapsedCategory.map { it.toString() }.toSet())
                }
            }
        }
    }

    override fun addNewCategory(newCategory: String) {
        scope.launchIO { categoryUseCases.modifyCategory.addNewCategory(newCategory) }
    }

    override fun editCategories(mangaList: List<DisplayManga>, categories: List<CategoryItem>) {
        scope.launchIO {
            categoryUseCases.modifyCategory.setMangaCategories(mangaList, categories)

            onClearSelectedManga()
            if (libraryPreferences.groupBy().get() == LibraryGroup.ByCategory) {
                libraryPreferences.groupBy().set(LibraryGroup.Ungrouped)
                libraryPreferences.groupBy().set(LibraryGroup.ByCategory)
            }
        }
    }

    override fun categoryAscendingClick(category: CategoryItem) {
        scope.launchIO {
            categoryUseCases.modifyCategory.updateCategorySortAscending(category)
        }
    }

    override fun categoryItemLibrarySortClick(category: CategoryItem, librarySort: LibrarySort) {
        scope.launchIO {
            categoryUseCases.modifyCategory.updateCategoryLibrarySort(category, librarySort)
        }
    }

    override fun collapseExpandAllCategories() {
        scope.launchIO {
            val updatedAllCollapsed = !getAllCollapsed()
            val categoryItems = getLibraryItems().map { it.categoryItem }
            if (categoryItems.isEmpty()) {
                return@launchIO
            }

            when (categoryItems[0].isDynamic) {
                true -> {
                    val collapsedDynamicCategorySet =
                        if (!updatedAllCollapsed) {
                            emptySet()
                        } else {
                            val libraryGroupBy = libraryPreferences.groupBy().get()
                            categoryItems
                                .map { dynamicCategoryName(libraryGroupBy.type, it.name) }
                                .toSet()
                        }

                    libraryPreferences.collapsedDynamicCategories().set(collapsedDynamicCategorySet)
                }
                false -> {
                    val collapsedCategorySet =
                        if (!updatedAllCollapsed) {
                            emptySet()
                        } else {
                            categoryItems.map { it.id.toString() }.toSet()
                        }
                    libraryPreferences.collapsedCategories().set(collapsedCategorySet)
                }
            }
        }
    }

    override fun refreshCategory(categoryItem: CategoryItem) {
        scope.launchNonCancellable {
            try {
                val mangaIds =
                    if (categoryItem.isDynamic) {
                        val matchedCategory =
                            getLibraryItems().firstOrNull {
                                it.categoryItem.id == categoryItem.id &&
                                    it.categoryItem.isDynamic == categoryItem.isDynamic &&
                                    it.categoryItem.name == categoryItem.name
                            } ?: return@launchNonCancellable
                        matchedCategory.libraryItems.map { it.displayManga.mangaId }
                    } else {
                        null
                    }
                updateLibraryUseCase(categoryItem, mangaIds)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "Failed to refresh category ${categoryItem.name}" }
            }
        }
    }

    companion object {
        private const val DYNAMIC_CATEGORY_SPLITTER = "??\t??\t?"
    }
}
