package org.nekomanga.presentation.screens.library.controller

import androidx.work.WorkManager
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.follows.StatusSyncJob
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.library.LibraryScreenEvent
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.util.system.mapAsync
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [LibrarySelectionController] scoped to the library screen. */
class LibrarySelectionControllerImpl
@Suppress("LongParameterList")
constructor(
    private val scope: CoroutineScope,
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val mangadexPreferences: MangaDexPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    private val coverCache: CoverCache = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val workManager: WorkManager = Injekt.get(),
    private val chapterItemFilter: ChapterItemFilter = Injekt.get(),
    private val chapterUseCases: ChapterUseCases = Injekt.get(),
    private val categoryUseCases: CategoryUseCases = Injekt.get(),
) : LibrarySelectionController {

    private val chapterSort =
        ChapterItemSort(chapterItemFilter, preferences, mangaDetailsPreferences)

    private val _state = MutableStateFlow(LibrarySelectionState())
    override val state: StateFlow<LibrarySelectionState> = _state.asStateFlow()

    private val _events = Channel<LibraryScreenEvent>(Channel.BUFFERED)
    override val events: Flow<LibraryScreenEvent> = _events.receiveAsFlow()

    override fun selectAllLibraryMangaItems(libraryMangaItems: List<LibraryMangaItem>) {
        scope.launchIO {
            val categoryItemIds = libraryMangaItems.map { it.displayManga.mangaId }.toSet()
            _state.update { state ->
                val currentSelected = state.selectedItems
                val selectedItemIds = currentSelected.map { it.displayManga.mangaId }.toSet()
                val allSelected = selectedItemIds.containsAll(categoryItemIds)

                val newSelectedItems = buildList {
                    if (allSelected) {
                        addAll(
                            currentSelected.filterNot {
                                it.displayManga.mangaId in categoryItemIds
                            },
                        )
                    } else {
                        addAll(currentSelected)
                        addAll(
                            libraryMangaItems.filter {
                                it.displayManga.mangaId !in selectedItemIds
                            },
                        )
                    }
                }

                state.copy(selectedItems = newSelectedItems)
            }
        }
    }

    override fun libraryItemLongClick(libraryMangaItem: LibraryMangaItem) {
        scope.launchIO {
            val mangaId = libraryMangaItem.displayManga.mangaId
            val alreadySelected =
                _state.value.selectedItems.any { it.displayManga.mangaId == mangaId }
            val itemWithCategories =
                if (alreadySelected) {
                    null
                } else {
                    val categoryItems =
                        categoryUseCases.getCategories.getCategoriesForManga(mangaId)
                    libraryMangaItem.copy(allCategories = categoryItems)
                }

            _state.update { state ->
                val currentSelected = state.selectedItems
                val index = currentSelected.indexOfFirst { it.displayManga.mangaId == mangaId }
                val updatedSelectedItems =
                    if (index >= 0) {
                        currentSelected.filterIndexed { i, _ -> i != index }
                    } else {
                        val itemToAdd = itemWithCategories ?: libraryMangaItem
                        (currentSelected + itemToAdd).distinct()
                    }
                state.copy(selectedItems = updatedSelectedItems)
            }
        }
    }

    override fun clearSelectedManga() {
        _state.update { it.copy(selectedItems = emptyList()) }
    }

    override fun deleteSelectedLibraryMangaItems() {
        scope.launchNonCancellable {
            val currentSelected =
                _state.getAndUpdate { it.copy(selectedItems = emptyList()) }.selectedItems
            if (currentSelected.isEmpty()) return@launchNonCancellable

            val mangaIds = currentSelected.map { it.displayManga.mangaId }
            val dbMangas = mangaRepository.getMangaByIds(mangaIds)

            for (dbManga in dbMangas) {
                try {
                    coverCache.deleteFromCache(dbManga)
                    downloadManager.deleteManga(dbManga)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    TimberKt.e(e)
                }
                dbManga.favorite = false
            }

            mangaRepository.updateMangaList(dbMangas)
        }
    }

    override fun markChapters(markAction: ChapterMarkActions) {
        scope.launchIO {
            val selectedItems =
                _state.getAndUpdate { it.copy(selectedItems = emptyList()) }.selectedItems
            if (selectedItems.isEmpty()) return@launchIO

            val mangaIds = selectedItems.map { it.displayManga.mangaId }
            val mangasMap = mangaRepository.getMangaByIds(mangaIds).associateBy { it.id }
            val chaptersMap =
                chapterRepository.getChaptersForMangaIds(mangaIds).groupBy { it.manga_id }

            selectedItems.mapAsync { selectedItem ->
                val mangaId = selectedItem.displayManga.mangaId
                val dbManga = mangasMap[mangaId] ?: return@mapAsync
                val chapterItems =
                    chaptersMap[mangaId]?.mapNotNull { it.toSimpleChapter()?.toChapterItem() }
                        ?: emptyList()

                chapterUseCases.markChapters(markAction, chapterItems)
                chapterUseCases.markChaptersRemote(markAction, dbManga.uuid(), chapterItems)
            }
        }
    }

    override fun downloadChapters(downloadAction: DownloadAction) {
        scope.launchIO {
            val displayMangaList =
                _state
                    .getAndUpdate { it.copy(selectedItems = emptyList()) }
                    .selectedItems
                    .map {
                        it.displayManga
                    }
            val unsupportedAction =
                downloadAction == DownloadAction.Cancel ||
                    downloadAction == DownloadAction.Download ||
                    downloadAction == DownloadAction.Remove ||
                    downloadAction == DownloadAction.ImmediateDownload
            if (displayMangaList.isEmpty() || unsupportedAction) {
                return@launchIO
            }

            val mangaIds = displayMangaList.map { it.mangaId }
            val mangasMap = mangaRepository.getMangaByIds(mangaIds).associateBy { it.id }
            val chaptersMap =
                chapterRepository.getChaptersForMangaIds(mangaIds).groupBy { it.manga_id }

            displayMangaList.mapAsync { displayManga ->
                val dbManga = mangasMap[displayManga.mangaId] ?: return@mapAsync
                val rawChapters =
                    chaptersMap[displayManga.mangaId]?.mapNotNull {
                        it.toSimpleChapter()?.toChapterItem()
                    } ?: emptyList()
                val chapterItems =
                    chapterItemFilter
                        .filterChaptersByScanlatorsAndLanguage(
                            rawChapters,
                            dbManga,
                            mangadexPreferences,
                            libraryPreferences,
                        )
                        .reversed()

                applyDownloadAction(downloadAction, dbManga, chapterItems)
            }
        }
    }

    private fun applyDownloadAction(
        downloadAction: DownloadAction,
        dbManga: eu.kanade.tachiyomi.data.database.models.Manga,
        chapterItems: List<org.nekomanga.domain.chapter.ChapterItem>,
    ) {
        when (downloadAction) {
            DownloadAction.DownloadAll -> {
                downloadManager.downloadChapters(
                    dbManga,
                    chapterItems.map { it.chapter.toDbChapter() },
                )
            }
            is DownloadAction.DownloadNextUnread -> {
                val amount = downloadAction.numberToDownload
                val unreadDbChapters =
                    chapterItems
                        .asSequence()
                        .filter {
                            val dbChapter = it.chapter.toDbChapter()
                            !it.chapter.read &&
                                !it.chapter.isUnavailable &&
                                !downloadManager.isChapterDownloaded(dbChapter, dbManga) &&
                                downloadManager.queueState.value.none { queued ->
                                    queued.chapterItem.id == it.chapter.id
                                }
                        }
                        .sortedWith(chapterSort.sortComparator(dbManga, true))
                        .take(amount)
                        .map { it.chapter.toDbChapter() }
                        .toList()
                downloadManager.downloadChapters(dbManga, unreadDbChapters)
            }
            DownloadAction.DownloadUnread -> {
                val unreadDbChapters = chapterItems.mapNotNull { item ->
                    item.chapter.takeIf { !it.read }?.toDbChapter()
                }

                downloadManager.downloadChapters(dbManga, unreadDbChapters)
            }
            DownloadAction.RemoveAll -> {
                downloadManager.deleteChapters(
                    dbManga,
                    chapterItems.map { it.chapter.toDbChapter() },
                )
            }
            DownloadAction.RemoveRead -> {
                val readDbChapters = chapterItems.mapNotNull { item ->
                    item.chapter.takeIf { it.read }?.toDbChapter()
                }

                downloadManager.deleteChapters(dbManga, readDbChapters)
            }
            DownloadAction.Cancel,
            DownloadAction.Download,
            DownloadAction.Remove,
            DownloadAction.ImmediateDownload -> Unit
        }
    }

    override fun shareSelectedManga() {
        var urlsToShare = ""
        _state.update { state ->
            val urls =
                state.selectedItems
                    .map { it.url.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString("\n")
            if (urls.isEmpty()) {
                urlsToShare = ""
                state
            } else {
                urlsToShare = urls
                state.copy(selectedItems = emptyList())
            }
        }
        if (urlsToShare.isEmpty()) return
        _events.trySend(LibraryScreenEvent.ShareManga(urlsToShare))
    }

    override fun syncMangaToDex() {
        scope.launchIO {
            val mangaIds =
                _state
                    .getAndUpdate { it.copy(selectedItems = emptyList()) }
                    .selectedItems
                    .map { it.displayManga.mangaId }
                    .distinct()
            if (mangaIds.isEmpty()) return@launchIO
            StatusSyncJob.startSelectedNow(workManager, mangaIds)
        }
    }
}
