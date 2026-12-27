package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import android.graphics.BitmapFactory
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.getOrThrow
import com.github.michaelbull.result.onErr
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.canDeleteChapter
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.getHttpSource
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.ui.reader.chapter.ReaderChapterItem
import eu.kanade.tachiyomi.ui.reader.domain.GetNavigationRegionsUseCase
import eu.kanade.tachiyomi.ui.reader.domain.ResolveChapterNavTargetUseCase
import eu.kanade.tachiyomi.ui.reader.domain.ResolveChapterTransitionUiModelUseCase
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.ui.reader.loader.DownloadPageLoader
import eu.kanade.tachiyomi.ui.reader.loader.ReaderPreloadController
import eu.kanade.tachiyomi.ui.reader.loader.ReaderPreloadControllerImpl
import eu.kanade.tachiyomi.ui.reader.model.ChapterNavTarget
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapterTransitionState
import eu.kanade.tachiyomi.ui.reader.model.ReaderNavCommand
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderUiItem
import eu.kanade.tachiyomi.ui.reader.model.ReaderViewerPreferences
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.model.withLivePreloadStates
import eu.kanade.tachiyomi.ui.reader.settings.OrientationType
import eu.kanade.tachiyomi.ui.reader.settings.PageLayout
import eu.kanade.tachiyomi.ui.reader.settings.ReadingModeType
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.navigation.DisabledNavigation
import eu.kanade.tachiyomi.ui.reader.viewer.webtoon.ReaderPreloadEngine
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.syncChaptersWithSource
import eu.kanade.tachiyomi.util.chapter.updateTrackChapterRead
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.sharedCacheDir
import eu.kanade.tachiyomi.util.system.withIOContext
import eu.kanade.tachiyomi.util.system.withUIContext
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.chapter.ChapterItem as DomainChapterItem
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.manga.defaultReaderType
import org.nekomanga.domain.manga.displayTitle
import org.nekomanga.domain.manga.isLongStrip
import org.nekomanga.domain.manga.orientationType
import org.nekomanga.domain.manga.readingModeType
import org.nekomanga.domain.manga.toManga
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.domain.manga.uuid
import org.nekomanga.domain.network.message
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.reader.NavigationRegionUiModel
import org.nekomanga.presentation.screens.reader.ReaderChapterRowUiModel
import org.nekomanga.presentation.screens.reader.ReaderSettingsAction
import org.nekomanga.presentation.screens.reader.ReaderSettingsUiState
import org.nekomanga.presentation.screens.reader.toReaderChapterRowUiModel
import org.nekomanga.presentation.screens.reader.viewer.ChapterTransitionUiModel
import org.nekomanga.usecases.chapters.ParseChapterNameUseCase
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/** Presenter used by the activity to perform background operations. */
class ReaderViewModel
@JvmOverloads
constructor(
    private val savedState: SavedStateHandle,
    private val appDatabase: AppDatabase = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val historyRepository: HistoryRepository = Injekt.get(),
    private val readingHistoryStatRepository: ReadingHistoryStatRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val trackRepository: TrackRepository = Injekt.get(),
    private val sourceManager: SourceManager = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val coverCache: CoverCache = Injekt.get(),
    private val preferences: PreferencesHelper = Injekt.get(),
    private val mangaDexPreferences: MangaDexPreferences = Injekt.get(),
    private val readerPreferences: ReaderPreferences = Injekt.get(),
    private val securityPreferences: SecurityPreferences = Injekt.get(),
    private val chapterItemFilter: ChapterItemFilter = Injekt.get(),
    private val storageManager: StorageManager = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val parseChapterName: ParseChapterNameUseCase by injectLazy()
    private val getNavigationRegionsUseCase: GetNavigationRegionsUseCase =
        GetNavigationRegionsUseCase()

    private val mutableState =
        MutableStateFlow(State(viewerPreferences = getInitialViewerPreferences()))
    val state = mutableState.asStateFlow()

    private val _readerSettingsUiState = MutableStateFlow(getInitialReaderSettingsUiState())
    val readerSettingsUiState: StateFlow<ReaderSettingsUiState> =
        _readerSettingsUiState.asStateFlow()

    init {
        observeViewerPreferences()
        observeTransitionTargetStates()
        observeReaderSettings()
    }

    private val downloadProvider = DownloadProvider(preferences.context)

    private val eventChannel = Channel<Event>()
    val eventFlow = eventChannel.receiveAsFlow()

    /** Headless unified preload controller for disk prefetching and memory cache warming. */
    val preloadController: ReaderPreloadController by lazy {
        ReaderPreloadControllerImpl(
            context = preferences.context,
            scope = viewModelScope,
            isSplitTallPagesEnabled = { readerPreferences.splitTallImagesReader().get() },
            viewerPreferences = { state.value.viewerPreferences },
            onRequestPreloadChapter = { chapter -> viewModelScope.launch { preload(chapter) } },
        )
    }

    /** Headless preload engine for disk prefetching and memory cache warming in webtoon mode. */
    @Deprecated("Use preloadController instead")
    val webtoonPreloadEngine by lazy {
        ReaderPreloadEngine(
            context = preferences.context,
            scope = viewModelScope,
            isSplitTallPagesEnabled = { readerPreferences.splitTallImagesReader().get() },
            controller = preloadController as? ReaderPreloadControllerImpl,
        )
    }

    private val navigationMutex = Mutex()

    private val viewerFlagsMutex = Mutex()

    private val _navigationCommands = MutableSharedFlow<ReaderNavCommand>(extraBufferCapacity = 64)
    val navigationCommands: SharedFlow<ReaderNavCommand> = _navigationCommands.asSharedFlow()

    private val _transitionState =
        MutableStateFlow<ReaderChapterTransitionState>(ReaderChapterTransitionState.Idle)
    val transitionState: StateFlow<ReaderChapterTransitionState> = _transitionState.asStateFlow()

    private val resolveChapterNavTargetUseCase = ResolveChapterNavTargetUseCase()

    /** The manga loaded in the reader. It can be null when instantiated for a short time. */
    val manga: MangaItem?
        get() = state.value.manga

    val source: MangaDex
        get() = sourceManager.mangaDex

    /** The chapter id of the currently loaded chapter. Used to restore from process kill. */
    private var chapterId = savedState.get<Long>("chapter_id") ?: -1L
        set(value) {
            savedState["chapter_id"] = value
            field = value
        }

    /**
     * The visible page index of the currently loaded chapter. Used to restore from process kill.
     */
    private var chapterPageIndex = savedState.get<Int>("page_index") ?: -1
        set(value) {
            savedState["page_index"] = value
            field = value
        }

    /** The chapter loader for the loaded manga. It'll be null until [manga] is set. */
    private var loader: ChapterLoader? = null

    /** The time the chapter started being read, or 0L when no active timer is running. */
    private val chapterReadStartTime = AtomicLong(0L)

    /**
     * Tracks the chapter ID currently being asynchronously loaded in onPageSelected to prevent
     * duplicate concurrent loads.
     */
    private var loadingChapterId: Long? = null

    /** Coroutine job for active chapter transition in onPageSelected */
    private var loadNewChapterJob: Job? = null

    /** Relay used when loading prev/next chapter needed to lock the UI (with a dialog). */
    private var finished = false
    private var chapterToDownload: Download? = null

    /**
     * Chapter list for the active manga. It's retrieved lazily and should be accessed for the first
     * time in a background thread to avoid blocking the UI.
     */
    private var chapterListCache: List<ReaderChapter>? = null

    private suspend fun getChapterList(): List<ReaderChapter> {
        chapterListCache?.let {
            return it
        }

        val manga = manga!!
        val dbManga = manga.toManga()
        val dbChapters = chapterRepository.getChaptersForManga(manga.id)

        val allChapterItems = dbChapters.map { DomainChapterItem(it.toSimpleChapter()!!) }

        val chapterItemSort = ChapterItemSort()

        val selectedChapterItem =
            allChapterItems.find { it.chapter.id == chapterId }
                ?: error("Requested chapter of id $chapterId not found in chapter list")

        val chaptersForReader =
            chapterItemFilter
                .filterChaptersForReader(
                    allChapterItems,
                    dbManga,
                    chapterItemSort.sortComparator(dbManga, true), // Ascending sort for reader
                    selectedChapterItem,
                )
                .map { it.chapter.toDbChapter() }
                .map(::ReaderChapter)

        chapterListCache = chaptersForReader
        return chaptersForReader
    }

    var chapterItems = emptyList<ReaderChapterItem>()

    private val statusHandler: StatusHandler by injectLazy()

    private var hasTrackers: Boolean = false

    private suspend fun checkTrackers(manga: Manga) {
        val tracks = trackRepository.getTracksForManga(manga.id!!)
        hasTrackers = tracks.isNotEmpty()
    }

    init {
        var isInitialChapter = true
        state
            .map { it.viewerChapters?.currChapter }
            .distinctUntilChanged()
            .filterNotNull()
            .onEach { currentChapter ->
                if (isInitialChapter) {
                    if (chapterPageIndex >= 0) {
                        // Restore from SavedState on initial load
                        currentChapter.requestedPage = chapterPageIndex
                    } else if (!currentChapter.chapter.read) {
                        currentChapter.requestedPage = currentChapter.chapter.last_page_read
                    }
                    isInitialChapter = false
                }
                chapterId = currentChapter.chapter.id!!
                setChapterTitle(currentChapter.chapter.name)
            }
            .launchIn(viewModelScope)
    }

    override fun onCleared() {
        preloadController.release()
        val currentChapters = state.value.viewerChapters
        if (currentChapters != null) {
            // 1. Unreference the viewer chapters
            currentChapters.unref()

            // 2. Add any chapter that was de-queued back to the download queue
            chapterToDownload?.let { downloadManager.addDownloadsToStartOfQueue(listOf(it)) }
        }
        super.onCleared()
    }

    /**
     * Called when the user pressed the back button and is going to leave the reader. Used to
     * trigger deletion of the downloaded chapters.
     */
    fun onActivityFinish() {
        if (finished) return
        finished = true
        deletePendingChapters()
        val currentChapters = state.value.viewerChapters
        if (currentChapters != null) {
            saveReadingProgress(currentChapters.currChapter)
        }
    }

    /**
     * Called when the activity is saved and not changing configurations. It updates the database to
     * persist the current progress of the active chapter.
     */
    fun onSaveInstanceState() {
        val currentChapter = getCurrentChapter() ?: return
        viewModelScope.launchNonCancellable { saveChapterProgress(currentChapter) }
    }

    /** Whether this presenter is initialized yet. */
    fun needsInit(): Boolean {
        return manga == null
    }

    /**
     * The merge source of the chapter [init] tried to open, or null for a MangaDex chapter and when
     * init failed before it read the chapter list.
     */
    fun failedChapterMergeType(): MergeType? =
        chapterListCache
            ?.firstOrNull { it.chapter.id == chapterId }
            ?.chapter
            ?.scanlator
            ?.let(MergeType::getMergeTypeFromName)

    /**
     * Initializes this presenter with the given [mangaId] and [initialChapterId]. This method will
     * fetch the manga from the database and initialize the initial chapter.
     */
    suspend fun init(mangaId: Long, initialChapterId: Long): Result<Boolean> {
        if (!needsInit()) return Result.success(true)
        return withIOContext {
            try {
                val manga = mangaRepository.getMangaById(mangaId)
                if (manga != null) {
                    if (manga.viewer_flags == -1) {
                        val default = readerPreferences.defaultReadingMode().get()
                        val readerType = manga.defaultReaderType()
                        val cantSwitchToLTR =
                            (readerType == ReadingModeType.LEFT_TO_RIGHT.flagValue &&
                                default != ReadingModeType.RIGHT_TO_LEFT.flagValue)
                        manga.viewer_flags = 0
                        manga.readingModeType = if (cantSwitchToLTR) 0 else readerType
                        mangaRepository.updateViewerFlags(manga)
                    }
                    mutableState.update { it.copy(manga = manga.toMangaItem()) }
                    if (chapterId == -1L) {
                        chapterId = initialChapterId
                    }

                    checkTrackers(manga)

                    NotificationReceiver.dismissNotification(
                        preferences.context,
                        manga.id!!.hashCode(),
                        Notifications.ID_NEW_CHAPTERS,
                    )

                    val context = Injekt.get<Application>()
                    loader =
                        ChapterLoader(
                            context,
                            downloadManager,
                            downloadProvider,
                            manga,
                            sourceManager,
                        )

                    loadChapter(loader!!, getChapterList().first { chapterId == it.chapter.id })
                    Result.success(true)
                } else {
                    // Unlikely but okay
                    Result.success(false)
                }
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                Result.failure(e)
            }
        }
    }

    suspend fun getChapters(): List<ReaderChapterItem> {
        val manga = manga ?: return emptyList()
        val dbManga = manga.toManga()
        chapterItems =
            withContext(Dispatchers.IO) {
                val dbChapters = chapterRepository.getChaptersForManga(manga.id)
                val currentReaderChapter = getCurrentChapter()

                // 1. Convert to ChapterItem
                val allChapterItems = dbChapters.map { DomainChapterItem(it.toSimpleChapter()!!) }

                // 2. Instantiate new sort
                val chapterItemSort = ChapterItemSort()

                // 3. Filter using new filter
                val filteredChapterItems =
                    chapterItemFilter.filterChapters(allChapterItems, dbManga)

                // 4. Sort using new sort (always ascending)
                val sortedChapterItems =
                    filteredChapterItems.sortedWith(chapterItemSort.sortComparator(dbManga, true))

                // 5. Re-implement logic from filterChaptersForReader
                val chaptersForReader =
                    if (
                        sortedChapterItems.any {
                            it.chapter.id == (currentReaderChapter?.chapter?.id ?: chapterId)
                        }
                    ) {
                        sortedChapterItems
                    } else {
                        val selectedChapterItem = allChapterItems.first {
                            it.chapter.id == (currentReaderChapter?.chapter?.id ?: chapterId)
                        }
                        (sortedChapterItems + selectedChapterItem).sortedWith(
                            chapterItemSort.sortComparator(dbManga, true),
                        )
                    }

                // 6. Map to ReaderChapterItem
                chaptersForReader.map {
                    ReaderChapterItem(
                        it.chapter.toDbChapter(),
                        dbManga,
                        it.chapter.id == (currentReaderChapter?.chapter?.id ?: chapterId),
                    )
                }
            }
        val hideChapterTitles = dbManga.hideChapterTitle(mangaDetailsPreferences)
        val uiModels =
            withContext(Dispatchers.Default) {
                chapterItems.map {
                    it.toReaderChapterRowUiModel(preferences.context, hideChapterTitles)
                }
            }
        mutableState.update {
            it.copy(
                chapters = chapterItems,
                chapterRowUiModels = uiModels,
            )
        }

        return chapterItems
    }

    suspend fun loadChapterURL(urlChapterId: String) {
        val dbChapter = chapterRepository.getChapterByUrl(MdConstants.chapterSuffix + urlChapterId)
        if (dbChapter?.manga_id != null) {
            val dbManga = mangaRepository.getMangaById(dbChapter.manga_id!!)
            if (dbManga != null) {
                withContext(Dispatchers.Main) { init(dbManga.id!!, dbChapter.id!!) }
                return
            }
        }
        val mangaDex = sourceManager.mangaDex
        val mangaId = mangaDex.getMangaIdFromChapterId(urlChapterId)
        val url = "/title/$mangaId"
        val dbManga = mangaRepository.getMangaByUrl(url)
        val tempManga =
            dbManga
                ?: (MangaImpl().apply {
                    this.source = mangaDex.id
                    this.url = url
                    title = ""
                })
        val fetchedInfo =
            mangaDex.fetchMangaAndChapterDetails(tempManga, false).getOrThrow {
                Exception(it.message())
            }
        val networkManga = fetchedInfo.sManga!!
        val chapters = fetchedInfo.sChapters

        tempManga.copyFrom(networkManga)
        tempManga.title = networkManga.title

        if (dbManga == null) {
            val insertedId = mangaRepository.insertManga(tempManga)
            tempManga.id = insertedId
        } else {
            mangaRepository.updateManga(tempManga)
        }
        val manga =
            mangaRepository.getMangaByUrl(tempManga.url)
                ?: throw Exception(Injekt.get<Application>().getString(R.string.manga_not_found))

        TimberKt.d { "tempManga id ${tempManga.id}" }
        TimberKt.d { "Manga id ${manga.id}" }

        if (chapters.isNotEmpty()) {
            syncChaptersWithSource(
                appDatabase = appDatabase,
                chapterRepository = chapterRepository,
                mangaRepository = mangaRepository,
                manga = manga,
                rawSourceChapters = chapters,
                // The list holds MangaDex chapters only, it says nothing about the merged ones.
                preserveMissingMergedChapters = true,
            )
        }
        val currentChapter =
            chapterRepository.getChapterByUrl(MdConstants.chapterSuffix + urlChapterId)
        if (currentChapter?.id != null && !currentChapter.isUnavailable) {
            withContext(Dispatchers.Main) { init(manga.id!!, currentChapter.id!!) }
        } else {
            throw Exception(Injekt.get<Application>().getString(R.string.chapter_not_found))
        }
    }

    /**
     * Called when the user changed to the given [chapter] when changing pages from the viewer. It's
     * used only to set this chapter as active.
     */
    private suspend fun loadNewChapter(
        chapter: ReaderChapter,
        navTarget: ChapterNavTarget = ChapterNavTarget.Resume,
    ) {
        val loader = loader ?: return

        TimberKt.d {
            "loadNewChapter Loading ${chapter.chapter.url} - ${chapter.chapter.name} with target $navTarget"
        }

        flushReadTimer()
        restartReadTimer()

        withIOContext {
            try {
                loadChapter(loader, chapter, navTarget)
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                TimberKt.e(e) { "Error loading new chapter ${chapter.chapter.url}" }
            }
        }
    }

    /**
     * Loads the given [chapter] with this [loader] and updates the currently active chapters.
     * Callers must handle errors.
     */
    private suspend fun loadChapter(
        loader: ChapterLoader,
        chapter: ReaderChapter,
        navTarget: ChapterNavTarget = ChapterNavTarget.Resume,
    ): ViewerChapters {
        val chapterList = getChapterList()
        val targetChapter = chapterList.find { it.chapter.id == chapter.chapter.id } ?: chapter
        TimberKt.d { "Loading ${targetChapter.chapter.url}" }

        loader.loadChapter(targetChapter)

        targetChapter.requestedPage =
            navTarget.resolveRequestedPage(
                pageCount = targetChapter.pages?.size ?: 0,
                isRead = targetChapter.chapter.read,
                lastPageRead = targetChapter.chapter.last_page_read,
                pagesLeft = targetChapter.chapter.pages_left,
            )

        val chapterPos = chapterList.indexOf(targetChapter)
        val newChapters =
            ViewerChapters(
                targetChapter,
                chapterList.getOrNull(chapterPos - 1),
                chapterList.getOrNull(chapterPos + 1),
            )

        withUIContext {
            // The queue delete can suspend. A swap landing during it would recycle any chapter of
            // this set that holds no reference yet, so this swap goes first.
            swapViewerChapters(newChapters)
            chapterToDownload = deleteChapterFromDownloadQueue(newChapters.currChapter)
        }
        return newChapters
    }

    /**
     * Replaces the viewer chapters with [newChapters], adding one reference to each new chapter and
     * releasing one from each replaced chapter. Call it on Main only, since the counts are plain
     * ints. They stay outside the lambda because [getAndUpdate] runs it again when another write
     * lands between its read and its set, and releasing a chapter can cause that write through the
     * transition card collector.
     */
    private fun swapViewerChapters(newChapters: ViewerChapters) {
        // Add new references first to avoid unnecessary recycling
        newChapters.ref()
        mutableState.getAndUpdate { it.copy(viewerChapters = newChapters) }.viewerChapters?.unref()
    }

    /**
     * Called when the user is going to load the prev/next chapter through the menu button or
     * transitions.
     */
    suspend fun loadChapter(
        chapter: ReaderChapter,
        navTarget: ChapterNavTarget = ChapterNavTarget.Resume,
    ): Int? {
        val loader = loader ?: return -1

        getCurrentChapter()?.let { saveReadingProgress(it) }
        restartReadTimer()

        val chapterList = getChapterList()
        val targetChapter = chapterList.find { it.chapter.id == chapter.chapter.id } ?: chapter

        TimberKt.d { "Loading adjacent ${targetChapter.chapter.url}" }

        mutableState.update { it.copy(isLoadingAdjacentChapter = true) }
        var targetPage: Int? = null
        try {
            val newChapters = withIOContext { loadChapter(loader, targetChapter, navTarget) }
            targetPage = newChapters.currChapter.requestedPage
        } catch (e: Throwable) {
            if (e is CancellationException) {
                throw e
            }
            TimberKt.e(e) { "Error Loading adjacent chapter ${targetChapter.chapter.url}" }
            targetPage = null
        } finally {
            mutableState.update { it.copy(isLoadingAdjacentChapter = false) }
        }
        return targetPage
    }

    fun toggleBookmark(chapter: Chapter) {
        viewModelScope.launch {
            chapter.bookmark = !chapter.bookmark
            chapterRepository.updateChaptersProgress(listOf(chapter))
        }
    }

    fun toggleBookmark(chapterId: Long) {
        viewModelScope.launch {
            val currentChapters = state.value.chapters
            val currentUiModels = state.value.chapterRowUiModels
            val item = currentChapters.find { it.chapter.id == chapterId }
            val chapter =
                item?.chapter ?: chapterRepository.getChapterById(chapterId) ?: return@launch
            val newBookmark = !chapter.bookmark
            chapter.bookmark = newBookmark

            if (currentUiModels.isNotEmpty()) {
                val updatedUiModels = currentUiModels.map {
                    if (it.id == chapterId) it.copy(isBookmarked = newBookmark) else it
                }
                mutableState.update { it.copy(chapterRowUiModels = updatedUiModels) }
            }

            withContext(Dispatchers.IO) {
                chapterRepository.updateChaptersProgress(listOf(chapter))
            }
        }
    }

    /**
     * Called when the viewers decide it's a good time to preload a [chapter] and improve the UX so
     * that the user doesn't have to wait too long to continue reading. A chapter whose last load
     * failed is loaded again only when [isRetry] is set, which the transition card's Retry does.
     */
    private suspend fun preload(chapter: ReaderChapter, isRetry: Boolean = false) {
        val chapterList = getChapterList()
        val targetChapter = chapterList.find { it.chapter.id == chapter.chapter.id } ?: chapter

        val loader = loader ?: return
        if (withIOContext { loader.isDownloadedSinceHttpLoad(targetChapter) }) {
            targetChapter.state = ReaderChapter.State.Wait
        }

        if (!targetChapter.state.allowsPreload(isRetry)) {
            return
        }

        TimberKt.d { "Preloading ${targetChapter.chapter.url} - ${targetChapter.chapter.name}" }

        withIOContext {
            try {
                loader.loadChapter(targetChapter)
            } catch (e: Throwable) {
                if (e is CancellationException) {
                    throw e
                }
                return@withIOContext
            }
            eventChannel.trySend(Event.ReloadViewerChapters)
        }
    }

    fun adjacentChapter(next: Boolean): ReaderChapter? {
        val chapters = state.value.viewerChapters
        return if (next) chapters?.nextChapter else chapters?.prevChapter
    }

    /**
     * Navigates to an adjacent chapter in reading order. Guaranteed to survive configuration
     * changes via viewModelScope and protected against concurrent invocations.
     */
    fun navigateAdjacentChapter(forward: Boolean) {
        viewModelScope.launch {
            if (!navigationMutex.tryLock()) {
                TimberKt.d { "Navigation already in progress; ignoring duplicate adjacent request" }
                return@launch
            }
            try {
                val adjChapter = adjacentChapter(forward)
                if (adjChapter != null) {
                    val target = if (forward) ChapterNavTarget.Start else ChapterNavTarget.End
                    executeChapterTransition(adjChapter, target)
                } else {
                    eventChannel.send(
                        Event.Notify(
                            if (forward) {
                                R.string.theres_no_next_chapter
                            } else {
                                R.string.theres_no_previous_chapter
                            },
                        ),
                    )
                }
            } finally {
                navigationMutex.unlock()
            }
        }
    }

    fun navigateToChapter(
        chapterId: Long,
        navTarget: ChapterNavTarget = ChapterNavTarget.Resume,
    ) {
        val chapter = state.value.chapters.find { it.chapter.id == chapterId }?.chapter
        if (chapter != null) {
            navigateToChapter(chapter, navTarget)
        } else {
            viewModelScope.launch {
                val dbChapter = chapterRepository.getChapterById(chapterId) ?: return@launch
                navigateToChapter(dbChapter, navTarget)
            }
        }
    }

    /**
     * Executes chapter loading, saves reading progress for current chapter, and emits navigation
     * command.
     */
    fun navigateToChapter(chapter: Chapter, navTarget: ChapterNavTarget = ChapterNavTarget.Resume) {
        viewModelScope.launch {
            if (state.value.viewerChapters?.currChapter?.chapter?.id == chapter.id) {
                TimberKt.d { "Chapter ${chapter.id} already active; ignoring navigation request" }
                return@launch
            }
            val currentTransition = _transitionState.value
            if (
                currentTransition is ReaderChapterTransitionState.Loading &&
                    currentTransition.targetChapterId == chapter.id
            ) {
                TimberKt.d { "Already loading chapter ${chapter.id}; ignoring navigation request" }
                return@launch
            }
            if (!navigationMutex.tryLock()) {
                TimberKt.d {
                    "Navigation already in progress; ignoring duplicate navigateToChapter request"
                }
                return@launch
            }
            try {
                val readerChapter =
                    getChapterList().find { it.chapter.id == chapter.id } ?: ReaderChapter(chapter)
                executeChapterTransition(readerChapter, navTarget)
            } finally {
                navigationMutex.unlock()
            }
        }
    }

    private suspend fun executeChapterTransition(
        chapter: ReaderChapter,
        navTarget: ChapterNavTarget,
    ) {
        _transitionState.value = ReaderChapterTransitionState.Loading(chapter.chapter.id, navTarget)
        try {
            val targetPage = loadChapter(chapter, navTarget)
            if (targetPage != null && targetPage >= 0) {
                _transitionState.value =
                    ReaderChapterTransitionState.Settling(chapter.chapter.id, targetPage)
                viewModelScope.launch {
                    _navigationCommands.emit(
                        ReaderNavCommand.SnapToPage(
                            pageIndex = targetPage,
                            chapterId = chapter.chapter.id,
                        ),
                    )
                }
            }
            getChapters()
            _transitionState.value = ReaderChapterTransitionState.Idle
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            TimberKt.e(e) { "Failed to transition to chapter ${chapter.chapter.url}" }
            _transitionState.value = ReaderChapterTransitionState.Error(chapter.chapter.id, e)
        }
    }

    fun requestPreloadChapter(chapter: Chapter, isRetry: Boolean = false) {
        viewModelScope.launch {
            val readerChapter =
                getChapterList().find { it.chapter.id == chapter.id } ?: ReaderChapter(chapter)
            preload(readerChapter, isRetry)
        }
    }

    fun sendNavigationCommand(command: ReaderNavCommand) {
        if (!_navigationCommands.tryEmit(command)) {
            TimberKt.w { "Navigation command buffer full; queuing via coroutine: $command" }
            viewModelScope.launch { _navigationCommands.emit(command) }
        }
    }

    /**
     * Called every time a page changes on the reader. Used to mark the flag of chapters being read,
     * update tracking services, enqueue downloaded chapter deletion, and updating the active
     * chapter if this [page]'s chapter is different from the currently active.
     */
    fun onPageSelected(page: ReaderPage, hasExtraPage: Boolean) {
        val currentChapters = state.value.viewerChapters ?: return
        val selectedChapter = page.chapter
        selectedChapter.requestedPage = page.index

        viewModelScope.launchNonCancellable {
            updateChapterProgress(selectedChapter, page, hasExtraPage)
        }

        if (
            selectedChapter != currentChapters.currChapter &&
                loadingChapterId != selectedChapter.chapter.id
        ) {
            val chapterToLoad = selectedChapter
            loadingChapterId = chapterToLoad.chapter.id
            loadNewChapterJob?.cancel()
            TimberKt.d { "Setting ${chapterToLoad.chapter.url} as active" }
            saveReadingProgress(currentChapters.currChapter)
            loadNewChapterJob = viewModelScope.launch {
                try {
                    val navTarget =
                        resolveChapterNavTargetUseCase(
                            currentChapter = currentChapters.currChapter,
                            selectedChapter = selectedChapter,
                            chapterList = chapterListCache ?: getChapterList(),
                            nextChapter = currentChapters.nextChapter,
                            prevChapter = currentChapters.prevChapter,
                        )
                    loadNewChapter(chapterToLoad, navTarget)
                } finally {
                    if (loadingChapterId == chapterToLoad.chapter.id) {
                        loadingChapterId = null
                    }
                }
            }
        }

        // This logic is the same, but uses the 0.25 threshold from the new file
        val pages = page.chapter.pages ?: return
        val inDownloadRange = page.number.toDouble() / pages.size > 0.25
        if (inDownloadRange) {
            downloadNextChapters()
        }
    }

    /**
     * Saves the chapter progress (last read page and whether it's read) if incognito mode isn't on.
     */
    private suspend fun updateChapterProgress(
        readerChapter: ReaderChapter,
        page: ReaderPage,
        hasExtraPage: Boolean,
    ) {
        val pageIndex = page.index

        // Update the UI state
        mutableState.update { it.copy(lastPage = pageIndex) }

        // Save the page index for process restoration
        chapterPageIndex = pageIndex
        readerChapter.requestedPage = pageIndex

        // ---- This logic is from your original onPageSelected ----
        if (!securityPreferences.incognitoMode().get()) {
            readerChapter.chapter.last_page_read = pageIndex
            readerChapter.chapter.pages_left = (readerChapter.pages?.size ?: pageIndex) - pageIndex
        }

        val shouldTrack =
            !securityPreferences.incognitoMode().get() ||
                hasTrackers ||
                mangaDexPreferences.readingSync().get()

        // Check if the chapter is completed
        if (
            shouldTrack &&
                ((readerChapter.pages?.lastIndex == pageIndex && page.firstHalf != true) ||
                    (hasExtraPage && readerChapter.pages?.lastIndex?.minus(1) == pageIndex))
        ) {
            // This is a new function, see below
            updateChapterProgressOnComplete(readerChapter)
        }
    }

    /** Helper function to run completion logic. */
    private suspend fun updateChapterProgressOnComplete(readerChapter: ReaderChapter) {
        if (!securityPreferences.incognitoMode().get()) {
            if (!readerChapter.chapter.read) {
                readerChapter.chapter.read = true
                saveReadingProgress(readerChapter)
                updateTrackChapterAfterReading(readerChapter)
                updateReadingStatus(readerChapter)
                deleteChapterIfNeeded(readerChapter)
            }
        }
    }

    private fun downloadNextChapters() {
        val manga = manga ?: return
        if (getCurrentChapter()?.pageLoader !is DownloadPageLoader) return
        val nextChapter = state.value.viewerChapters?.nextChapter?.chapter ?: return
        val chaptersNumberToDownload = preferences.autoDownloadWhileReading().get()
        if (chaptersNumberToDownload == 0 || !manga.favorite) return
        viewModelScope.launchIO {
            val isNextChapterDownloaded =
                downloadManager.isChapterDownloaded(nextChapter, manga.toManga())
            if (isNextChapterDownloaded) {
                downloadAutoNextChapters(chaptersNumberToDownload, nextChapter.id)
            }
        }
    }

    private suspend fun downloadAutoNextChapters(choice: Int, nextChapterId: Long?) {
        val chaptersToDownload = getNextUnreadChaptersSorted(nextChapterId).take(choice - 1)
        if (chaptersToDownload.isNotEmpty()) {
            downloadChapters(chaptersToDownload)
        }
    }

    private suspend fun getNextUnreadChaptersSorted(nextChapterId: Long?): List<DomainChapterItem> {
        val chapterSort = ChapterItemSort(chapterItemFilter, preferences)
        return getChapterList()
            .asSequence()
            .mapNotNull {
                val simpleChapter = it.chapter.toSimpleChapter() ?: return@mapNotNull null
                val domainChapter = DomainChapterItem(simpleChapter)
                if (!domainChapter.chapter.read || domainChapter.chapter.id == nextChapterId)
                    domainChapter
                else null
            }
            .distinctBy { it.chapter.name }
            .sortedWith(chapterSort.sortComparator(manga!!.toManga(), true))
            .toList()
            .takeLastWhile { it.chapter.id != nextChapterId }
    }

    /**
     * Downloads the given list of chapters with the manager.
     *
     * @param chapters the list of chapters to download.
     */
    private fun downloadChapters(chapters: List<DomainChapterItem>) {
        downloadManager.downloadChapters(
            manga!!.toManga(),
            chapters.map { it.chapter.toDbChapter() },
        )
    }

    /**
     * Removes [currentChapter] from download queue if setting is enabled and [currentChapter] is
     * queued for download
     */
    private suspend fun deleteChapterFromDownloadQueue(currentChapter: ReaderChapter): Download? {
        return downloadManager.getQueuedDownloadOrNull(currentChapter.chapter.id!!)?.apply {
            downloadManager.deletePendingDownloads(listOf(this@apply))
        }
    }

    /**
     * Determines if deleting option is enabled and nth to last chapter actually exists. If both
     * conditions are satisfied enqueues chapter for delete
     *
     * @param currentChapter current chapter, which is going to be marked as read.
     */
    private suspend fun deleteChapterIfNeeded(currentChapter: ReaderChapter) {
        // Determine which chapter should be deleted and enqueue
        val chapterList = getChapterList()
        val currentChapterPosition = chapterList.indexOf(currentChapter)
        val removeAfterReadSlots = preferences.removeAfterReadSlots().get()
        val chapterToDelete = chapterList.getOrNull(currentChapterPosition - removeAfterReadSlots)

        if (removeAfterReadSlots != 0 && chapterToDownload != null) {
            downloadManager.addDownloadsToStartOfQueue(listOf(chapterToDownload!!))
        } else {
            chapterToDownload = null
        }
        // Check if deleting option is enabled and chapter exists
        if (
            removeAfterReadSlots != -1 &&
                chapterToDelete != null &&
                currentChapter.chapter.canDeleteChapter()
        ) {
            enqueueDeleteReadChapters(chapterToDelete)
        }
    }

    /** Captures and resets the active chapter read timer synchronously on the calling thread. */
    private fun captureReadSession(): Pair<Long, Long> {
        val readAt = clock()
        val startTime = chapterReadStartTime.getAndSet(0L)
        val sessionReadDuration = if (startTime > 0L) (readAt - startTime).coerceAtLeast(0L) else 0L
        return readAt to sessionReadDuration
    }

    /** Called when reader chapter is changed in reader or when activity is paused. */
    private fun saveReadingProgress(readerChapter: ReaderChapter) {
        val (readAt, sessionReadDuration) = captureReadSession()
        viewModelScope.launchNonCancellable {
            appDatabase.withTransaction {
                saveChapterProgress(readerChapter)
                saveChapterHistory(readerChapter, readAt, sessionReadDuration)
            }
        }
    }

    fun saveCurrentChapterReadingProgress() {
        getCurrentChapter()?.let { saveReadingProgress(it) }
    }

    /**
     * Saves this [readerChapter]'s progress (last read page and whether it's read). If incognito
     * mode isn't on or has at least 1 tracker
     */
    private suspend fun saveChapterProgress(readerChapter: ReaderChapter) {
        // Don't copy last_page_read into requestedPage here. onPageSelected keeps requestedPage
        // current, while incognito mode leaves last_page_read stale.
        chapterRepository.getChapterById(readerChapter.chapter.id!!)?.let { dbChapter ->
            readerChapter.chapter.bookmark = dbChapter.bookmark
        }
        if (!securityPreferences.incognitoMode().get() || hasTrackers) {
            chapterRepository.updateChaptersProgress(listOf(readerChapter.chapter))
        }
    }

    /** Saves this [readerChapter] last read history and durable daily reading stats. */
    private suspend fun saveChapterHistory(
        readerChapter: ReaderChapter,
        readAt: Long,
        sessionReadDuration: Long,
    ) {
        if (!securityPreferences.incognitoMode().get()) {
            val history =
                historyRepository.getHistoryByChapterUrl(readerChapter.chapter.url)
                    ?: History.create(readerChapter.chapter)

            val oldTimeRead = history.time_read

            history.apply {
                last_read = readAt
                time_read = sessionReadDuration + oldTimeRead
            }
            historyRepository.upsertHistory(history)

            val currentManga = manga
            if (currentManga != null) {
                val readDate =
                    Instant.ofEpochMilli(readAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .toString()
                readingHistoryStatRepository.recordReadingSession(
                    mangaUrl = currentManga.url,
                    mangaId = currentManga.id,
                    mangaTitle = currentManga.displayTitle(),
                    chapterUrl = readerChapter.chapter.url,
                    chapterId = readerChapter.chapter.id,
                    chapterNumber = readerChapter.chapter.chapter_number,
                    chapterName = readerChapter.chapter.name,
                    scanlator = readerChapter.chapter.scanlator,
                    readDate = readDate,
                    readAt = readAt,
                    sessionDurationMs = sessionReadDuration,
                    completed = readerChapter.chapter.read,
                )
            }
        }
    }

    fun restartReadTimer() {
        chapterReadStartTime.set(clock())
    }

    fun flushReadTimer() {
        val currentChapter = getCurrentChapter() ?: return
        val (readAt, sessionReadDuration) = captureReadSession()
        if (sessionReadDuration == 0L) return
        viewModelScope.launchNonCancellable {
            appDatabase.withTransaction {
                saveChapterHistory(currentChapter, readAt, sessionReadDuration)
            }
        }
    }

    /** Called from the activity to preload the given [chapter]. */
    suspend fun preloadChapter(chapter: ReaderChapter) {
        preload(chapter)
    }

    /** Returns the currently active chapter. */
    fun getCurrentChapter(): ReaderChapter? {
        return state.value.viewerChapters?.currChapter
    }

    fun getChapterUrl(): String? {
        val chapter = getCurrentChapter()?.chapter ?: return null
        val source = chapter.getHttpSource(sourceManager)
        return source.getChapterUrl(chapter.toSimpleChapter()!!)
    }

    /** Returns the viewer position used by this manga or the default one. */
    fun getMangaReadingMode(): Int {
        val default = readerPreferences.defaultReadingMode().get()
        val manga = manga ?: return default
        val readerType = manga.defaultReaderType()
        if (manga.viewerFlags == -1) {
            val cantSwitchToLTR =
                (readerType == ReadingModeType.LEFT_TO_RIGHT.flagValue &&
                    default != ReadingModeType.RIGHT_TO_LEFT.flagValue)
            val dbManga = manga.toManga()
            dbManga.viewer_flags = 0
            dbManga.readingModeType = if (cantSwitchToLTR) 0 else readerType
            viewModelScope.launchNonCancellable { mangaRepository.updateViewerFlags(dbManga) }
        }
        val currentManga = state.value.manga ?: manga
        val viewer =
            if (currentManga.readingModeType == 0) default else currentManga.readingModeType

        return when (currentManga.isLongStrip()) {
            true -> ReadingModeType.WEBTOON.flagValue
            else -> viewer
        }
    }

    /** Updates the viewer position for the open manga. */
    fun setMangaReadingMode(readingModeType: Int) {
        viewModelScope.launchIO {
            val newState = changeViewerFlags { this.readingModeType = readingModeType }
            if (newState?.viewerChapters != null) {
                // Don't copy last_page_read into requestedPage here. onPageSelected keeps
                // requestedPage current, while incognito mode leaves last_page_read stale.
                eventChannel.send(Event.ReloadMangaAndChapters)
            }
        }
    }

    fun reloadViewer() {
        viewModelScope.launchIO { eventChannel.send(Event.ReloadMangaAndChapters) }
    }

    /** Returns the orientation type used by this manga or the default one. */
    fun getMangaOrientationType(): Int {
        val default = readerPreferences.defaultOrientationType().get()
        return when (manga?.orientationType) {
            OrientationType.DEFAULT.flagValue -> default
            else -> manga?.orientationType ?: default
        }
    }

    fun setMangaOrientationType(rotationType: Int) {
        viewModelScope.launchIO {
            val newState = changeViewerFlags { orientationType = rotationType } ?: return@launchIO
            eventChannel.send(Event.SetOrientation(getMangaOrientationType()))
            if (newState.viewerChapters != null) {
                eventChannel.send(Event.ReloadViewerChapters)
            }
        }
    }

    /**
     * Applies [change] to the viewer flags of the open manga, in the database and in the state.
     * Returns the new state, or null if no manga is open. The reading mode and the orientation
     * share these flags, so each change waits until the one before it is in the state.
     */
    private suspend fun changeViewerFlags(change: Manga.() -> Unit): State? =
        viewerFlagsMutex.withLock {
            val dbManga = manga?.toManga()?.apply(change) ?: return null
            mangaRepository.updateViewerFlags(dbManga)
            mutableState.updateAndGet {
                it.copy(manga = it.manga?.copy(viewerFlags = dbManga.viewer_flags))
            }
        }

    /** Saves the image of this [page] in the given [directory] and returns the file location. */
    private fun saveImage(
        page: ReaderPage,
        directory: UniFile,
        manga: MangaItem,
        prefix: String = "",
    ): UniFile {
        val stream = page.stream!!
        val type = ImageUtil.findImageType(stream) ?: throw Exception("Not an image")

        val chapter = page.chapter.chapter

        // create chapter name so its always sorted correctly  max character is 75
        val pageName = parseChapterName(chapter.name, page.number.toString())
        // take only 150 characters so this file maxes at 225
        val trimmedTitle = (prefix + manga.displayTitle()).take(150)

        // Build destination file
        val filename =
            DiskUtil.buildValidFilename("$trimmedTitle - $pageName") + ".${type.extension}"

        val destFile = directory.createFile(filename)!!

        stream().use { input -> destFile.openOutputStream().use { output -> input.copyTo(output) } }
        return destFile
    }

    /**
     * Saves the image of [page1] and [page2] in the given [directory] and returns the file
     * location.
     */
    private fun saveImages(
        page1: ReaderPage,
        page2: ReaderPage,
        isLTR: Boolean,
        @ColorInt bg: Int,
        directory: UniFile,
        manga: MangaItem,
    ): UniFile {
        val stream1 = page1.stream!!
        ImageUtil.findImageType(stream1) ?: throw Exception("Not an image")
        val stream2 = page2.stream!!
        ImageUtil.findImageType(stream2) ?: throw Exception("Not an image")
        val imageBytes = stream1().readBytes()
        val imageBitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)

        val imageBytes2 = stream2().readBytes()
        val imageBitmap2 = BitmapFactory.decodeByteArray(imageBytes2, 0, imageBytes2.size)

        val stream = ImageUtil.mergeBitmaps(imageBitmap, imageBitmap2, isLTR, bg)

        val chapter = page1.chapter.chapter

        // Build destination file.
        val filename =
            DiskUtil.buildValidFilename("${manga.displayTitle()} - ${chapter.name}".take(225)) +
                " - ${page1.number}-${page2.number}.jpg"

        val destFile = directory.createFile(filename)!!
        stream.inputStream().use { input ->
            destFile.openOutputStream().use { output -> input.copyTo(output) }
        }
        stream.close()
        return destFile
    }

    /**
     * Saves the image of this [page] on the pictures directory and notifies the UI of the result.
     * There's also a notification to allow sharing the image somewhere else or deleting it.
     */
    fun saveImage(page: ReaderPage) {
        if (page.status != Page.State.READY) return
        val manga = manga ?: return
        val context = Injekt.get<Application>()

        val notifier = SaveImageNotifier(context)
        notifier.onClear()

        // Copy file in background.
        viewModelScope.launchNonCancellable {
            try {
                var directory = storageManager.getPagesDirectory()

                if (readerPreferences.folderPerManga().get() && directory != null) {
                    directory =
                        directory.createDirectory(
                            DiskUtil.buildValidFilename(manga.displayTitle()),
                        )!!
                }
                directory ?: throw Exception("Error creating directory to save page")

                val file = saveImage(page, directory, manga)
                DiskUtil.scanMedia(context, file.uri)
                notifier.onComplete(file)
                eventChannel.send(Event.SavedImage(SaveImageResult.Success(file)))
            } catch (e: Exception) {
                notifier.onError(e.message)
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    fun saveImages(
        firstPage: ReaderPage,
        secondPage: ReaderPage,
        isLTR: Boolean,
        @ColorInt bg: Int,
    ) {
        viewModelScope.launchNonCancellable {
            if (firstPage.status != Page.State.READY) return@launchNonCancellable
            if (secondPage.status != Page.State.READY) return@launchNonCancellable
            val manga = manga ?: return@launchNonCancellable
            val context = Injekt.get<Application>()

            val notifier = SaveImageNotifier(context)
            notifier.onClear()

            try {
                var directory = storageManager.getPagesDirectory()!!

                if (readerPreferences.folderPerManga().get()) {
                    directory =
                        directory.createDirectory(
                            DiskUtil.buildValidFilename(manga.displayTitle()),
                        )!!
                }
                val file = saveImages(firstPage, secondPage, isLTR, bg, directory, manga)
                DiskUtil.scanMedia(context, file.uri)
                notifier.onComplete(file)
                eventChannel.send(Event.SavedImage(SaveImageResult.Success(file)))
            } catch (e: Exception) {
                eventChannel.send(Event.SavedImage(SaveImageResult.Error(e)))
            }
        }
    }

    /**
     * Shares the image of this [page] and notifies the UI with the path of the file to share. The
     * image must be first copied to the internal partition because there are many possible formats
     * it can come from, like a zipped chapter, in which case it's not possible to directly get a
     * path to the file and it has to be decompresssed somewhere first. Only the last shared image
     * will be kept so it won't be taking lots of internal disk space.
     */
    fun shareImage(page: ReaderPage) {
        if (page.status != Page.State.READY) return
        val manga = manga ?: return
        val context = Injekt.get<Application>()

        val dir = context.sharedCacheDir() ?: throw Exception("Error accessing cache dir")

        viewModelScope.launchNonCancellable {
            val file = saveImage(page, dir, manga, "SPOILER_")
            eventChannel.send(Event.ShareImage(file, page))
        }
    }

    fun shareImages(
        firstPage: ReaderPage,
        secondPage: ReaderPage,
        isLTR: Boolean,
        @ColorInt bg: Int,
    ) {
        viewModelScope.launch {
            if (firstPage.status != Page.State.READY) return@launch
            if (secondPage.status != Page.State.READY) return@launch
            val manga = manga ?: return@launch
            val context = Injekt.get<Application>()

            try {
                val destDir =
                    context.sharedCacheDir() ?: throw Exception("failed to open share image cache")
                val file = saveImages(firstPage, secondPage, isLTR, bg, destDir, manga)
                eventChannel.send(Event.ShareImage(file, firstPage, secondPage))
            } catch (e: Exception) {
                TimberKt.e(e) { "Error sharing image" }
            }
        }
    }

    /** Sets the image of this [page] as cover and notifies the UI of the result. */
    fun setAsCover(page: ReaderPage) {
        if (page.status != Page.State.READY) return
        val manga = manga ?: return
        val stream = page.stream ?: return

        viewModelScope.launchNonCancellable {
            val result =
                try {
                    if (manga.favorite) {
                        val dbManga = manga.toManga()
                        coverCache.setCustomCoverToCache(dbManga, stream())
                        val newCover = "file://chapterPage-" + Random.nextInt(1000)
                        dbManga.user_cover = newCover
                        mangaRepository.updateManga(dbManga)
                        mutableState.update {
                            it.copy(manga = it.manga?.copy(userCover = newCover))
                        }
                        SetAsCoverResult.Success
                    } else {
                        SetAsCoverResult.AddToLibraryFirst
                    }
                } catch (e: Exception) {
                    SetAsCoverResult.Error
                }
            eventChannel.send(Event.SetCoverResult(result))
        }
    }

    /** Results of the set as cover feature. */
    enum class SetAsCoverResult {
        Success,
        AddToLibraryFirst,
        Error,
    }

    /** Results of the save image feature. */
    sealed class SaveImageResult {
        class Success(val file: UniFile) : SaveImageResult()

        class Error(val error: Throwable) : SaveImageResult()
    }

    private fun updateReadingStatus(readerChapter: ReaderChapter) {
        manga ?: return
        if (!mangaDexPreferences.readingSync().get()) {
            return
        }

        if (!readerChapter.chapter.isMergedChapter()) {
            viewModelScope.launchIO {
                statusHandler.markChaptersStatus(
                    manga!!.uuid(),
                    listOf(readerChapter.chapter.mangadex_chapter_id),
                )
            }
        } else {
            viewModelScope.launchIO {
                statusHandler.markMergedChaptersStatus(listOf(readerChapter.chapter))
            }
        }
    }

    /**
     * Starts the service that updates the last chapter read in sync services. This operation will
     * run in a background thread and errors are ignored.
     */
    private fun updateTrackChapterAfterReading(readerChapter: ReaderChapter) {
        if (!preferences.autoUpdateTrack().get()) return
        viewModelScope.launchNonCancellable {
            val newChapterRead = readerChapter.chapter.chapter_number
            updateTrackChapterRead(
                manga?.id,
                newChapterRead,
                true,
                onError = { service, message ->
                    viewModelScope.launchIO {
                        eventChannel.send(Event.ShareTrackingError(listOf(service to message)))
                    }
                },
            )
        }
    }

    /**
     * Enqueues this [chapter] to be deleted when [deletePendingChapters] is called. The download
     * manager handles persisting it across process deaths.
     */
    private fun enqueueDeleteReadChapters(chapter: ReaderChapter) {
        if (!chapter.chapter.read) return
        val manga = manga ?: return
        viewModelScope.launchNonCancellable {
            downloadManager.enqueueDeleteChapters(listOf(chapter.chapter), manga.toManga())
        }
    }

    /**
     * Deletes all the pending chapters. This operation will run in a background thread and errors
     * are ignored.
     */
    fun deletePendingChapters() {
        viewModelScope.launchNonCancellable { downloadManager.deletePendingChapters() }
    }

    suspend fun lookupComment(chapterId: String): String? {
        val threadId =
            sourceManager.mangaDex
                .getChapterCommentId(chapterId)
                .onErr { TimberKt.e { it.message() } }
                .getOrElse { null }

        return threadId
    }

    fun setMenuVisibility(visible: Boolean) {
        mutableState.update { it.copy(menuVisible = visible) }
    }

    fun setMenuStickyVisibility(visible: Boolean) {
        mutableState.update { it.copy(menuStickyVisible = visible) }
    }

    fun setPageNumberVisibility(visible: Boolean) {
        mutableState.update { it.copy(pageNumberVisible = visible) }
    }

    fun setIsLoading(loading: Boolean) {
        mutableState.update { it.copy(isLoading = loading) }
    }

    fun updatePageProgress(
        currentPageText: String,
        totalPagesText: String,
        currentPageIndex: Int,
        totalPages: Int,
    ) {
        mutableState.update {
            it.copy(
                currentPageText = currentPageText,
                totalPagesText = totalPagesText,
                currentPageIndex = currentPageIndex,
                totalPages = totalPages,
            )
        }
    }

    private val transitionResolver by lazy {
        try {
            ResolveChapterTransitionUiModelUseCase(downloadManager)
        } catch (e: Exception) {
            TimberKt.e(e) { "Failed to initialize ResolveChapterTransitionUiModelUseCase" }
            null
        }
    }

    fun setViewerItems(items: List<ReaderUiItem>) {
        val resolver = transitionResolver
        val enriched = items.map { item ->
            if (item is ReaderUiItem.Transition && item.transitionUiModel == null) {
                val model =
                    resolver?.invoke(item.transition, manga)
                        ?: ChapterTransitionUiModel.from(item.transition)
                item.copy(transitionUiModel = model)
            } else {
                item
            }
        }
        mutableState.update { it.copy(viewerItems = enriched) }
    }

    /**
     * Keeps the transition cards in [ReaderState.viewerItems] in step with their target chapters. A
     * failed preload does not rebuild the items, so without this the card keeps the state it had
     * when the items were built and never shows the error or its Retry. The viewers ignore card
     * changes when deciding what to preload, and [preload] skips a failed chapter unless it is a
     * Retry, so replacing the items here does not start another load.
     */
    private fun observeTransitionTargetStates() {
        state
            .map { s ->
                s.viewerItems.mapNotNull { (it as? ReaderUiItem.Transition)?.transition?.to }
            }
            .distinctUntilChanged { old, new ->
                old.size == new.size && old.indices.all { old[it] === new[it] }
            }
            .flatMapLatest { targets -> targets.map { it.stateFlow }.merge() }
            .onEach {
                mutableState.update { current ->
                    current.copy(viewerItems = current.viewerItems.withLivePreloadStates())
                }
            }
            .launchIn(viewModelScope)
    }

    fun updateWebtoonActiveIndex(activeIndex: Int) {
        val items = state.value.viewerItems
        val preloadAmount = state.value.viewerPreferences.preloadPageAmount
        preloadController.onPositionChanged(
            currentIndex = activeIndex,
            items = items,
            preloadAmount = preloadAmount,
            isRtl = false,
            isWebtoon = true,
        )
    }

    fun updatePagerActiveIndex(activeIndex: Int, isRtl: Boolean) {
        val items = state.value.viewerItems
        val preloadAmount = state.value.viewerPreferences.preloadPageAmount
        preloadController.onPositionChanged(
            currentIndex = activeIndex,
            items = items,
            preloadAmount = preloadAmount,
            isRtl = isRtl,
            isWebtoon = false,
        )
    }

    private fun getInitialViewerPreferences(): ReaderViewerPreferences {
        return try {
            ReaderViewerPreferences(
                animatedTransitions = readerPreferences.animatedPageTransitions().get(),
                animatedTransitionsWebtoon =
                    readerPreferences.animatedPageTransitionsWebtoon().get(),
                imageScaleType = readerPreferences.imageScaleType().get(),
                doublePageGap = readerPreferences.doublePageGap().get(),
                invertDoublePages = readerPreferences.invertDoublePages().get(),
                readerTheme = readerPreferences.readerTheme().get(),
                landscapeZoom = readerPreferences.landscapeZoom().get(),
                zoomStart = readerPreferences.zoomStart().get(),
                preloadPageAmount = readerPreferences.preloadPageAmount().get(),
                cropBorders = readerPreferences.cropBorders().get(),
                cropBordersWebtoon = readerPreferences.cropBordersWebtoon().get(),
                webtoonSplitDoublePages =
                    readerPreferences.webtoonPageLayout().get() ==
                        PageLayout.SPLIT_PAGES.webtoonValue,
                webtoonInvertDoublePages = readerPreferences.webtoonInvertDoublePages().get(),
                grayscale = readerPreferences.grayscale().get(),
                invertedColors = readerPreferences.invertedColors().get(),
                doublePageRotate = readerPreferences.doublePageRotate().get(),
                doublePageRotateReverse = readerPreferences.doublePageRotateReverse().get(),
                navigateToPan = readerPreferences.navigateToPan().get(),
                webtoonSidePadding = readerPreferences.webtoonSidePadding().get(),
                webtoonDisableGaps = readerPreferences.webtoonDisableGaps().get(),
                webtoonEnableZoomOut = readerPreferences.webtoonEnableZoomOut().get(),
            )
        } catch (_: Throwable) {
            ReaderViewerPreferences()
        }
    }

    private fun observeViewerPreferences() {
        try {
            merge(
                    readerPreferences.animatedPageTransitions().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(animatedTransitions = it) }
                    },
                    readerPreferences.animatedPageTransitionsWebtoon().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(animatedTransitionsWebtoon = it) }
                    },
                    readerPreferences.imageScaleType().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(imageScaleType = it) }
                    },
                    readerPreferences.doublePageGap().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(doublePageGap = it) }
                    },
                    readerPreferences.invertDoublePages().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(invertDoublePages = it) }
                    },
                    readerPreferences.readerTheme().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(readerTheme = it) }
                    },
                    readerPreferences.landscapeZoom().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(landscapeZoom = it) }
                    },
                    readerPreferences.zoomStart().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(zoomStart = it) }
                    },
                    readerPreferences.preloadPageAmount().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(preloadPageAmount = it) }
                    },
                    readerPreferences.cropBorders().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(cropBorders = it) }
                    },
                    readerPreferences.cropBordersWebtoon().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(cropBordersWebtoon = it) }
                    },
                    readerPreferences.webtoonPageLayout().changes().map {
                        { p: ReaderViewerPreferences ->
                            p.copy(
                                webtoonSplitDoublePages = it == PageLayout.SPLIT_PAGES.webtoonValue,
                            )
                        }
                    },
                    readerPreferences.webtoonInvertDoublePages().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(webtoonInvertDoublePages = it) }
                    },
                    readerPreferences.grayscale().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(grayscale = it) }
                    },
                    readerPreferences.invertedColors().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(invertedColors = it) }
                    },
                    readerPreferences.doublePageRotate().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(doublePageRotate = it) }
                    },
                    readerPreferences.doublePageRotateReverse().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(doublePageRotateReverse = it) }
                    },
                    readerPreferences.navigateToPan().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(navigateToPan = it) }
                    },
                    readerPreferences.webtoonSidePadding().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(webtoonSidePadding = it) }
                    },
                    readerPreferences.webtoonDisableGaps().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(webtoonDisableGaps = it) }
                    },
                    readerPreferences.webtoonEnableZoomOut().changes().map {
                        { p: ReaderViewerPreferences -> p.copy(webtoonEnableZoomOut = it) }
                    },
                )
                .onEach { updateFn ->
                    mutableState.update {
                        it.copy(viewerPreferences = updateFn(it.viewerPreferences))
                    }
                }
                .launchIn(viewModelScope)
        } catch (e: Exception) {
            TimberKt.w(e) { "ReaderPreferences could not be observed" }
        }
    }

    private fun getInitialReaderSettingsUiState(): ReaderSettingsUiState {
        return try {
            val defaultReadingMode = readerPreferences.defaultReadingMode().get()
            val currentManga = manga
            val currentReadingMode =
                if (currentManga == null) defaultReadingMode
                else {
                    val viewer =
                        if (currentManga.readingModeType == 0) defaultReadingMode
                        else currentManga.readingModeType
                    if (currentManga.isLongStrip()) ReadingModeType.WEBTOON.flagValue else viewer
                }
            val isWebtoon = ReadingModeType.isWebtoonType(currentReadingMode)

            ReaderSettingsUiState(
                isWebtoon = isWebtoon,
                readingMode = ReadingModeType.fromPreference(currentManga?.readingModeType ?: 0),
                orientation =
                    OrientationType.fromPreference(
                        currentManga?.orientationType ?: OrientationType.DEFAULT.flagValue,
                    ),
                readerTheme = readerPreferences.readerTheme().get(),
                sliderPosition = readerPreferences.sliderPosition().get(),
                showPageNumber = readerPreferences.showPageNumber().get(),
                keepScreenOn = readerPreferences.keepScreenOn().get(),
                alwaysShowChapterTransition = readerPreferences.alwaysShowChapterTransition().get(),
                cropBordersWebtoon = readerPreferences.cropBordersWebtoon().get(),
                webtoonDisableGaps = readerPreferences.webtoonDisableGaps().get(),
                webtoonSidePadding = readerPreferences.webtoonSidePadding().get(),
                webtoonEnableZoomOut = readerPreferences.webtoonEnableZoomOut().get(),
                webtoonNav = readerPreferences.navigationModeWebtoon().get(),
                webtoonInvert = readerPreferences.webtoonNavInverted().get(),
                webtoonPageLayout =
                    PageLayout.fromWebtoonPreference(
                        readerPreferences.webtoonPageLayout().get(),
                    ),
                webtoonInvertDoublePages = readerPreferences.webtoonInvertDoublePages().get(),
                webtoonPageTransitions = readerPreferences.animatedPageTransitionsWebtoon().get(),
                splitTallImages = readerPreferences.splitTallImagesReader().get(),
                imageScaleType = readerPreferences.imageScaleType().get(),
                zoomStart = readerPreferences.zoomStart().get(),
                cropBorders = readerPreferences.cropBorders().get(),
                pageTransitions = readerPreferences.animatedPageTransitions().get(),
                pagerNav = readerPreferences.navigationModePager().get(),
                pagerInvert = readerPreferences.pagerNavInverted().get(),
                pageLayout = PageLayout.fromPreference(readerPreferences.pageLayout().get()),
                invertDoublePages = readerPreferences.invertDoublePages().get(),
                doublePageGap = readerPreferences.doublePageGap().get(),
                landscapeZoom = readerPreferences.landscapeZoom().get(),
                navigateToPan = readerPreferences.navigateToPan().get(),
                doublePageRotate = readerPreferences.doublePageRotate().get(),
                doublePageRotateReverse = readerPreferences.doublePageRotateReverse().get(),
                pagerCutoutBehavior = readerPreferences.pagerCutoutBehavior().get(),
                grayscale = readerPreferences.grayscale().get(),
                invertedColors = readerPreferences.invertedColors().get(),
                customBrightness = readerPreferences.customBrightness().get(),
                customBrightnessValue = readerPreferences.customBrightnessValue().get(),
                colorFilter = readerPreferences.colorFilter().get(),
                colorFilterMode = readerPreferences.colorFilterMode().get(),
                colorFilterValue = readerPreferences.colorFilterValue().get(),
            )
        } catch (e: Exception) {
            TimberKt.e(e) { "Failed to get initial reader settings UI state" }
            ReaderSettingsUiState()
        }
    }

    private fun observeReaderSettings() {
        try {
            state
                .map { it.manga }
                .distinctUntilChanged()
                .onEach { manga ->
                    val defaultReadingMode = readerPreferences.defaultReadingMode().get()
                    val currentReadingMode =
                        if (manga == null) defaultReadingMode
                        else {
                            val viewer =
                                if (manga.readingModeType == 0) defaultReadingMode
                                else manga.readingModeType
                            if (manga.isLongStrip()) ReadingModeType.WEBTOON.flagValue else viewer
                        }
                    val isWebtoon = ReadingModeType.isWebtoonType(currentReadingMode)
                    _readerSettingsUiState.update { current ->
                        current.copy(
                            isWebtoon = isWebtoon,
                            isLongStrip = manga?.isLongStrip() == true,
                            readingMode =
                                ReadingModeType.fromPreference(manga?.readingModeType ?: 0),
                            orientation =
                                OrientationType.fromPreference(
                                    manga?.orientationType ?: OrientationType.DEFAULT.flagValue,
                                ),
                        )
                    }
                }
                .launchIn(viewModelScope)

            merge(
                    readerPreferences.readerTheme().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(readerTheme = it) }
                    },
                    readerPreferences.sliderPosition().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(sliderPosition = it) }
                    },
                    readerPreferences.showPageNumber().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(showPageNumber = it) }
                    },
                    readerPreferences.keepScreenOn().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(keepScreenOn = it) }
                    },
                    readerPreferences.alwaysShowChapterTransition().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(alwaysShowChapterTransition = it) }
                    },
                    readerPreferences.cropBordersWebtoon().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(cropBordersWebtoon = it) }
                    },
                    readerPreferences.webtoonDisableGaps().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonDisableGaps = it) }
                    },
                    readerPreferences.cropBorders().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(cropBorders = it) }
                    },
                    readerPreferences.webtoonSidePadding().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonSidePadding = it) }
                    },
                    readerPreferences.webtoonEnableZoomOut().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonEnableZoomOut = it) }
                    },
                    readerPreferences.navigationModeWebtoon().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonNav = it) }
                    },
                    readerPreferences.webtoonNavInverted().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonInvert = it) }
                    },
                    readerPreferences.webtoonPageLayout().changes().map {
                        { s: ReaderSettingsUiState ->
                            s.copy(webtoonPageLayout = PageLayout.fromWebtoonPreference(it))
                        }
                    },
                    readerPreferences.webtoonInvertDoublePages().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonInvertDoublePages = it) }
                    },
                    readerPreferences.animatedPageTransitionsWebtoon().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(webtoonPageTransitions = it) }
                    },
                    readerPreferences.splitTallImagesReader().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(splitTallImages = it) }
                    },
                    readerPreferences.imageScaleType().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(imageScaleType = it) }
                    },
                    readerPreferences.zoomStart().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(zoomStart = it) }
                    },
                    readerPreferences.animatedPageTransitions().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(pageTransitions = it) }
                    },
                    readerPreferences.navigationModePager().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(pagerNav = it) }
                    },
                    readerPreferences.pagerNavInverted().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(pagerInvert = it) }
                    },
                    readerPreferences.pageLayout().changes().map {
                        { s: ReaderSettingsUiState ->
                            s.copy(pageLayout = PageLayout.fromPreference(it))
                        }
                    },
                    readerPreferences.invertDoublePages().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(invertDoublePages = it) }
                    },
                    readerPreferences.doublePageGap().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(doublePageGap = it) }
                    },
                    readerPreferences.landscapeZoom().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(landscapeZoom = it) }
                    },
                    readerPreferences.navigateToPan().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(navigateToPan = it) }
                    },
                    readerPreferences.doublePageRotate().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(doublePageRotate = it) }
                    },
                    readerPreferences.doublePageRotateReverse().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(doublePageRotateReverse = it) }
                    },
                    readerPreferences.pagerCutoutBehavior().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(pagerCutoutBehavior = it) }
                    },
                    readerPreferences.grayscale().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(grayscale = it) }
                    },
                    readerPreferences.invertedColors().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(invertedColors = it) }
                    },
                    readerPreferences.customBrightness().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(customBrightness = it) }
                    },
                    readerPreferences.customBrightnessValue().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(customBrightnessValue = it) }
                    },
                    readerPreferences.colorFilter().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(colorFilter = it) }
                    },
                    readerPreferences.colorFilterMode().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(colorFilterMode = it) }
                    },
                    readerPreferences.colorFilterValue().changes().map {
                        { s: ReaderSettingsUiState -> s.copy(colorFilterValue = it) }
                    },
                    readerPreferences.defaultReadingMode().changes().map {
                        { s: ReaderSettingsUiState ->
                            val currentManga = manga
                            val currentReadingMode =
                                if (currentManga == null) it
                                else {
                                    val viewer =
                                        if (currentManga.readingModeType == 0) it
                                        else currentManga.readingModeType
                                    if (currentManga.isLongStrip())
                                        ReadingModeType.WEBTOON.flagValue
                                    else viewer
                                }
                            s.copy(isWebtoon = ReadingModeType.isWebtoonType(currentReadingMode))
                        }
                    },
                )
                .onEach { updateFn -> _readerSettingsUiState.update { updateFn(it) } }
                .launchIn(viewModelScope)
        } catch (e: Exception) {
            TimberKt.e(e) { "ReaderSettings preferences could not be observed" }
        }
    }

    fun onReaderSettingsAction(action: ReaderSettingsAction) {
        when (action) {
            is ReaderSettingsAction.SetReadingMode -> {
                setMangaReadingMode(action.type.flagValue)
            }
            is ReaderSettingsAction.SetOrientation -> {
                setMangaOrientationType(action.type.flagValue)
            }
            is ReaderSettingsAction.SetTheme -> {
                readerPreferences.readerTheme().set(action.themeIndex)
            }
            is ReaderSettingsAction.SetSliderPosition -> {
                readerPreferences.sliderPosition().set(action.position)
            }
            is ReaderSettingsAction.ToggleShowPageNumber -> {
                readerPreferences.showPageNumber().set(action.show)
            }
            is ReaderSettingsAction.ToggleKeepScreenOn -> {
                readerPreferences.keepScreenOn().set(action.keep)
            }
            is ReaderSettingsAction.ToggleAlwaysShowChapterTransition -> {
                readerPreferences.alwaysShowChapterTransition().set(action.show)
            }
            is ReaderSettingsAction.ToggleWebtoonCropBorders -> {
                readerPreferences.cropBordersWebtoon().set(action.crop)
            }
            is ReaderSettingsAction.SetWebtoonSidePadding -> {
                readerPreferences.webtoonSidePadding().set(action.padding)
            }
            is ReaderSettingsAction.ToggleWebtoonEnableZoomOut -> {
                readerPreferences.webtoonEnableZoomOut().set(action.enable)
            }
            is ReaderSettingsAction.SetWebtoonNav -> {
                readerPreferences.navigationModeWebtoon().set(action.mode)
            }
            is ReaderSettingsAction.SetWebtoonInvertTapping -> {
                readerPreferences.webtoonNavInverted().set(action.mode)
            }
            is ReaderSettingsAction.SetWebtoonPageLayout -> {
                readerPreferences.webtoonPageLayout().set(action.layout.webtoonValue)
            }
            is ReaderSettingsAction.ToggleWebtoonInvertDoublePages -> {
                readerPreferences.webtoonInvertDoublePages().set(action.invert)
            }
            is ReaderSettingsAction.ToggleWebtoonPageTransitions -> {
                readerPreferences.animatedPageTransitionsWebtoon().set(action.animate)
            }
            is ReaderSettingsAction.ToggleSplitTallImages -> {
                readerPreferences.splitTallImagesReader().set(action.split)
            }
            is ReaderSettingsAction.ToggleWebtoonDisableGaps -> {
                readerPreferences.webtoonDisableGaps().set(action.disabled)
            }
            is ReaderSettingsAction.SetImageScaleType -> {
                readerPreferences.imageScaleType().set(action.scaleType)
            }
            is ReaderSettingsAction.SetZoomStart -> {
                readerPreferences.zoomStart().set(action.zoomStart)
            }
            is ReaderSettingsAction.ToggleCropBorders -> {
                readerPreferences.cropBorders().set(action.crop)
            }
            is ReaderSettingsAction.TogglePageTransitions -> {
                readerPreferences.animatedPageTransitions().set(action.animate)
            }
            is ReaderSettingsAction.SetPagerNav -> {
                readerPreferences.navigationModePager().set(action.mode)
            }
            is ReaderSettingsAction.SetPagerInvertTapping -> {
                readerPreferences.pagerNavInverted().set(action.mode)
            }
            is ReaderSettingsAction.SetPageLayout -> {
                readerPreferences.pageLayout().set(action.layout.value)
            }
            is ReaderSettingsAction.ToggleInvertDoublePages -> {
                readerPreferences.invertDoublePages().set(action.invert)
            }
            is ReaderSettingsAction.SetDoublePageGap -> {
                readerPreferences.doublePageGap().set(action.gap)
            }
            is ReaderSettingsAction.ToggleZoomDoublePageSpreads -> {
                readerPreferences.landscapeZoom().set(action.zoom)
            }
            is ReaderSettingsAction.ToggleNavigateToPan -> {
                readerPreferences.navigateToPan().set(action.navigate)
            }
            is ReaderSettingsAction.ToggleDoublePageRotate -> {
                readerPreferences.doublePageRotate().set(action.rotate)
            }
            is ReaderSettingsAction.ToggleDoublePageRotateReverse -> {
                readerPreferences.doublePageRotateReverse().set(action.reverse)
            }
            is ReaderSettingsAction.SetPagerCutoutBehavior -> {
                readerPreferences.pagerCutoutBehavior().set(action.behavior)
            }
            is ReaderSettingsAction.ToggleGrayscale -> {
                readerPreferences.grayscale().set(action.grayscale)
            }
            is ReaderSettingsAction.ToggleInvertedColors -> {
                readerPreferences.invertedColors().set(action.inverted)
            }
            is ReaderSettingsAction.ToggleCustomBrightness -> {
                readerPreferences.customBrightness().set(action.enable)
            }
            is ReaderSettingsAction.SetCustomBrightnessValue -> {
                readerPreferences.customBrightnessValue().set(action.value)
            }
            is ReaderSettingsAction.ToggleColorFilter -> {
                readerPreferences.colorFilter().set(action.enable)
            }
            is ReaderSettingsAction.SetColorFilterMode -> {
                readerPreferences.colorFilterMode().set(action.mode)
            }
            is ReaderSettingsAction.SetColorFilterValue -> {
                readerPreferences.colorFilterValue().set(action.value)
            }
            ReaderSettingsAction.OpenFullSettings -> {}
            ReaderSettingsAction.Dismiss -> {
                setSettingsSheetVisibility(false)
            }
        }
    }

    fun setChapterTitle(title: String) {
        mutableState.update { it.copy(chapterTitle = title) }
    }

    fun setShiftDoublePageState(show: Boolean, iconRes: Int? = null) {
        mutableState.update {
            it.copy(showShiftDoublePage = show, shiftDoublePageIconRes = iconRes)
        }
    }

    fun setSettingsSheetVisibility(visible: Boolean) {
        mutableState.update { it.copy(settingsSheetVisible = visible) }
    }

    fun setChaptersSheetVisibility(visible: Boolean) {
        mutableState.update { it.copy(chaptersSheetVisible = visible) }
    }

    fun setPageActionsPage(page: Pair<ReaderPage, ReaderPage?>?) {
        mutableState.update { it.copy(pageActionsPage = page) }
    }

    fun setOverlayNavigation(
        navigation: ViewerNavigation?,
        visible: Boolean,
        isLtr: Boolean,
        invertMode: ViewerNavigation.TappingInvertMode,
    ) {
        val regions = getNavigationRegionsUseCase(navigation, invertMode, isLtr)
        mutableState.update {
            it.copy(
                overlayNavigation = navigation,
                overlayVisible = visible,
                overlayIsLtr = isLtr,
                overlayInvertMode = invertMode,
                overlayRegions = regions,
            )
        }
    }

    fun setOverlayVisibility(visible: Boolean) {
        mutableState.update { state ->
            val regions =
                if (visible && state.overlayRegions.isEmpty() && state.overlayNavigation != null) {
                    getNavigationRegionsUseCase(
                        state.overlayNavigation,
                        state.overlayInvertMode,
                        state.overlayIsLtr,
                    )
                } else {
                    state.overlayRegions
                }
            state.copy(overlayVisible = visible, overlayRegions = regions)
        }
    }

    fun showNavigationOverlay() {
        mutableState.update { state ->
            val nav = state.overlayNavigation
            if (nav != null && nav !is DisabledNavigation) {
                val regions = getNavigationRegionsUseCase(nav, nav.invertMode, state.overlayIsLtr)
                state.copy(
                    overlayInvertMode = nav.invertMode,
                    overlayRegions = regions,
                    overlayVisible = true,
                )
            } else {
                state
            }
        }
    }

    fun dismissNavigationOverlay() {
        mutableState.update { it.copy(overlayVisible = false) }
    }

    fun setColorFilterOverlay(color: Int, mode: Int) {
        mutableState.update {
            it.copy(colorFilterOverlayColor = color, colorFilterOverlayMode = mode)
        }
    }

    fun setBrightnessOverlayAlpha(alpha: Float) {
        mutableState.update { it.copy(brightnessOverlayAlpha = alpha) }
    }

    data class State(
        val manga: MangaItem? = null,
        val viewerChapters: ViewerChapters? = null,
        val isLoadingAdjacentChapter: Boolean = false,
        val lastPage: Int? = null,
        // Fields for Compose-based Reader UI
        val currentPageText: String = "",
        val totalPagesText: String = "",
        val currentPageIndex: Int = 0,
        val totalPages: Int = 0,
        val menuVisible: Boolean = false,
        val menuStickyVisible: Boolean = false,
        val pageNumberVisible: Boolean = true,
        val isLoading: Boolean = false,
        val chapters: List<ReaderChapterItem> = emptyList(),
        val chapterRowUiModels: List<ReaderChapterRowUiModel> = emptyList(),
        // Hoisted UI state from ReaderActivity
        val viewerItems: List<ReaderUiItem> = emptyList(),
        val chapterTitle: String = "",
        val showShiftDoublePage: Boolean = false,
        val shiftDoublePageIconRes: Int? = null,
        val settingsSheetVisible: Boolean = false,
        val chaptersSheetVisible: Boolean = false,
        val pageActionsPage: Pair<ReaderPage, ReaderPage?>? = null,
        val overlayNavigation: ViewerNavigation? = null,
        val overlayVisible: Boolean = false,
        val overlayIsLtr: Boolean = true,
        val overlayInvertMode: ViewerNavigation.TappingInvertMode =
            ViewerNavigation.TappingInvertMode.NONE,
        val overlayRegions: List<NavigationRegionUiModel> = emptyList(),
        val brightnessOverlayAlpha: Float = 0f,
        val colorFilterOverlayColor: Int = 0,
        val colorFilterOverlayMode: Int = 0,
        val viewerPreferences: ReaderViewerPreferences = ReaderViewerPreferences(),
    )

    sealed class Event {
        data class Notify(@StringRes val stringRes: Int) : Event()

        object ReloadViewerChapters : Event()

        object ReloadMangaAndChapters : Event()

        data class SetOrientation(val orientation: Int) : Event()

        data class SetCoverResult(val result: SetAsCoverResult) : Event()

        data class SavedImage(val result: SaveImageResult) : Event()

        data class ShareImage(
            val file: UniFile,
            val page: ReaderPage,
            val extraPage: ReaderPage? = null,
        ) : Event()

        data class ShareTrackingError(val errors: List<Pair<TrackService, String?>>) : Event()
    }
}
