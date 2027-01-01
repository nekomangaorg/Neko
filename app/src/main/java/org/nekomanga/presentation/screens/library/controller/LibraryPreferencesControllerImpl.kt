package org.nekomanga.presentation.screens.library.controller

import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.preferences.toggle
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.library.filter.FilterBookmarked
import org.nekomanga.domain.library.filter.FilterCompleted
import org.nekomanga.domain.library.filter.FilterDownloaded
import org.nekomanga.domain.library.filter.FilterMangaType
import org.nekomanga.domain.library.filter.FilterMerged
import org.nekomanga.domain.library.filter.FilterMissingChapters
import org.nekomanga.domain.library.filter.FilterTracked
import org.nekomanga.domain.library.filter.FilterUnavailable
import org.nekomanga.domain.library.filter.FilterUnread
import org.nekomanga.domain.library.filter.LibraryFilterType
import org.nekomanga.domain.library.filter.LibraryFilters
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.screens.library.LibraryViewPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [LibraryPreferencesController] scoped to the library screen. */
@Suppress("TooManyFunctions")
class LibraryPreferencesControllerImpl(
    private val scope: CoroutineScope,
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val securityPreferences: SecurityPreferences = Injekt.get(),
    private val mangadexPreferences: MangaDexPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
) : LibraryPreferencesController {

    private val _state = MutableStateFlow(createInitialState())
    override val state: StateFlow<LibraryPreferencesState> = _state.asStateFlow()

    override val libraryViewFlow: Flow<LibraryViewPreferences> =
        combine(
                libraryPreferences.sortingMode().changes(),
                libraryPreferences.sortAscending().changes(),
                libraryPreferences.groupBy().changes(),
                libraryPreferences.showDownloadBadge().changes(),
            ) { sortingMode, sortAscending, groupBy, showDownloadBadges ->
                val librarySort = LibrarySort.valueOf(sortingMode)
                LibraryViewPreferences(
                    sortingMode = librarySort,
                    sortAscending = sortAscending,
                    groupBy = groupBy,
                    showDownloadBadges = showDownloadBadges,
                )
            }
            .distinctUntilChanged()
            .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    override val filterPreferencesFlow: Flow<LibraryFilters> =
        combine(
                combine(
                    libraryPreferences.filterBookmarked().changes(),
                    libraryPreferences.filterCompleted().changes(),
                    libraryPreferences.filterDownloaded().changes(),
                    libraryPreferences.filterMangaType().changes(),
                    libraryPreferences.filterMerged().changes(),
                    ::PrimaryFilterGroup,
                ),
                combine(
                    libraryPreferences.filterMissingChapters().changes(),
                    libraryPreferences.filterTracked().changes(),
                    libraryPreferences.filterUnavailable().changes(),
                    libraryPreferences.filterUnread().changes(),
                    ::SecondaryFilterGroup,
                ),
            ) { primary, secondary ->
                LibraryFilters(
                    filterBookmarked = primary.bookmarked,
                    filterCompleted = primary.completed,
                    filterDownloaded = primary.downloaded,
                    filterMangaType = primary.mangaType,
                    filterMerged = primary.merged,
                    filterMissingChapters = secondary.missingChapters,
                    filterTracked = secondary.tracked,
                    filterUnavailable = secondary.unavailable,
                    filterUnread = secondary.unread,
                )
            }
            .distinctUntilChanged()
            .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    override val removeArticlesFlow: Flow<Boolean> =
        libraryPreferences.removeArticles().changes().distinctUntilChanged()

    init {
        observePreferences()
    }

    private fun createInitialState(): LibraryPreferencesState {
        val initialFilters =
            LibraryFilters(
                filterBookmarked = libraryPreferences.filterBookmarked().get(),
                filterCompleted = libraryPreferences.filterCompleted().get(),
                filterDownloaded = libraryPreferences.filterDownloaded().get(),
                filterMangaType = libraryPreferences.filterMangaType().get(),
                filterMerged = libraryPreferences.filterMerged().get(),
                filterMissingChapters = libraryPreferences.filterMissingChapters().get(),
                filterTracked = libraryPreferences.filterTracked().get(),
                filterUnavailable = libraryPreferences.filterUnavailable().get(),
                filterUnread = libraryPreferences.filterUnread().get(),
            )
        return LibraryPreferencesState(
            rawColumnCount = libraryPreferences.gridSize().get(),
            libraryDisplayMode = libraryPreferences.layout().get(),
            outlineCovers = libraryPreferences.outlineOnCovers().get(),
            dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
            showUnreadBadges = libraryPreferences.showUnreadBadge().get(),
            showDownloadBadges = libraryPreferences.showDownloadBadge().get(),
            showStartReadingButton = libraryPreferences.showStartReadingButton().get(),
            horizontalCategories = libraryPreferences.libraryHorizontalCategories().get(),
            showLibraryButtonBar = libraryPreferences.showLibraryButtonBar().get(),
            incognitoMode = securityPreferences.incognitoMode().get(),
            showUnavailableFilter = mangadexPreferences.includeUnavailableChapters().get(),
            useVividColorHeaders = preferences.useVividColorHeaders().get(),
            libraryFilters = initialFilters,
            hasActiveFilters = initialFilters.hasActiveFilter(),
        )
    }

    private fun observePreferences() {
        preferences.useVividColorHeaders().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(useVividColorHeaders = value) }
        }

        libraryPreferences.gridSize().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(rawColumnCount = value) }
        }

        libraryPreferences.layout().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(libraryDisplayMode = value) }
        }

        filterPreferencesFlow.observeAndUpdate(scope) { filters ->
            _state.update {
                it.copy(
                    libraryFilters = filters,
                    hasActiveFilters = filters.hasActiveFilter(),
                )
            }
        }

        libraryPreferences.showStartReadingButton().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(showStartReadingButton = value) }
        }

        mangadexPreferences.includeUnavailableChapters().changes().observeAndUpdate(scope) { value
            ->
            _state.update { it.copy(showUnavailableFilter = value) }
        }

        securityPreferences.incognitoMode().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(incognitoMode = value) }
        }

        mangaDetailsPreferences.dynamicCovers().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(dynamicCovers = value) }
        }

        libraryPreferences.outlineOnCovers().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(outlineCovers = value) }
        }

        libraryPreferences.showDownloadBadge().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(showDownloadBadges = value) }
        }

        libraryPreferences.showUnreadBadge().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(showUnreadBadges = value) }
        }

        libraryPreferences.libraryHorizontalCategories().changes().observeAndUpdate(scope) { value
            ->
            _state.update { it.copy(horizontalCategories = value) }
        }

        libraryPreferences.showLibraryButtonBar().changes().observeAndUpdate(scope) { value ->
            _state.update { it.copy(showLibraryButtonBar = value) }
        }
    }

    override fun groupByClick(groupBy: LibraryGroup) {
        scope.launchIO { libraryPreferences.groupBy().set(groupBy) }
    }

    override fun libraryDisplayModeClick(libraryDisplayMode: LibraryDisplayMode) {
        scope.launchIO { libraryPreferences.layout().set(libraryDisplayMode) }
    }

    override fun rawColumnCountChanged(updatedColumnCount: Float) {
        scope.launchIO { libraryPreferences.gridSize().set(updatedColumnCount) }
    }

    override fun outlineCoversToggled() {
        scope.launchIO { libraryPreferences.outlineOnCovers().toggle() }
    }

    override fun downloadBadgesToggled() {
        scope.launchIO { libraryPreferences.showDownloadBadge().toggle() }
    }

    override fun unreadBadgesToggled() {
        scope.launchIO { libraryPreferences.showUnreadBadge().toggle() }
    }

    override fun startReadingButtonToggled() {
        scope.launchIO { libraryPreferences.showStartReadingButton().toggle() }
    }

    override fun horizontalCategoriesToggled() {
        scope.launchIO { libraryPreferences.libraryHorizontalCategories().toggle() }
    }

    override fun showLibraryButtonBarToggled() {
        scope.launchIO { libraryPreferences.showLibraryButtonBar().toggle() }
    }

    override fun clearActiveFilters() {
        scope.launchIO {
            libraryPreferences.filterUnread().delete()
            libraryPreferences.filterDownloaded().delete()
            libraryPreferences.filterCompleted().delete()
            libraryPreferences.filterMangaType().delete()
            libraryPreferences.filterBookmarked().delete()
            libraryPreferences.filterMissingChapters().delete()
            libraryPreferences.filterMerged().delete()
            libraryPreferences.filterTracked().delete()
            libraryPreferences.filterUnavailable().delete()
        }
    }

    override fun filterToggled(filter: LibraryFilterType) {
        scope.launchIO {
            when (filter) {
                is FilterBookmarked -> libraryPreferences.filterBookmarked().set(filter)
                is FilterCompleted -> libraryPreferences.filterCompleted().set(filter)
                is FilterDownloaded -> libraryPreferences.filterDownloaded().set(filter)
                is FilterMangaType -> libraryPreferences.filterMangaType().set(filter)
                is FilterMerged -> libraryPreferences.filterMerged().set(filter)
                is FilterMissingChapters -> libraryPreferences.filterMissingChapters().set(filter)
                is FilterTracked -> libraryPreferences.filterTracked().set(filter)
                is FilterUnavailable -> libraryPreferences.filterUnavailable().set(filter)
                is FilterUnread -> libraryPreferences.filterUnread().set(filter)
            }
        }
    }

    private data class PrimaryFilterGroup(
        val bookmarked: FilterBookmarked,
        val completed: FilterCompleted,
        val downloaded: FilterDownloaded,
        val mangaType: FilterMangaType,
        val merged: FilterMerged,
    )

    private data class SecondaryFilterGroup(
        val missingChapters: FilterMissingChapters,
        val tracked: FilterTracked,
        val unavailable: FilterUnavailable,
        val unread: FilterUnread,
    )
}
