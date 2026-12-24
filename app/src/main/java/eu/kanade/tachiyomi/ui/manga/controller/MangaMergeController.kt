package eu.kanade.tachiyomi.ui.manga.controller

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.ui.manga.MergeConstants
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSheetUiState
import org.nekomanga.presentation.components.sheets.MergedItemUiModel

/** Holds merge source state and merge sheet UI state for a manga. */
@Immutable
data class MangaMergeState(
    val isMerged: MergeConstants.IsMergedManga = MergeConstants.IsMergedManga.No,
    val validMergeTypes: List<MergeType> = emptyList(),
    val mergeSheetUiState: MergeSheetUiState = MergeSheetUiState(),
)

/** Manages merge source discovery, search, attachment, and removal for a manga. */
interface MangaMergeController {
    val state: StateFlow<MangaMergeState>

    /** Removes [mergedItem] from this manga and triggers a refresh if chapters remain. */
    fun removeMergedManga(mergedItem: MergedItemUiModel)

    /** Cancels any active merge search and resets search state to initial. */
    fun clearMergeSearch()

    /** Searches [mergeType] for merge candidates matching [query]. */
    fun searchMergedManga(query: String, mergeType: MergeType)

    /** Attaches [searchItem] to this manga and refreshes chapters. */
    fun addMergedManga(searchItem: MergeSearchItemUiModel)
}
