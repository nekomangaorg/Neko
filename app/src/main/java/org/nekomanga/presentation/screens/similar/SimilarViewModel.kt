package org.nekomanga.presentation.screens.similar

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.category.CategoryUtil
import eu.kanade.tachiyomi.util.manga.resyncDisplayManga
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import org.nekomanga.R
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.repository.SimilarMangaRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.similar.SimilarMangaGroupType
import org.nekomanga.presentation.screens.browse.LibraryEntryVisibility
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class SimilarViewModel
@Suppress("LongParameterList")
constructor(
    val mangaUUID: String,
    private val repo: SimilarMangaRepository = Injekt.get(),
    private val categoryUseCases: CategoryUseCases = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val securityPreferences: SecurityPreferences = Injekt.get(),
    private val mangaUseCases: MangaUseCases = Injekt.get(),
) : ViewModel() {

    class Factory(private val mangaUUID: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SimilarViewModel(mangaUUID) as T
        }
    }

    private val _similarScreenState =
        MutableStateFlow(
            SimilarScreenState(
                isList = preferences.browseAsList().get(),
                incognitoMode = securityPreferences.incognitoMode().get(),
                outlineCovers = libraryPreferences.outlineOnCovers().get(),
                dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
                isComfortableGrid =
                    libraryPreferences.layout().get() != LibraryDisplayMode.CompactGrid,
                rawColumnCount = libraryPreferences.gridSize().get(),
                libraryEntryVisibility = preferences.browseDisplayMode().get(),
            ),
        )

    val similarScreenState: StateFlow<SimilarScreenState> = _similarScreenState.asStateFlow()

    private var fetchJob: Job? = null

    init {
        getSimilarManga()
        viewModelScope.launch {
            val categories = categoryUseCases.getCategories.get()
            _similarScreenState.update {
                it.copy(
                    categories = categories,
                    promptForCategories =
                        CategoryUtil.shouldShowCategoryPrompt(libraryPreferences, categories),
                )
            }
        }
        preferences.browseAsList().changes().observeAndUpdate(viewModelScope) { isList ->
            _similarScreenState.update { state -> state.copy(isList = isList) }
        }

        preferences.browseDisplayMode().changes().observeAndUpdate(viewModelScope) { visibility ->
            _similarScreenState.update { state ->
                state.copy(
                    libraryEntryVisibility = visibility,
                    filteredDisplayManga = state.allDisplayManga.filterByVisibility(preferences),
                )
            }
        }
    }

    fun refresh() {
        getSimilarManga(true)
    }

    private fun getSimilarManga(forceRefresh: Boolean = false) {
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            if (mangaUUID.isNotEmpty()) {
                _similarScreenState.update {
                    it.copy(
                        isRefreshing = true,
                        allDisplayManga = mapOf(),
                        filteredDisplayManga = mapOf(),
                    )
                }

                val list = repo.fetchSimilar(mangaUUID, forceRefresh)
                val allDisplayManga = list.associate { group ->
                    group.type.toTitleRes() to group.manga.toList()
                }
                _similarScreenState.update {
                    it.copy(
                        isRefreshing = false,
                        allDisplayManga = allDisplayManga,
                        filteredDisplayManga = allDisplayManga.filterByVisibility(preferences),
                    )
                }
            }
        }
    }

    fun toggleFavorite(mangaId: Long, categoryItems: List<CategoryItem>) {
        viewModelScope.launchIO {
            val isFavorite =
                mangaUseCases.toggleMangaFavorite(
                    mangaId = mangaId,
                    categoryItems = categoryItems,
                    categoriesProvider = { _similarScreenState.value.categories },
                ) ?: return@launchIO

            updateDisplayManga(mangaId, isFavorite)
        }
    }

    fun switchLibraryEntryVisibility(visibility: Int) {
        preferences.browseDisplayMode().set(visibility)
    }

    fun Map<Int, List<DisplayManga>>.filterByVisibility(
        prefs: PreferencesHelper,
    ): Map<Int, List<DisplayManga>> {
        val visibilityMode = prefs.browseDisplayMode().get()

        return this.mapValues { (_, displayMangaList) ->
                displayMangaList
                    .filter { displayManga ->
                        when (visibilityMode) {
                            LibraryEntryVisibility.SHOW_IN_LIBRARY -> displayManga.inLibrary
                            LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY -> !displayManga.inLibrary
                            else -> true
                        }
                    }
                    .toList()
            }
            .filterValues { it.isNotEmpty() }
    }

    private fun updateDisplayManga(mangaId: Long, favorite: Boolean) {
        viewModelScope.launch {
            _similarScreenState.update {
                val updatedAll =
                    it.allDisplayManga.mapValues { (_, list) ->
                        list.map { manga ->
                            if (manga.mangaId == mangaId) manga.copy(inLibrary = favorite)
                            else manga
                        }
                    }
                it.copy(
                    allDisplayManga = updatedAll,
                    filteredDisplayManga = updatedAll.filterByVisibility(preferences),
                )
            }
        }
    }

    /** Add New Category */
    fun addNewCategory(newCategory: String) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.addNewCategory(newCategory)
            _similarScreenState.update {
                it.copy(categories = categoryUseCases.getCategories.get())
            }
        }
    }

    fun switchDisplayMode() {
        preferences.browseAsList().set(!similarScreenState.value.isList)
    }

    /** Reads the titles from the library again. */
    fun updateMangaForChanges() {
        viewModelScope.launchIO {
            do {
                val oldGroups = _similarScreenState.value.allDisplayManga
                if (oldGroups.isEmpty()) return@launchIO

                val mangaIds = oldGroups.values.flatten().map { it.mangaId }.distinct()
                val existingMangas = mangaRepository.getMangaByIds(mangaIds).associateBy { it.id }
                val newGroups = oldGroups.mapValues { (_, list) ->
                    list.resyncDisplayManga(existingMangas)
                }
                // Groups that changed meanwhile, for example by a refresh, are read again
                val newState = _similarScreenState.updateAndGet {
                    if (it.allDisplayManga === oldGroups)
                        it.copy(
                            allDisplayManga = newGroups,
                            filteredDisplayManga = newGroups.filterByVisibility(preferences),
                        )
                    else it
                }
            } while (newState.allDisplayManga !== newGroups)
        }
    }

    @StringRes
    private fun SimilarMangaGroupType.toTitleRes(): Int =
        when (this) {
            SimilarMangaGroupType.Related -> R.string.related_type
            SimilarMangaGroupType.Recommended -> R.string.recommended_type
            SimilarMangaGroupType.Similar -> R.string.similar_type
            SimilarMangaGroupType.MangaUpdates -> R.string.manga_updates
            SimilarMangaGroupType.Anilist -> R.string.anilist
            SimilarMangaGroupType.MyAnimeList -> R.string.myanimelist
        }
}
