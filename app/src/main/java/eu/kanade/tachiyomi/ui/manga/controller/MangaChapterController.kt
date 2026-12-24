package eu.kanade.tachiyomi.ui.manga.controller

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.ui.manga.MangaConstants.DownloadAction
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SortOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.presentation.components.ChapterRowUiModel
import org.nekomanga.presentation.components.ChapterUiAction

/** Holds chapter lists, filters, search results, removed chapters, and missing estimates. */
@Immutable
data class MangaChapterState(
    val chapterState: MangaConstants.MangaScreenChapterState =
        MangaConstants.MangaScreenChapterState(),
    val isSearching: Boolean = false,
    val searchChapters: List<ChapterItem> = emptyList(),
    val searchChapterRows: List<ChapterRowUiModel> = emptyList(),
    val removedChapters: List<ChapterItem> = emptyList(),
    val estimatedMissingChapters: String = "",
)

/** Manages chapter filtering, sorting, searching, downloads, reading sync, and row actions. */
interface MangaChapterController {
    val state: StateFlow<MangaChapterState>

    /** Hot shared stream of non-blocked chapters with download states for this manga. */
    val allChapterFlow: Flow<List<ChapterItem>>

    /** Processes a user action emitted by a chapter row. */
    fun onChapterUiAction(action: ChapterUiAction)

    /** Validates and opens [chapterId] in the reader. */
    fun openChapter(chapterId: Long)

    /** Opens the next unread chapter in the reader if one exists. */
    fun openNextUnreadChapter()

    /** Opens [chapterId] in the browser or WebView if available. */
    fun openChapterInWebView(chapterId: Long)

    /** Fetches and opens the forum comment thread for [chapterId]. */
    fun openComment(chapterId: String)

    /** Marks all chapters before [chapterItem] as read or unread. */
    fun markPreviousChapters(chapterItem: ChapterItem, read: Boolean)

    /** Applies [markAction] to [chapterItems] with optional remote sync and undo. */
    fun markChapters(
        chapterItems: List<ChapterItem>,
        markAction: ChapterMarkActions,
        skipSync: Boolean = false,
    )

    /** Deletes downloaded or local [chapterItems]. */
    fun deleteChapters(
        chapterItems: List<ChapterItem>,
        isEverything: Boolean = false,
        canUndo: Boolean = false,
    )

    /** Downloads, cancels, or removes [chapterItems] for [downloadAction]. */
    fun downloadChapters(chapterItems: List<ChapterItem>, downloadAction: DownloadAction)

    /** Creates the local download folder for this manga. */
    fun createMangaFolder()

    /** Filters active chapters by [searchQuery], or clears search when null. */
    fun onSearch(searchQuery: String?)

    /** Updates the chapter sort option or resets it to global defaults when null. */
    fun changeSortOption(sortOption: SortOption?)

    /** Updates a chapter display filter option or resets to global defaults when null. */
    fun changeFilterOption(filterOption: MangaConstants.ChapterDisplayOptions?)

    /** Updates the scanlator filter or clears it when null. */
    fun changeScanlatorOption(scanlatorOption: MangaConstants.ScanlatorOption?)

    /** Updates the language filter or clears it when null. */
    fun changeLanguageOption(languageOptions: MangaConstants.LanguageOption?)

    /** Saves the current manga sort or filter settings as global defaults. */
    fun setGlobalOption(option: MangaConstants.SetGlobal)

    /** Globally blocks a scanlator group or uploader and offers undo. */
    fun blockScanlator(blockType: MangaConstants.BlockType, name: String)

    /** Clears the pending removed-chapters prompt list. */
    fun clearRemovedChapters()

    /** Handles downloaded chapters whose remote entries were removed during refresh. */
    suspend fun handleRemovedChapters(chapterIdsRemoved: List<Long>, isUnmerging: Boolean)

    /** Pulls remote read markers from MangaDex and marks matching chapters read. */
    fun syncChaptersReadStatus()

    /** Resolves the external web URL for [chapter]. */
    fun getChapterUrl(chapter: SimpleChapter): String

    /** Returns a copy of [chapters] with updated download state for [chapterId]. */
    fun updateChapterListForDownloadState(
        chapterId: Long,
        downloadStatus: Download.State,
        downloadProgress: Int,
        chapters: List<ChapterItem>,
    ): List<ChapterItem>
}
