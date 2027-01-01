package org.nekomanga.presentation.screens.library.controller

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.filter.LibraryFilterType
import org.nekomanga.domain.library.filter.LibraryFilters
import org.nekomanga.presentation.screens.library.LibraryViewPreferences

/** Holds library display, badge, layout, and filter preference state. */
@Immutable
data class LibraryPreferencesState(
    val rawColumnCount: Float = 3f,
    val libraryDisplayMode: LibraryDisplayMode = LibraryDisplayMode.ComfortableGrid,
    val outlineCovers: Boolean = false,
    val dynamicCovers: Boolean = false,
    val showUnreadBadges: Boolean = false,
    val showDownloadBadges: Boolean = false,
    val showStartReadingButton: Boolean = true,
    val horizontalCategories: Boolean = false,
    val showLibraryButtonBar: Boolean = true,
    val incognitoMode: Boolean = false,
    val showUnavailableFilter: Boolean = false,
    val useVividColorHeaders: Boolean = true,
    val libraryFilters: LibraryFilters = LibraryFilters(),
    val hasActiveFilters: Boolean = false,
)

/** Manages library display preferences, grouping preferences, and filter toggles. */
@Suppress("TooManyFunctions")
interface LibraryPreferencesController {
    val state: StateFlow<LibraryPreferencesState>

    /** Emits structural sort and grouping preferences used by the library pipeline. */
    val libraryViewFlow: Flow<LibraryViewPreferences>

    /** Emits the active combination of library filters. */
    val filterPreferencesFlow: Flow<LibraryFilters>

    /** Emits whether articles are stripped when sorting titles. */
    val removeArticlesFlow: Flow<Boolean>

    /** Updates the active library grouping mode. */
    fun groupByClick(groupBy: LibraryGroup)

    /** Updates the library display layout mode. */
    fun libraryDisplayModeClick(libraryDisplayMode: LibraryDisplayMode)

    /** Updates the raw grid column count preference. */
    fun rawColumnCountChanged(updatedColumnCount: Float)

    /** Toggles cover outlines in the library grid. */
    fun outlineCoversToggled()

    /** Toggles download count badges on library items. */
    fun downloadBadgesToggled()

    /** Toggles unread count badges on library items. */
    fun unreadBadgesToggled()

    /** Toggles the start reading button on library items. */
    fun startReadingButtonToggled()

    /** Toggles horizontal category tabs. */
    fun horizontalCategoriesToggled()

    /** Toggles the library bottom button bar. */
    fun showLibraryButtonBarToggled()

    /** Clears all active library filters. */
    fun clearActiveFilters()

    /** Updates a single library [filter] preference. */
    fun filterToggled(filter: LibraryFilterType)
}
