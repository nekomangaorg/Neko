package eu.kanade.tachiyomi.ui.manga.controller

import androidx.compose.ui.state.ToggleableState
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.onErr
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.ui.manga.MangaConstants.NextUnreadChapter
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SortOption
import eu.kanade.tachiyomi.ui.manga.MangaConstants.applyToManga
import eu.kanade.tachiyomi.ui.manga.MangaUiEvent
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import eu.kanade.tachiyomi.util.chapter.MissingChapterHolder
import eu.kanade.tachiyomi.util.chapter.getMissingChapters
import eu.kanade.tachiyomi.util.chapter.updateTrackChapterMarkedAsRead
import eu.kanade.tachiyomi.util.system.launchConfirmed
import eu.kanade.tachiyomi.util.system.launchIO
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.details.SortState
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.manga.toManga
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.domain.network.message
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.ChapterDownloadState
import org.nekomanga.presentation.components.ChapterRowUiModel
import org.nekomanga.presentation.components.ChapterRowUiModelMapper
import org.nekomanga.presentation.components.ChapterUiAction
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.toChapterDownloadState
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.chapters.GetChapterFilterText
import org.nekomanga.usecases.chapters.OpenChapterUseCase
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [MangaChapterController] scoped to a manga detail screen. */
class MangaChapterControllerImpl(
    private val mangaId: Long,
    private val scope: CoroutineScope,
    mangaFlow: Flow<MangaItem>,
    private val isOnline: suspend () -> Boolean,
    private val isInLibrary: () -> Boolean,
    private val onAddToLibrary: () -> Unit,
    private val getSnackbarColor: () -> SnackbarColor?,
    private val emitUiEvent: suspend (MangaUiEvent) -> Unit,
    private val setRefreshing: (Boolean) -> Unit,
    private val preferences: PreferencesHelper = Injekt.get(),
    private val mangaDexPreferences: MangaDexPreferences = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val chapterItemFilter: ChapterItemFilter = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val loginHelper: MangaDexLoginHelper = Injekt.get(),
    private val statusHandler: StatusHandler = Injekt.get(),
    private val chapterUseCases: ChapterUseCases = Injekt.get(),
    private val mangaUseCases: MangaUseCases = Injekt.get(),
    private val appSnackbarManager: AppSnackbarManager = Injekt.get(),
) : MangaChapterController {

    companion object {
        private const val FILTER_PERSIST_DEBOUNCE_MS = 2000L
    }

    private val chapterSort = ChapterItemSort(chapterItemFilter, preferences)
    private val getFilterText = GetChapterFilterText(preferences.context)

    private var openChapterJob: Job? = null

    private val _mangaFilterState = MutableStateFlow<MangaFilterState?>(null)
    private val _persistFilterChannel = Channel<Unit>(Channel.CONFLATED)
    private val pendingFilterPersist = AtomicBoolean(false)
    private val _searchQuery = MutableStateFlow<String?>(null)
    private val _liveDownloadStates =
        MutableStateFlow<Map<Long, Pair<Download.State, Int>>>(emptyMap())

    private val _state = MutableStateFlow(MangaChapterState())
    override val state: StateFlow<MangaChapterState> = _state.asStateFlow()

    override val allChapterFlow: Flow<List<ChapterItem>> =
        combine(
                chapterRepository.observeChaptersForManga(mangaId),
                mangaFlow,
                mangaDexPreferences.blockedGroups().changes(),
                mangaDexPreferences.blockedUploaders().changes(),
            ) { dbChapters, mangaItem, blockedGroups, blockedUploaders ->
                val dbManga = mangaItem.toManga()

                // Pre-compute O(1) lookups outside the loop to prevent O(N*M) work.
                val downloadCount = downloadManager.getDownloadCount(dbManga)
                val queuedDownloadsById =
                    downloadManager.queueState.value.associateBy { it.chapterItem.id }

                dbChapters.mapNotNull { dbChapter ->
                    dbChapter
                        .toSimpleChapter()
                        ?.takeIf { chapter ->
                            (blockedGroups.isEmpty() && blockedUploaders.isEmpty()) ||
                                chapterUseCases.validateChapterNotBlocked(
                                    chapter.scanlatorList(),
                                    chapter.uploader,
                                    blockedGroups,
                                    blockedUploaders,
                                )
                        }
                        ?.let { chapter ->
                            val downloadState =
                                when {
                                    downloadCount > 0 &&
                                        downloadManager.isChapterDownloaded(
                                            chapter.toDbChapter(),
                                            dbManga,
                                        ) -> Download.State.DOWNLOADED

                                    else -> {
                                        val download = queuedDownloadsById[chapter.id]
                                        when (download == null) {
                                            true -> Download.State.NOT_DOWNLOADED
                                            false -> download.status
                                        }
                                    }
                                }

                            ChapterItem(
                                chapter = chapter,
                                downloadState = downloadState,
                                downloadProgress =
                                    when (downloadState == Download.State.DOWNLOADING) {
                                        true -> queuedDownloadsById[chapter.id]?.progress ?: 0
                                        false -> 0
                                    },
                            )
                        }
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)
            .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    private val staticChapterDataFlow =
        allChapterFlow
            .map { chapters ->
                val persistentChapters = chapters.toList()
                val missingChapterHolder = persistentChapters.getMissingChapters()

                val allSources = mutableSetOf(MdConstants.name)
                val allChapterScanlators =
                    persistentChapters
                        .flatMap { ChapterUtil.getScanlators(it.chapter.scanlator) }
                        .toMutableSet()
                val allChapterUploaders =
                    persistentChapters
                        .mapNotNull {
                            if (it.chapter.uploader.isEmpty()) return@mapNotNull null
                            if (it.chapter.scanlator != Constants.NO_GROUP) return@mapNotNull null
                            it.chapter.uploader
                        }
                        .toSet()

                SourceManager.mergeSourceNames.forEach { name ->
                    val removed = allChapterScanlators.remove(name)
                    if (removed) {
                        allSources.add(name)
                    }
                }

                val allLanguages =
                    persistentChapters
                        .flatMap { ChapterUtil.getLanguages(it.chapter.language) }
                        .toSet()

                MangaConstants.StaticChapterData(
                    allChapters = persistentChapters,
                    missingChapters = missingChapterHolder,
                    allScanlators = allChapterScanlators.toSet(),
                    allUploaders = allChapterUploaders,
                    allSources = allSources.toSet(),
                    allLanguages = allLanguages,
                )
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .shareIn(scope, SharingStarted.WhileSubscribed(5000), 1)

    init {
        // Debounce DB writes for filter changes and flush pending writes on scope cancellation.
        scope.launchIO {
            try {
                @OptIn(FlowPreview::class)
                _persistFilterChannel.receiveAsFlow().debounce(FILTER_PERSIST_DEBOUNCE_MS).collect {
                    persistPendingFilters()
                }
            } finally {
                withContext(NonCancellable) { persistPendingFilters() }
            }
        }

        observeDownloads()

        val computedSnapshotFlow =
            combine(mangaFlow, staticChapterDataFlow, _mangaFilterState) {
                    mangaItem,
                    staticChapterData,
                    filterState ->
                    val effectiveDbManga =
                        mangaItem.toManga().also { dbManga ->
                            filterState?.applyToManga(dbManga, mangaDetailsPreferences)
                        }
                    val effectiveManga =
                        if (filterState != null) effectiveDbManga.toMangaItem() else mangaItem

                    if (!effectiveManga.initialized) {
                        ComputedChapterSnapshot()
                    } else {
                        val shouldClearFilteredScanlators =
                            (staticChapterData.allScanlators.size +
                                staticChapterData.allUploaders.size +
                                staticChapterData.allSources.size) <= 1 &&
                                effectiveManga.filteredScanlators.isNotEmpty()

                        val allChaptersWithLiveDownloads =
                            applyLiveDownloadStates(
                                staticChapterData.allChapters,
                                _liveDownloadStates.value,
                            )

                        val activeChapters =
                            chapterSort
                                .getChaptersSorted(
                                    effectiveDbManga,
                                    allChaptersWithLiveDownloads,
                                )
                                .toList()

                        val nextUnread = getNextUnread(effectiveDbManga, activeChapters)
                        val activeChapterRows = ChapterRowUiModelMapper.mapList(activeChapters)

                        val allChapterInfo =
                            ComputedChapterInfo(
                                nextUnread = nextUnread,
                                activeChapters = activeChapters,
                                activeChapterRows = activeChapterRows,
                                allChapters = allChaptersWithLiveDownloads,
                                missingChapters = staticChapterData.missingChapters,
                                allScanlators = staticChapterData.allScanlators,
                                allUploaders = staticChapterData.allUploaders,
                                allSources = staticChapterData.allSources,
                                allLanguages = staticChapterData.allLanguages,
                            )

                        val displayFilter = getChapterDisplay(effectiveDbManga)
                        val sortFilter = getSortFilter(effectiveDbManga)
                        val sourceFilter =
                            getChapterScanlatorFilter(effectiveManga, allChapterInfo.allSources)
                        val scanlatorFilter =
                            getChapterScanlatorFilter(
                                effectiveManga,
                                (allChapterInfo.allScanlators + allChapterInfo.allUploaders)
                                    .toSet(),
                            )
                        val languageFilter =
                            getChapterLanguageFilter(
                                effectiveManga,
                                allChapterInfo.allLanguages,
                            )
                        val chapterFilterText =
                            getFilterText(
                                displayFilter,
                                sourceFilter,
                                scanlatorFilter,
                                languageFilter,
                            )

                        ComputedChapterSnapshot(
                            chapterState =
                                MangaConstants.MangaScreenChapterState(
                                    activeChapters = allChapterInfo.activeChapters,
                                    activeChapterRows = allChapterInfo.activeChapterRows,
                                    nextUnreadChapter = allChapterInfo.nextUnread,
                                    chapterFilter = displayFilter,
                                    chapterFilterText = chapterFilterText,
                                    chapterSortFilter = sortFilter,
                                    chapterScanlatorFilter = scanlatorFilter,
                                    chapterSourceFilter = sourceFilter,
                                    chapterLanguageFilter = languageFilter,
                                    allChapters = allChapterInfo.allChapters,
                                    allSources = allChapterInfo.allSources,
                                    allScanlators = allChapterInfo.allScanlators,
                                    allUploaders = allChapterInfo.allUploaders,
                                    allLanguages = allChapterInfo.allLanguages,
                                ),
                            estimatedMissingChapters =
                                allChapterInfo.missingChapters.estimatedChapters,
                            shouldClearFilteredScanlators = shouldClearFilteredScanlators,
                        )
                    }
                }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)

        scope.launchIO {
            combine(
                    computedSnapshotFlow.onStart { emit(ComputedChapterSnapshot()) },
                    _searchQuery,
                ) { snapshot, query ->
                    withContext(Dispatchers.Default) {
                        val liveStates = _liveDownloadStates.value
                        val syncedAllChapters =
                            applyLiveDownloadStates(snapshot.chapterState.allChapters, liveStates)
                        val syncedActiveChapters =
                            applyLiveDownloadStates(
                                snapshot.chapterState.activeChapters,
                                liveStates,
                            )
                        val syncedActiveChapterRows =
                            if (syncedActiveChapters === snapshot.chapterState.activeChapters) {
                                snapshot.chapterState.activeChapterRows
                            } else {
                                ChapterRowUiModelMapper.mapList(syncedActiveChapters)
                            }
                        val syncedSnapshot =
                            snapshot.copy(
                                chapterState =
                                    snapshot.chapterState.copy(
                                        allChapters = syncedAllChapters,
                                        activeChapters = syncedActiveChapters,
                                        activeChapterRows = syncedActiveChapterRows,
                                    ),
                            )
                        val searchActive = query != null
                        val searchChapters =
                            if (searchActive) {
                                filterChaptersByQuery(syncedActiveChapters, query)
                            } else {
                                emptyList()
                            }
                        val searchChapterRows =
                            if (searchActive) {
                                ChapterRowUiModelMapper.mapList(searchChapters)
                            } else {
                                emptyList()
                            }
                        ChapterUiSnapshot(
                            snapshot = syncedSnapshot,
                            isSearching = searchActive,
                            searchChapters = searchChapters,
                            searchChapterRows = searchChapterRows,
                        )
                    }
                }
                .distinctUntilChanged()
                .collectLatest { uiSnapshot ->
                    if (uiSnapshot.snapshot.shouldClearFilteredScanlators) {
                        val dbManga = getDbManga()
                        if (dbManga != null && !dbManga.filtered_scanlators.isNullOrEmpty()) {
                            dbManga.filtered_scanlators = null
                            mangaRepository.updateManga(dbManga)
                        }
                    }
                    _state.update { current ->
                        current.copy(
                            chapterState = uiSnapshot.snapshot.chapterState,
                            isSearching = uiSnapshot.isSearching,
                            searchChapters = uiSnapshot.searchChapters,
                            searchChapterRows = uiSnapshot.searchChapterRows,
                            estimatedMissingChapters = uiSnapshot.snapshot.estimatedMissingChapters,
                        )
                    }
                }
        }
    }

    override fun deleteChapters(
        chapterItems: List<ChapterItem>,
        isEverything: Boolean,
        canUndo: Boolean,
    ) {
        launchConfirmed {
            val dbManga = getDbManga() ?: return@launchConfirmed
            if (chapterItems.isNotEmpty()) {
                val delete: suspend () -> Unit = {
                    if (isEverything) {
                        downloadManager.deleteManga(dbManga)
                    } else {
                        downloadManager.deleteChapters(
                            dbManga,
                            chapterItems.map { it.chapter.toDbChapter() },
                        )
                        val localDbChapters = chapterItems.mapNotNull {
                            if (it.chapter.isLocalSource()) it.chapter.toDbChapter() else null
                        }
                        if (localDbChapters.isNotEmpty()) {
                            chapterRepository.deleteChapters(localDbChapters)
                        }
                    }
                    updateRemovedDownload(chapterItems)
                }
                if (canUndo) {
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            messageRes = R.string.deleted_downloads,
                            actionLabelRes = R.string.undo,
                            action = {},
                            dismissAction = { launchConfirmed { delete() } },
                            snackBarColor = getSnackbarColor(),
                        ),
                    )
                } else {
                    delete()
                }
            } else {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.no_chapters_to_delete,
                        snackBarColor = getSnackbarColor(),
                    ),
                )
            }
        }
    }

    override fun createMangaFolder() {
        scope.launchIO { getDbManga()?.let { downloadManager.createMangaFolder(it) } }
    }

    override fun markPreviousChapters(chapterItem: ChapterItem, read: Boolean) {
        val current = _state.value
        val chapterList =
            if (current.isSearching) {
                current.searchChapters
            } else {
                current.chapterState.activeChapters
            }

        val result = chapterUseCases.markPreviousChapters(chapterItem, chapterList, read)
        if (result != null) {
            val (chaptersToMark, action) = result
            markChapters(chaptersToMark, action)
        }
    }

    override fun markChapters(
        chapterItems: List<ChapterItem>,
        markAction: ChapterMarkActions,
        skipSync: Boolean,
    ) {
        scope.launchIO {
            val manga = getDbManga() ?: return@launchIO
            val updatedChapterList =
                if (
                    markAction is ChapterMarkActions.PreviousRead ||
                        markAction is ChapterMarkActions.PreviousUnread
                ) {
                    when (manga.sortDescending(mangaDetailsPreferences)) {
                        true -> chapterItems
                        false ->
                            (markAction as? ChapterMarkActions.PreviousRead)?.altChapters
                                ?: (markAction as ChapterMarkActions.PreviousUnread).altChapters
                    }
                } else {
                    chapterItems
                }

            val nameRes =
                when (markAction) {
                    is ChapterMarkActions.Bookmark -> R.string.bookmarked
                    is ChapterMarkActions.UnBookmark -> R.string.removed_bookmark
                    is ChapterMarkActions.Read -> R.string.marked_as_read
                    is ChapterMarkActions.PreviousRead -> R.string.marked_as_read
                    is ChapterMarkActions.PreviousUnread -> R.string.marked_as_unread
                    is ChapterMarkActions.Unread -> R.string.marked_as_unread
                }

            chapterUseCases.markChapters(markAction, updatedChapterList)

            suspend fun finalizeChapters() {
                if (
                    markAction is ChapterMarkActions.Read ||
                        markAction is ChapterMarkActions.PreviousRead
                ) {
                    if (preferences.removeAfterMarkedAsRead().get()) {
                        // Do not delete bookmarked chapters.
                        deleteChapters(
                            updatedChapterList.mapNotNull {
                                if (it.chapter.canDeleteChapter()) ChapterItem(chapter = it.chapter)
                                else null
                            },
                            updatedChapterList.size == _state.value.chapterState.allChapters.size,
                        )
                    }
                    // Update tracking with the highest marked chapter number.
                    updatedChapterList
                        .maxByOrNull { it.chapter.chapterNumber.toInt() }
                        ?.let {
                            try {
                                updateTrackChapterMarkedAsRead(
                                    it.chapter.toDbChapter(),
                                    mangaId,
                                )
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                TimberKt.e(e) {
                                    "Failed to update track chapter marked as read"
                                }
                                scope.launchIO {
                                    appSnackbarManager.showSnackbar(
                                        SnackbarState(
                                            messageRes = R.string.error_updating_tracked_chapter_,
                                            message = e.message.orEmpty(),
                                            snackBarColor = getSnackbarColor(),
                                        ),
                                    )
                                }
                            }
                        }
                }

                chapterUseCases.markChaptersRemote(
                    markAction,
                    manga.uuid(),
                    updatedChapterList,
                    skipSync,
                )
            }

            if (markAction.canUndo) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = nameRes,
                        actionLabelRes = R.string.undo,
                        action = {
                            launchConfirmed {
                                val originalDbChapters = updatedChapterList.map {
                                    it.chapter.toDbChapter()
                                }
                                chapterRepository.updateChaptersProgress(originalDbChapters)
                            }
                        },
                        dismissAction = { launchConfirmed { finalizeChapters() } },
                        snackBarColor = getSnackbarColor(),
                    ),
                )
            } else {
                finalizeChapters()
            }
        }
    }

    override fun onChapterUiAction(action: ChapterUiAction) {
        when (action) {
            is ChapterUiAction.Open -> openChapter(action.chapterId)
            is ChapterUiAction.Bookmark -> {
                val chapterItem =
                    findChapterItem(action.chapterId)
                        ?: run {
                            TimberKt.w { "Chapter ${action.chapterId} not found for Bookmark" }
                            return
                        }
                val markAction =
                    if (action.bookmarked) ChapterMarkActions.Bookmark(true)
                    else ChapterMarkActions.UnBookmark(true)
                markChapters(listOf(chapterItem), markAction)
            }
            is ChapterUiAction.MarkRead -> {
                val chapterItem =
                    findChapterItem(action.chapterId)
                        ?: run {
                            TimberKt.w { "Chapter ${action.chapterId} not found for MarkRead" }
                            return
                        }
                val markAction =
                    if (action.read) ChapterMarkActions.Read(true)
                    else ChapterMarkActions.Unread(true)
                markChapters(listOf(chapterItem), markAction)
            }
            is ChapterUiAction.Download -> {
                val chapterItem =
                    findChapterItem(action.chapterId)
                        ?: run {
                            TimberKt.w { "Chapter ${action.chapterId} not found for Download" }
                            return
                        }
                downloadChapters(listOf(chapterItem), action.action)
            }
            is ChapterUiAction.OpenInBrowser -> openChapterInWebView(action.chapterId)
            is ChapterUiAction.OpenComment -> {
                val chapterItem =
                    findChapterItem(action.chapterId)
                        ?: run {
                            TimberKt.w { "Chapter ${action.chapterId} not found for OpenComment" }
                            return
                        }
                openComment(chapterItem.chapter.mangaDexChapterId)
            }
            is ChapterUiAction.BlockScanlator -> blockScanlator(action.type, action.scanlator)
            is ChapterUiAction.MarkPrevious -> {
                val chapterItem =
                    findChapterItem(action.chapterId)
                        ?: run {
                            TimberKt.w { "Chapter ${action.chapterId} not found for MarkPrevious" }
                            return
                        }
                markPreviousChapters(chapterItem, action.read)
            }
        }
    }

    override fun openChapter(chapterId: Long) {
        if (openChapterJob?.isActive == true) return
        openChapterJob = scope.launchIO {
            when (val result = chapterUseCases.openChapter(mangaId, chapterId)) {
                is OpenChapterUseCase.OpenResult.Success -> {
                    emitUiEvent(MangaUiEvent.OpenReader(result.manga, result.chapter))
                }
                is OpenChapterUseCase.OpenResult.UnsupportedScanlator -> {
                    emitUiEvent(
                        MangaUiEvent.ShowNotice(
                            UiText.StringResource(
                                R.string.scanlator_not_supported_try_webview,
                                result.scanlator,
                            ),
                        ),
                    )
                }
                is OpenChapterUseCase.OpenResult.ChapterUnavailable -> {
                    emitUiEvent(
                        MangaUiEvent.ShowNotice(
                            UiText.StringResource(R.string.chapter_not_available),
                        ),
                    )
                }
            }
        }
    }

    override fun openNextUnreadChapter() {
        val chapterId = _state.value.chapterState.nextUnreadChapter.simpleChapter?.id ?: return
        openChapter(chapterId)
    }

    override fun openChapterInWebView(chapterId: Long) {
        scope.launchIO {
            val chapter =
                findChapterItem(chapterId)?.chapter
                    ?: run {
                        TimberKt.w { "Chapter $chapterId not found for OpenInBrowser" }
                        return@launchIO
                    }
            if (chapter.isUnavailable) {
                emitUiEvent(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
            } else {
                try {
                    val url = getChapterUrl(chapter)
                    emitUiEvent(MangaUiEvent.OpenWebView(url = url, title = chapter.name))
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    TimberKt.e(e) { "Failed to resolve chapter URL for chapter $chapterId" }
                    emitUiEvent(
                        MangaUiEvent.ShowNotice(
                            UiText.StringResource(R.string.chapter_not_available),
                        ),
                    )
                }
            }
        }
    }

    override fun openComment(chapterId: String) {
        scope.launchIO {
            when (!isOnline()) {
                true ->
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            messageRes = R.string.no_network_connection,
                            snackBarColor = getSnackbarColor(),
                        ),
                    )

                false -> {
                    setRefreshing(true)
                    val threadId =
                        try {
                            sourceManager.mangaDex
                                .getChapterCommentId(chapterId)
                                .onErr { TimberKt.e { it.message() } }
                                .getOrElse { null }
                        } finally {
                            setRefreshing(false)
                        }
                    if (threadId == null) {
                        appSnackbarManager.showSnackbar(
                            SnackbarState(
                                messageRes = R.string.comments_unavailable,
                                snackBarColor = getSnackbarColor(),
                            ),
                        )
                    } else {
                        val url = MdConstants.forumUrl + threadId
                        emitUiEvent(
                            MangaUiEvent.OpenWebView(
                                url = url,
                                title = preferences.context.getString(R.string.comments),
                            ),
                        )
                    }
                }
            }
        }
    }

    override fun downloadChapters(chapterItems: List<ChapterItem>, downloadAction: DownloadAction) {
        scope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            val currentChapterState = _state.value.chapterState
            val allChapterSize = currentChapterState.allChapters.size
            when (downloadAction) {
                is DownloadAction.ImmediateDownload -> {
                    val item = chapterItems.firstOrNull() ?: return@launchIO
                    if (!validateSingleDownloadOrNotify(item)) return@launchIO
                    addToLibrarySnack()
                    downloadManager.startDownloadNow(item.chapter.toDbChapter())
                }

                is DownloadAction.DownloadAll -> {
                    val eligibleChapters =
                        currentChapterState.activeChapters.mapNotNull {
                            if (
                                !it.isDownloaded &&
                                    chapterUseCases.validateChapterDownload(
                                        it.chapter.scanlator,
                                        it.chapter.isUnavailable,
                                    ) is ValidateChapterDownloadUseCase.DownloadEligibility.Eligible
                            ) {
                                it.chapter.toDbChapter()
                            } else {
                                null
                            }
                        }
                    if (eligibleChapters.isEmpty()) return@launchIO
                    addToLibrarySnack()
                    downloadManager.downloadChapters(dbManga, eligibleChapters)
                }

                is DownloadAction.Download -> {
                    if (chapterItems.size == 1) {
                        if (!validateSingleDownloadOrNotify(chapterItems[0])) return@launchIO
                    }
                    val eligibleChapters = chapterItems.mapNotNull {
                        if (
                            !it.isDownloaded &&
                                chapterUseCases.validateChapterDownload(
                                    it.chapter.scanlator,
                                    it.chapter.isUnavailable,
                                ) is ValidateChapterDownloadUseCase.DownloadEligibility.Eligible
                        ) {
                            it.chapter.toDbChapter()
                        } else {
                            null
                        }
                    }
                    if (eligibleChapters.isEmpty()) return@launchIO
                    addToLibrarySnack()
                    downloadManager.downloadChapters(dbManga, eligibleChapters)
                }

                is DownloadAction.DownloadNextUnread -> {
                    val filteredChapters =
                        currentChapterState.activeChapters
                            .asSequence()
                            .filter {
                                !it.chapter.read &&
                                    it.isNotDownloaded &&
                                    chapterUseCases.validateChapterDownload(
                                        it.chapter.scanlator,
                                        it.chapter.isUnavailable,
                                    ) is ValidateChapterDownloadUseCase.DownloadEligibility.Eligible
                            }
                            .sortedWith(chapterSort.sortComparator(dbManga, true))
                            .take(downloadAction.numberToDownload)
                            .map { it.chapter.toDbChapter() }
                            .toList()
                    if (filteredChapters.isEmpty()) return@launchIO
                    downloadManager.downloadChapters(dbManga, filteredChapters)
                }

                is DownloadAction.DownloadUnread -> {
                    val filteredChapters =
                        currentChapterState.activeChapters.mapNotNull {
                            if (
                                !it.chapter.read &&
                                    !it.isDownloaded &&
                                    chapterUseCases.validateChapterDownload(
                                        it.chapter.scanlator,
                                        it.chapter.isUnavailable,
                                    ) is ValidateChapterDownloadUseCase.DownloadEligibility.Eligible
                            ) {
                                it.chapter.toDbChapter()
                            } else {
                                null
                            }
                        }
                    if (filteredChapters.isEmpty()) return@launchIO
                    downloadManager.downloadChapters(dbManga, filteredChapters)
                }

                is DownloadAction.Remove ->
                    deleteChapters(chapterItems, chapterItems.size == allChapterSize)

                is DownloadAction.RemoveAll ->
                    deleteChapters(
                        currentChapterState.activeChapters,
                        currentChapterState.activeChapters.size == allChapterSize,
                        true,
                    )

                is DownloadAction.RemoveRead -> {
                    val filteredChapters =
                        currentChapterState.activeChapters.filter {
                            it.chapter.read && it.isDownloaded
                        }
                    deleteChapters(filteredChapters, filteredChapters.size == allChapterSize, true)
                }

                is DownloadAction.Cancel ->
                    deleteChapters(chapterItems, chapterItems.size == allChapterSize)
            }
        }
    }

    override fun onSearch(searchQuery: String?) {
        _searchQuery.value = searchQuery
    }

    override fun changeSortOption(sortOption: SortOption?) {
        _mangaFilterState.update { current ->
            val base = current ?: MangaFilterState()
            base.copy(sortOption = sortOption, forceGlobalSort = sortOption == null)
        }
        queueFilterPersist()
    }

    override fun changeFilterOption(filterOption: MangaConstants.ChapterDisplayOptions?) {
        // Update UI state optimistically.
        if (filterOption != null) {
            _state.update { current ->
                current.copy(
                    chapterState =
                        current.chapterState.copy(
                            chapterFilter =
                                chapterUseCases.calculateChapterFilter(
                                    current.chapterState.chapterFilter,
                                    filterOption,
                                ),
                        ),
                )
            }
        }

        // Accumulate filter changes in local state.
        _mangaFilterState.update { current ->
            val base = current ?: MangaFilterState()

            if (filterOption == null) {
                base.copy(
                    readFilter = null,
                    downloadedFilter = null,
                    bookmarkedFilter = null,
                    availableFilter = null,
                    hideChapterTitles = null,
                    forceGlobalFilter = true,
                )
            } else {
                fun getTriState(on: Int, off: Int): Int =
                    when (filterOption.displayState) {
                        ToggleableState.On -> on
                        ToggleableState.Indeterminate -> off
                        else -> Manga.SHOW_ALL
                    }

                when (filterOption.displayType) {
                    MangaConstants.ChapterDisplayType.All ->
                        base.copy(
                            readFilter = Manga.SHOW_ALL,
                            bookmarkedFilter = Manga.SHOW_ALL,
                            downloadedFilter = Manga.SHOW_ALL,
                            availableFilter = Manga.SHOW_ALL,
                            forceGlobalFilter = false,
                        )

                    MangaConstants.ChapterDisplayType.Unread ->
                        base.copy(
                            readFilter =
                                getTriState(Manga.CHAPTER_SHOW_UNREAD, Manga.CHAPTER_SHOW_READ),
                            forceGlobalFilter = false,
                        )

                    MangaConstants.ChapterDisplayType.Bookmarked ->
                        base.copy(
                            bookmarkedFilter =
                                getTriState(
                                    Manga.CHAPTER_SHOW_BOOKMARKED,
                                    Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
                                ),
                            forceGlobalFilter = false,
                        )

                    MangaConstants.ChapterDisplayType.Downloaded ->
                        base.copy(
                            downloadedFilter =
                                getTriState(
                                    Manga.CHAPTER_SHOW_DOWNLOADED,
                                    Manga.CHAPTER_SHOW_NOT_DOWNLOADED,
                                ),
                            forceGlobalFilter = false,
                        )

                    MangaConstants.ChapterDisplayType.Available ->
                        base.copy(
                            availableFilter =
                                getTriState(
                                    Manga.CHAPTER_SHOW_AVAILABLE,
                                    Manga.CHAPTER_SHOW_UNAVAILABLE,
                                ),
                            forceGlobalFilter = false,
                        )

                    MangaConstants.ChapterDisplayType.HideTitles ->
                        base.copy(
                            hideChapterTitles = filterOption.displayState == ToggleableState.On,
                            forceGlobalFilter = false,
                        )
                }
            }
        }

        // Queue debounced DB write.
        queueFilterPersist()
    }

    override fun changeScanlatorOption(scanlatorOption: MangaConstants.ScanlatorOption?) {
        scope.launchIO {
            val manga = getDbManga() ?: return@launchIO
            val dbScanlators = ChapterUtil.getScanlators(manga.filtered_scanlators).toSet()

            _mangaFilterState.update { current ->
                val base = current ?: MangaFilterState()
                val updatedScanlators =
                    if (scanlatorOption != null) {
                        val effective = (base.scanlators ?: dbScanlators).toMutableSet()
                        when (scanlatorOption.disabled) {
                            true -> effective.add(scanlatorOption.name)
                            false -> effective.remove(scanlatorOption.name)
                        }
                        effective.toSet()
                    } else {
                        emptySet()
                    }
                base.copy(scanlators = updatedScanlators)
            }
            queueFilterPersist()
        }
    }

    override fun changeLanguageOption(languageOptions: MangaConstants.LanguageOption?) {
        scope.launchIO {
            val manga = getDbManga() ?: return@launchIO
            val dbLanguages = ChapterUtil.getLanguages(manga.filtered_language).toSet()

            _mangaFilterState.update { current ->
                val base = current ?: MangaFilterState()
                val updatedLanguages =
                    if (languageOptions != null) {
                        val effective = (base.languages ?: dbLanguages).toMutableSet()
                        when (languageOptions.disabled) {
                            true -> effective.add(languageOptions.name)
                            false -> effective.remove(languageOptions.name)
                        }
                        effective.toSet()
                    } else {
                        emptySet()
                    }
                base.copy(languages = updatedLanguages)
            }
            queueFilterPersist()
        }
    }

    override fun setGlobalOption(option: MangaConstants.SetGlobal) {
        scope.launchIO {
            val manga = getDbManga() ?: return@launchIO
            _mangaFilterState.value?.applyToManga(manga, mangaDetailsPreferences)
            when (option) {
                MangaConstants.SetGlobal.Sort -> {
                    mangaDetailsPreferences.sortChapterOrder().set(manga.sorting)
                    mangaDetailsPreferences.chaptersDescAsDefault().set(manga.sortDescending)
                    manga.setSortToGlobal()
                }

                MangaConstants.SetGlobal.Filter -> {
                    mangaDetailsPreferences.filterChapterByRead().set(manga.readFilter)
                    mangaDetailsPreferences.filterChapterByDownloaded().set(manga.downloadedFilter)
                    mangaDetailsPreferences.filterChapterByBookmarked().set(manga.bookmarkedFilter)
                    mangaDetailsPreferences
                        .hideChapterTitlesByDefault()
                        .set(manga.hideChapterTitles)
                    mangaDetailsPreferences.filterChapterByAvailable().set(manga.availableFilter)
                    manga.setFilterToGlobal()
                }
            }
            mangaRepository.updateChapterFlags(manga)
            mangaRepository.updateScanlatorFilter(manga)
            mangaRepository.updateLanguageFilter(manga)
            pendingFilterPersist.set(false)
            _mangaFilterState.value = null
        }
    }

    override fun blockScanlator(blockType: MangaConstants.BlockType, name: String) {
        scope.launchIO {
            mangaUseCases.blockScanlator.block(blockType, name, this)
            appSnackbarManager.showSnackbar(
                SnackbarState(
                    messageRes = R.string.globally_blocked_group_,
                    message = name,
                    actionLabelRes = R.string.undo,
                    action = {
                        launchConfirmed {
                            mangaUseCases.blockScanlator.unblock(blockType, name)
                        }
                    },
                    snackBarColor = getSnackbarColor(),
                ),
            )
        }
    }

    override fun clearRemovedChapters() {
        scope.launchIO { _state.update { it.copy(removedChapters = emptyList()) } }
    }

    override suspend fun handleRemovedChapters(
        chapterIdsRemoved: List<Long>,
        isUnmerging: Boolean,
    ) {
        val removedIdSet = chapterIdsRemoved.toSet()
        val removedChapters =
            _state.value.chapterState.allChapters.filter {
                it.chapter.id in removedIdSet && it.isDownloaded
            }

        if (removedChapters.isEmpty()) return

        if (!isUnmerging) {
            when (preferences.deleteRemovedChapters().get()) {
                2 -> deleteChapters(removedChapters)
                1 -> Unit
                else -> {
                    _state.update { it.copy(removedChapters = removedChapters.toList()) }
                }
            }
        } else if (!libraryPreferences.enableLocalChapters().get()) {
            val mergeRemoved =
                removedChapters
                    .filter { it.chapter.isMergedChapter() }
                    .map { it.chapter.toDbChapter() }

            if (mergeRemoved.isEmpty()) return

            try {
                val dbManga = getDbManga() ?: return
                downloadManager.deleteChapters(dbManga, mergeRemoved)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "Failed to delete chapters for merged manga" }
            }
            chapterRepository.deleteChapters(mergeRemoved)
        }
    }

    override fun syncChaptersReadStatus() {
        scope.launchIO {
            if (
                !mangaDexPreferences.readingSync().get() || !loginHelper.isLoggedIn() || !isOnline()
            ) {
                return@launchIO
            }

            try {
                val dbManga = getDbManga() ?: return@launchIO
                statusHandler.getReadChapterIds(dbManga.uuid()).collect { chapterIds ->
                    val chaptersToMarkRead =
                        _state.value.chapterState.allChapters
                            .asSequence()
                            .filter { !it.chapter.isMergedChapter() }
                            .filter { chapterIds.contains(it.chapter.mangaDexChapterId) }
                            .toList()
                    if (chaptersToMarkRead.isNotEmpty()) {
                        markChapters(
                            chaptersToMarkRead,
                            ChapterMarkActions.Read(),
                            skipSync = true,
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                TimberKt.e(e) { "Error trying to mark chapters read from MangaDex" }
                scope.launchIO {
                    delay(3000)
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            messageRes = R.string.error_syncing_read_chapters_,
                            message = e.message ?: e.toString(),
                            snackBarColor = getSnackbarColor(),
                        ),
                    )
                }
            }
        }
    }

    override fun getChapterUrl(chapter: SimpleChapter): String {
        return chapter.getHttpSource(sourceManager).getChapterUrl(chapter)
    }

    override fun updateChapterListForDownloadState(
        chapterId: Long,
        downloadStatus: Download.State,
        downloadProgress: Int,
        chapters: List<ChapterItem>,
    ): List<ChapterItem> {
        val index = chapters.indexOfFirst { it.chapter.id == chapterId }
        return if (index >= 0) {
            val updatedChapter =
                chapters[index].copy(
                    downloadState = downloadStatus,
                    downloadProgress = downloadProgress,
                )
            buildList {
                addAll(chapters)
                set(index, updatedChapter)
            }
        } else {
            chapters
        }
    }

    private fun queueFilterPersist() {
        pendingFilterPersist.set(true)
        _persistFilterChannel.trySend(Unit)
    }

    private suspend fun persistPendingFilters() {
        if (!pendingFilterPersist.compareAndSet(true, false)) return
        val manga = getDbManga() ?: return
        val filterState = _mangaFilterState.value ?: return

        filterState.applyToManga(manga, mangaDetailsPreferences)

        mangaRepository.updateManga(manga)
        mangaRepository.updateChapterFlags(manga)
        mangaRepository.updateScanlatorFilter(manga)
        mangaRepository.updateLanguageFilter(manga)
    }

    private fun observeDownloads() {
        scope.launchIO {
            merge(
                    downloadManager.statusFlow().filter { it.mangaItem.id == mangaId },
                    downloadManager.progressFlow().filter { it.mangaItem.id == mangaId }.conflate(),
                )
                .catch { error -> TimberKt.e(error) }
                .collect { updateDownloadState(it) }
        }
    }

    private suspend fun updateDownloadState(download: Download) {
        if (download.status == Download.State.ERROR && download.errorMessage != null) {
            appSnackbarManager.showSnackbar(
                SnackbarState(
                    message = download.errorMessage,
                    snackBarColor = getSnackbarColor(),
                ),
            )
        }
        val chapterId = download.chapterItem.id
        _liveDownloadStates.update { current ->
            current + (chapterId to (download.status to download.progress))
        }
        val mappedDownloadState = download.status.toChapterDownloadState()
        _state.update { current ->
            current.copy(
                chapterState =
                    current.chapterState.copy(
                        allChapters =
                            updateChapterListForDownloadState(
                                chapterId = chapterId,
                                downloadStatus = download.status,
                                downloadProgress = download.progress,
                                chapters = current.chapterState.allChapters,
                            ),
                        activeChapters =
                            updateChapterListForDownloadState(
                                chapterId = chapterId,
                                downloadStatus = download.status,
                                downloadProgress = download.progress,
                                chapters = current.chapterState.activeChapters,
                            ),
                        activeChapterRows =
                            updateChapterRowListForDownloadState(
                                chapterId = chapterId,
                                downloadState = mappedDownloadState,
                                downloadProgress = download.progress,
                                rows = current.chapterState.activeChapterRows,
                            ),
                    ),
                searchChapters =
                    if (current.isSearching) {
                        updateChapterListForDownloadState(
                            chapterId = chapterId,
                            downloadStatus = download.status,
                            downloadProgress = download.progress,
                            chapters = current.searchChapters,
                        )
                    } else {
                        current.searchChapters
                    },
                searchChapterRows =
                    if (current.isSearching) {
                        updateChapterRowListForDownloadState(
                            chapterId = chapterId,
                            downloadState = mappedDownloadState,
                            downloadProgress = download.progress,
                            rows = current.searchChapterRows,
                        )
                    } else {
                        current.searchChapterRows
                    },
            )
        }
    }

    private fun applyLiveDownloadStates(
        chapters: List<ChapterItem>,
        liveStates: Map<Long, Pair<Download.State, Int>>,
    ): List<ChapterItem> {
        if (liveStates.isEmpty()) return chapters
        var changed = false
        val updated = chapters.map { item ->
            val live = liveStates[item.chapter.id] ?: return@map item
            val (status, progress) = live
            if (item.downloadState == status && item.downloadProgress == progress) {
                item
            } else {
                changed = true
                item.copy(downloadState = status, downloadProgress = progress)
            }
        }
        return if (changed) updated else chapters
    }

    private fun updateChapterRowListForDownloadState(
        chapterId: Long,
        downloadState: ChapterDownloadState,
        downloadProgress: Int,
        rows: List<ChapterRowUiModel>,
    ): List<ChapterRowUiModel> {
        val index = rows.indexOfFirst { it.id == chapterId }
        return if (index >= 0) {
            val updatedRow =
                rows[index].copy(
                    downloadState = downloadState,
                    downloadProgress = downloadProgress,
                )
            buildList {
                addAll(rows)
                set(index, updatedRow)
            }
        } else {
            rows
        }
    }

    private fun updateRemovedDownload(chapterItems: List<ChapterItem>) {
        val removedIds = chapterItems.mapTo(HashSet(chapterItems.size)) { it.chapter.id }
        if (removedIds.isEmpty()) return
        _liveDownloadStates.update { current ->
            current + removedIds.associateWith { Download.State.NOT_DOWNLOADED to 0 }
        }
        _state.update { current ->
            current.copy(
                chapterState =
                    current.chapterState.copy(
                        allChapters =
                            resetChapterListDownloadState(
                                removedIds,
                                current.chapterState.allChapters,
                            ),
                        activeChapters =
                            resetChapterListDownloadState(
                                removedIds,
                                current.chapterState.activeChapters,
                            ),
                        activeChapterRows =
                            resetChapterRowListDownloadState(
                                removedIds,
                                current.chapterState.activeChapterRows,
                            ),
                    ),
                searchChapters =
                    if (current.isSearching) {
                        resetChapterListDownloadState(removedIds, current.searchChapters)
                    } else {
                        current.searchChapters
                    },
                searchChapterRows =
                    if (current.isSearching) {
                        resetChapterRowListDownloadState(removedIds, current.searchChapterRows)
                    } else {
                        current.searchChapterRows
                    },
            )
        }
    }

    private fun resetChapterListDownloadState(
        removedIds: Set<Long>,
        chapters: List<ChapterItem>,
    ): List<ChapterItem> {
        var changed = false
        val updated = chapters.map { item ->
            if (item.chapter.id in removedIds) {
                changed = true
                item.copy(
                    downloadState = Download.State.NOT_DOWNLOADED,
                    downloadProgress = 0,
                )
            } else {
                item
            }
        }
        return if (changed) updated else chapters
    }

    private fun resetChapterRowListDownloadState(
        removedIds: Set<Long>,
        rows: List<ChapterRowUiModel>,
    ): List<ChapterRowUiModel> {
        var changed = false
        val updated = rows.map { row ->
            if (row.id in removedIds) {
                changed = true
                row.copy(downloadState = ChapterDownloadState.None, downloadProgress = 0)
            } else {
                row
            }
        }
        return if (changed) updated else rows
    }

    private suspend fun validateSingleDownloadOrNotify(item: ChapterItem): Boolean {
        return when (
            val eligibility =
                chapterUseCases.validateChapterDownload(
                    item.chapter.scanlator,
                    item.chapter.isUnavailable,
                )
        ) {
            is ValidateChapterDownloadUseCase.DownloadEligibility.Eligible -> true
            is ValidateChapterDownloadUseCase.DownloadEligibility.UnsupportedGroup -> {
                emitUiEvent(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(
                            R.string.scanlator_not_supported_try_webview,
                            eligibility.groupName,
                        ),
                    ),
                )
                false
            }
            is ValidateChapterDownloadUseCase.DownloadEligibility.Unavailable -> {
                emitUiEvent(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
                false
            }
        }
    }

    private fun addToLibrarySnack() {
        scope.launchIO {
            if (!isInLibrary()) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.add_to_library,
                        actionLabelRes = R.string.add,
                        action = onAddToLibrary,
                        snackBarColor = getSnackbarColor(),
                    ),
                )
            }
        }
    }

    private fun findChapterItem(chapterId: Long): ChapterItem? {
        val current = _state.value
        return current.chapterState.activeChapters.firstOrNull { it.chapter.id == chapterId }
            ?: current.searchChapters.firstOrNull { it.chapter.id == chapterId }
            ?: current.chapterState.allChapters.firstOrNull { it.chapter.id == chapterId }
    }

    private fun filterChaptersByQuery(
        chapters: List<ChapterItem>,
        searchQuery: String,
    ): List<ChapterItem> {
        return chapters.filter {
            it.chapter.chapterTitle.contains(searchQuery, true) ||
                it.chapter.scanlator.contains(searchQuery, true) ||
                it.chapter.name.contains(searchQuery, true)
        }
    }

    private fun getChapterDisplay(manga: Manga): MangaConstants.ChapterDisplay {
        val read =
            when (manga.readFilter(mangaDetailsPreferences)) {
                Manga.CHAPTER_SHOW_UNREAD -> ToggleableState.On
                Manga.CHAPTER_SHOW_READ -> ToggleableState.Indeterminate
                else -> ToggleableState.Off
            }
        val bookmark =
            when (manga.bookmarkedFilter(mangaDetailsPreferences)) {
                Manga.CHAPTER_SHOW_BOOKMARKED -> ToggleableState.On
                Manga.CHAPTER_SHOW_NOT_BOOKMARKED -> ToggleableState.Indeterminate
                else -> ToggleableState.Off
            }
        val downloaded =
            when (manga.downloadedFilter(mangaDetailsPreferences)) {
                Manga.CHAPTER_SHOW_DOWNLOADED -> ToggleableState.On
                Manga.CHAPTER_SHOW_NOT_DOWNLOADED -> ToggleableState.Indeterminate
                else -> ToggleableState.Off
            }
        val hideTitle =
            when (manga.hideChapterTitle(mangaDetailsPreferences)) {
                true -> ToggleableState.On
                else -> ToggleableState.Off
            }
        val available =
            when (manga.availableFilter(mangaDetailsPreferences)) {
                Manga.CHAPTER_SHOW_AVAILABLE -> ToggleableState.On
                Manga.CHAPTER_SHOW_UNAVAILABLE -> ToggleableState.Indeterminate
                else -> ToggleableState.Off
            }

        val all =
            read == ToggleableState.Off &&
                bookmark == ToggleableState.Off &&
                downloaded == ToggleableState.Off &&
                available == ToggleableState.Off

        val matchesDefaults = mangaFilterMatchesDefault(manga)

        return MangaConstants.ChapterDisplay(
            showAll = all,
            unread = read,
            downloaded = downloaded,
            bookmarked = bookmark,
            hideChapterTitles = hideTitle,
            available = available,
            matchesGlobalDefaults = matchesDefaults,
        )
    }

    private fun getChapterScanlatorFilter(
        mangaItem: MangaItem,
        allScanlators: Set<String>,
    ): MangaConstants.ScanlatorFilter {
        val scanlatorSet = mangaItem.filteredScanlators.toSet()
        val scanlatorOptions =
            allScanlators
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
                .map { scanlator ->
                    MangaConstants.ScanlatorOption(
                        name = scanlator,
                        disabled = scanlator in scanlatorSet,
                    )
                }
                .toList()

        return MangaConstants.ScanlatorFilter(scanlators = scanlatorOptions)
    }

    private fun getChapterLanguageFilter(
        mangaItem: MangaItem,
        allLanguages: Set<String>,
    ): MangaConstants.LanguageFilter {
        val languageSet = mangaItem.filteredLanguage.toSet()
        val languageOptions =
            allLanguages
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
                .map { language ->
                    MangaConstants.LanguageOption(
                        name = language,
                        disabled = language in languageSet,
                    )
                }
                .toList()

        return MangaConstants.LanguageFilter(languages = languageOptions)
    }

    private fun getSortFilter(manga: Manga): MangaConstants.SortFilter {
        val sortOrder = manga.chapterOrder(mangaDetailsPreferences)
        val status =
            when (manga.sortDescending(mangaDetailsPreferences)) {
                true -> SortState.Descending
                false -> SortState.Ascending
            }

        val matchesDefaults = mangaSortMatchesDefault(manga)

        return when (sortOrder) {
            Manga.CHAPTER_SORTING_SOURCE ->
                MangaConstants.SortFilter(
                    sourceOrderSort = status,
                    matchesGlobalDefaults = matchesDefaults,
                )

            Manga.CHAPTER_SORTING_UPLOAD_DATE ->
                MangaConstants.SortFilter(
                    uploadDateSort = status,
                    matchesGlobalDefaults = matchesDefaults,
                )

            else ->
                MangaConstants.SortFilter(
                    smartOrderSort = status,
                    matchesGlobalDefaults = matchesDefaults,
                )
        }
    }

    private fun getNextUnread(
        manga: Manga,
        activeChapters: List<ChapterItem>,
    ): NextUnreadChapter {
        val nextChapter = chapterSort.getNextUnreadChapter(manga, activeChapters)?.chapter
        return nextChapter?.let { chapter ->
            val id =
                if (chapter.lastPageRead > 0) {
                    R.string.continue_reading_
                } else {
                    R.string.start_reading_
                }

            NextUnreadChapter(
                text = UiText.StringResource(id, chapterTextWithVolume(chapter)),
                simpleChapter = chapter,
            )
        } ?: NextUnreadChapter()
    }

    private fun chapterTextWithVolume(chapter: SimpleChapter): String {
        // MangaBall stores "Vol.13" as the volume. The other sources store "13".
        val volume = chapter.volume.removePrefix("Vol.").trim()
        // Only a text like "Ch.69" needs the volume in front. The texts "Vol. 2" and "Special 3" of
        // Weeb Central and the file name of a local chapter are complete.
        val needsVolume = chapter.chapterText.isEmpty() || chapter.chapterText.startsWith("Ch.")
        return if (volume.isNotEmpty() && needsVolume) {
            "Vol. $volume ${chapter.chapterText}".trim()
        } else {
            chapter.chapterText
        }
    }

    private fun mangaSortMatchesDefault(manga: Manga): Boolean {
        return (manga.sortDescending == mangaDetailsPreferences.chaptersDescAsDefault().get() &&
            manga.sorting == mangaDetailsPreferences.sortChapterOrder().get()) ||
            !manga.usesLocalSort
    }

    private fun mangaFilterMatchesDefault(manga: Manga): Boolean {
        return (manga.readFilter == mangaDetailsPreferences.filterChapterByRead().get() &&
            manga.downloadedFilter == mangaDetailsPreferences.filterChapterByDownloaded().get() &&
            manga.bookmarkedFilter == mangaDetailsPreferences.filterChapterByBookmarked().get() &&
            manga.hideChapterTitles ==
                mangaDetailsPreferences.hideChapterTitlesByDefault().get()) &&
            manga.availableFilter == mangaDetailsPreferences.filterChapterByAvailable().get() ||
            !manga.usesLocalFilter
    }

    private suspend fun getDbManga(): Manga? {
        val manga = mangaRepository.getMangaById(mangaId)
        if (manga == null) TimberKt.w { "Manga $mangaId not found in database" }
        return manga
    }

    private fun MangaFilterState.applyToManga(manga: Manga, prefs: MangaDetailsPreferences) {
        if (sortOption != null) {
            sortOption.applyToManga(manga)
        } else if (forceGlobalSort) {
            manga.setSortToGlobal()
        }

        if (forceGlobalFilter) {
            manga.setFilterToGlobal()
        }

        if (readFilter != null) manga.readFilter = readFilter
        if (downloadedFilter != null) manga.downloadedFilter = downloadedFilter
        if (bookmarkedFilter != null) manga.bookmarkedFilter = bookmarkedFilter
        if (availableFilter != null) manga.availableFilter = availableFilter
        if (hideChapterTitles != null) {
            manga.displayMode =
                if (hideChapterTitles) Manga.CHAPTER_DISPLAY_NUMBER else Manga.CHAPTER_DISPLAY_NAME
        }

        val hasFilterOverrides =
            readFilter != null ||
                downloadedFilter != null ||
                bookmarkedFilter != null ||
                availableFilter != null ||
                hideChapterTitles != null

        if (!forceGlobalFilter && hasFilterOverrides) {
            val wasGlobal = !manga.usesLocalFilter
            manga.setFilterToLocal()

            if (wasGlobal) {
                if (readFilter == null) manga.readFilter = prefs.filterChapterByRead().get()
                if (downloadedFilter == null) {
                    manga.downloadedFilter = prefs.filterChapterByDownloaded().get()
                }
                if (bookmarkedFilter == null) {
                    manga.bookmarkedFilter = prefs.filterChapterByBookmarked().get()
                }
                if (availableFilter == null) {
                    manga.availableFilter = prefs.filterChapterByAvailable().get()
                }
                if (hideChapterTitles == null) {
                    manga.displayMode =
                        if (prefs.hideChapterTitlesByDefault().get()) {
                            Manga.CHAPTER_DISPLAY_NUMBER
                        } else {
                            Manga.CHAPTER_DISPLAY_NAME
                        }
                }
            }
        }

        this.scanlators?.let {
            manga.filtered_scanlators =
                if (it.isEmpty()) null else ChapterUtil.getScanlatorString(it)
        }
        this.languages?.let {
            manga.filtered_language = if (it.isEmpty()) null else ChapterUtil.getLanguageString(it)
        }
    }

    private data class MangaFilterState(
        val scanlators: Set<String>? = null,
        val languages: Set<String>? = null,
        val sortOption: SortOption? = null,
        val readFilter: Int? = null,
        val downloadedFilter: Int? = null,
        val bookmarkedFilter: Int? = null,
        val availableFilter: Int? = null,
        val hideChapterTitles: Boolean? = null,
        val forceGlobalSort: Boolean = false,
        val forceGlobalFilter: Boolean = false,
    )

    private data class ComputedChapterSnapshot(
        val chapterState: MangaConstants.MangaScreenChapterState =
            MangaConstants.MangaScreenChapterState(),
        val estimatedMissingChapters: String = "",
        val shouldClearFilteredScanlators: Boolean = false,
    )

    private data class ChapterUiSnapshot(
        val snapshot: ComputedChapterSnapshot,
        val isSearching: Boolean,
        val searchChapters: List<ChapterItem>,
        val searchChapterRows: List<ChapterRowUiModel>,
    )

    private data class ComputedChapterInfo(
        val nextUnread: NextUnreadChapter = NextUnreadChapter(),
        val missingChapters: MissingChapterHolder = MissingChapterHolder(),
        val activeChapters: List<ChapterItem> = emptyList(),
        val activeChapterRows: List<ChapterRowUiModel> = emptyList(),
        val allChapters: List<ChapterItem> = emptyList(),
        val allScanlators: Set<String> = emptySet(),
        val allUploaders: Set<String> = emptySet(),
        val allSources: Set<String> = emptySet(),
        val allLanguages: Set<String> = emptySet(),
    )
}
