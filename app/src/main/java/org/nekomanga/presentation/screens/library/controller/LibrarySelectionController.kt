package org.nekomanga.presentation.screens.library.controller

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.presentation.screens.library.LibraryScreenEvent

/** Holds multi-selection state for the library screen. */
@Immutable
data class LibrarySelectionState(
    val selectedItems: List<LibraryMangaItem> = emptyList(),
)

/** Manages multi-select actions, bulk chapter operations, deletion, sync, and sharing. */
interface LibrarySelectionController {
    val state: StateFlow<LibrarySelectionState>

    /** Emits one-shot screen events triggered by selection actions. */
    val events: Flow<LibraryScreenEvent>

    /** Selects or unselects all items in [libraryMangaItems]. */
    fun selectAllLibraryMangaItems(libraryMangaItems: List<LibraryMangaItem>)

    /** Toggles selection for [libraryMangaItem] on long click. */
    fun libraryItemLongClick(libraryMangaItem: LibraryMangaItem)

    /** Clears all currently selected manga items. */
    fun clearSelectedManga()

    /** Removes all selected manga from the library and deletes cached covers and downloads. */
    fun deleteSelectedLibraryMangaItems()

    /** Applies [markAction] to all chapters of selected manga. */
    fun markChapters(markAction: ChapterMarkActions)

    /** Applies [downloadAction] to chapters of selected manga. */
    fun downloadChapters(downloadAction: DownloadAction)

    /** Emits a share event for selected manga URLs and clears selection. */
    fun shareSelectedManga()

    /** Starts a MangaDex follow status sync for selected manga and clears selection. */
    fun syncMangaToDex()
}
