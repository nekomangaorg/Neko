package eu.kanade.tachiyomi.ui.manga

import android.net.Uri
import android.os.Build
import androidx.compose.ui.state.ToggleableState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.github.michaelbull.result.fold
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.runCatching
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.ArtworkImpl
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.SourceMergeManga
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.external.DexCreateThread
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.models.dto.AggregateVolume
import eu.kanade.tachiyomi.source.online.models.dto.asMdMap
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants.DownloadAction
import eu.kanade.tachiyomi.ui.manga.MangaConstants.NextUnreadChapter
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SortOption
import eu.kanade.tachiyomi.ui.manga.MangaConstants.applyToManga
import eu.kanade.tachiyomi.ui.manga.MergeConstants.IsMergedManga.No
import eu.kanade.tachiyomi.ui.manga.MergeConstants.IsMergedManga.Yes
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackAndService
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackDateChange
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import eu.kanade.tachiyomi.util.chapter.MissingChapterHolder
import eu.kanade.tachiyomi.util.chapter.getMissingChapters
import eu.kanade.tachiyomi.util.chapter.updateTrackChapterMarkedAsRead
import eu.kanade.tachiyomi.util.manga.MangaCoverMetadata
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.util.system.launchConfirmed
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.launchUI
import java.text.DateFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.manga.Stats
import org.nekomanga.domain.manga.getDescription
import org.nekomanga.domain.manga.toManga
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.domain.manga.uuid
import org.nekomanga.domain.network.message
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toTrackItem
import org.nekomanga.domain.track.toTrackServiceItem
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.ChapterDownloadState
import org.nekomanga.presentation.components.ChapterRowUiModel
import org.nekomanga.presentation.components.ChapterRowUiModelMapper
import org.nekomanga.presentation.components.ChapterUiAction
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.sheets.ArtworkSheetUiModelMapper
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSheetSearchResult
import org.nekomanga.presentation.components.sheets.MergeSheetUiState
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import org.nekomanga.presentation.components.sheets.TrackingDialogUiState
import org.nekomanga.presentation.components.sheets.TrackingSheetUiStateMapper
import org.nekomanga.presentation.components.sheets.TrackingUiAction
import org.nekomanga.presentation.components.toChapterDownloadState
import org.nekomanga.presentation.screens.Screens
import org.nekomanga.presentation.screens.manga.HeaderActionButtonMapper
import org.nekomanga.presentation.screens.settings.needsLocalNetworkHint
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.chapters.GetChapterFilterText
import org.nekomanga.usecases.chapters.OpenChapterUseCase
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.manga.MergeMangaUseCases
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class MangaViewModel(val mangaId: Long) : ViewModel() {

    class Factory(private val mangaId: Long) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MangaViewModel(mangaId) as T
        }
    }

    companion object {
        private const val DYNAMIC_COVER_UPDATE_DELAY_MS = 1000L
    }

    private val preferences: PreferencesHelper = Injekt.get()
    private val getDateFormatUseCase: GetDateFormatUseCase = Injekt.get()
    private val mangaDexPreferences: MangaDexPreferences = Injekt.get()
    val libraryPreferences: LibraryPreferences = Injekt.get()
    val securityPreferences: SecurityPreferences = Injekt.get()
    val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get()
    val coverCache: CoverCache = Injekt.get()
    val mangaRepository: MangaRepository = Injekt.get()
    val mangaAggregateRepository: MangaAggregateRepository = Injekt.get()
    val mergeMangaRepository: MergeMangaRepository = Injekt.get()

    val artworkRepository: ArtworkRepository = Injekt.get()

    val chapterRepository: ChapterRepository = Injekt.get()
    val historyRepository: HistoryRepository = Injekt.get()
    val trackRepository: TrackRepository = Injekt.get()
    val downloadManager: DownloadManager = Injekt.get()

    val appSnackbarManager: AppSnackbarManager = Injekt.get()
    val chapterItemFilter: ChapterItemFilter = Injekt.get()
    val sourceManager: SourceManager = Injekt.get()
    val isLoggedInToMangaDex: Boolean get() = loginHelper.isLoggedIn()
    private val loginHelper: MangaDexLoginHelper = Injekt.get()
    private val statusHandler: StatusHandler = Injekt.get()
    private val trackManager: TrackManager = Injekt.get()
    private val mangaUpdateCoordinator: MangaUpdateCoordinator = Injekt.get()
    private val storageManager: StorageManager = Injekt.get()
    private val chapterUseCases: ChapterUseCases = Injekt.get()
    private val trackUseCases: org.nekomanga.usecases.tracking.TrackUseCases = Injekt.get()
    private val categoryUseCases: CategoryUseCases = Injekt.get()

    private val mangaUseCases: MangaUseCases = Injekt.get()

    private val getFilterText = GetChapterFilterText(preferences.context)
    private val mergeMangaUseCases = MergeMangaUseCases()

    private var dynamicCoverUpdateJob: Job? = null
    private var shareJob: Job? = null
    private var openChapterJob: Job? = null
    private var searchJob: Job? = null
    private var mergeSearchJob: Job? = null
    @Volatile private var currentSearchQuery: String? = null

    private val _mangaDetailScreenState = MutableStateFlow(createInitialState())

    val mangaDetailScreenState: StateFlow<MangaConstants.MangaDetailScreenState> =
        _mangaDetailScreenState.asStateFlow()

    private val chapterSort = ChapterItemSort(chapterItemFilter, preferences)

    private data class MangaFilterState(
        val scanlators: Set<String>? = null,
        val languages: Set<String>? = null,
        val sortOption: SortOption? = null,
        val readFilter: Int? = null,
        val downloadedFilter: Int? = null,
        val bookmarkedFilter: Int? = null,
        val availableFilter: Int? = null,
        val hideChapterTitles: Boolean? = null,
        val forceGlobal: Boolean = false,
    )

    private data class HeaderActionsInput(
        val initialized: Boolean,
        val inLibrary: Boolean,
        val mergedCount: Int,
        val loggedIntoTrackers: Boolean,
        val trackServiceCount: Int,
    )

    private data class MergeSheetInputs(
        val isMerged: MergeConstants.IsMergedManga,
        val currentTitle: String,
        val originalTitle: String,
        val alternativeTitles: List<String>,
        val validMergeTypes: List<MergeType>,
    )

    private val _mangaFilterState = MutableStateFlow<MangaFilterState?>(null)
    private val _activeTrackingDialog = MutableStateFlow<TrackingDialogUiState?>(null)
    private val _selectedArtworkId = MutableStateFlow<String?>(null)
    private val _mergeSheetSearchResult =
        MutableStateFlow<MergeSheetSearchResult>(MergeSheetSearchResult.Initial)

    // Channel to debounce DB writes for filters
    private val _persistFilterChannel = Channel<Unit>(Channel.CONFLATED)

    // trySend fails unless this manga screen is collecting. AppSnackbarManager is app-wide, so the
    // snackbar can show on another screen, and a buffered tap from there would navigate once the
    // user comes back here.
    private val _navigation = Channel<NavKey>()

    /** Screens the manga screen should navigate to, sent by snackbar actions. */
    val navigation: Flow<NavKey> = _navigation.receiveAsFlow()

    private val _shareEvents = Channel<MangaConstants.MangaShareEvent>(Channel.BUFFERED)

    /** One-off events for launching share sheets and showing share errors. */
    val shareEvents: Flow<MangaConstants.MangaShareEvent> = _shareEvents.receiveAsFlow()

    private val _uiEvents = Channel<MangaUiEvent>(Channel.BUFFERED)

    /** One-shot UI events for opening the reader, opening web views, or showing notices. */
    val uiEvents: Flow<MangaUiEvent> = _uiEvents.receiveAsFlow()

    /**
     * MACRO-LEVEL PERFORMANCE OPTIMIZATION (Overclock):
     *
     * Why: Previously, these database flows (`mangaFlow`, `historyFlow`, `artworkFlow`, etc.) were
     * standard cold flows. When they were combined inside the large `combine` block below, or when
     * collected multiple times due to UI state updates or rotation, they would each trigger
     * redundant database queries and re-execute expensive mapping operations. In complex screens
     * with many DB observers, this caused massive CPU spikes and unnecessary memory allocations as
     * the same data was fetched repeatedly.
     *
     * Architecture: By applying `.shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)`
     * to these intermediate flows, we fundamentally shift them from Cold to Hot streams.
     * - `viewModelScope` bounds the flow lifecycle to the ViewModel, preventing memory leaks.
     * - `SharingStarted.WhileSubscribed(5000)` ensures the upstream database subscription stays
     *   alive for 5 seconds after the last subscriber disconnects (e.g., during a configuration
     *   change like device rotation). This avoids tearing down and recreating the expensive DB
     *   query.
     * - `replay = 1` immediately emits the latest cached value to any new parallel collectors
     *   without needing a dummy initial value like `stateIn` would require.
     *
     * Impact: Reduces N database queries per observer down to exactly 1 query per active stream.
     * Massive reduction in UI thread blocking, measurement overhead, and GC thrashing.
     */
    val mangaFlow =
        mangaRepository
            .observeMangaById(mangaId)
            // Runs before mapNotNull, which drops the null of a deleted manga
            .onEach { manga ->
                _mangaDetailScreenState.update {
                    it.copy(general = it.general.copy(mangaNotFound = manga == null))
                }
            }
            .mapNotNull {
                it ?: return@mapNotNull null
                it.toMangaItem()
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val historyFlow =
        historyRepository
            .observeHistoryByMangaId(mangaId)
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val artworkFlow =
        artworkRepository
            .observeArtworkByMangaId(mangaId)
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val categoriesDataFlow =
        combine(
                categoryUseCases.getCategories.observe(),
                categoryUseCases.getCategories.observeCategoriesForManga(mangaId),
            ) { allCategories, currentCategories ->
                MangaConstants.CategoriesData(
                    all = allCategories,
                    current = currentCategories,
                )
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val tracksFlow =
        trackRepository
            .observeTracksForManga(mangaId)
            .map { tracks -> tracks.map { it.toTrackItem() }.toList() }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val mergedFlow =
        mergeMangaRepository
            .observeMergeMangaList(mangaId)
            .map { mergeMangaList ->
                when (mergeMangaList.isNotEmpty()) {
                    true -> Yes(mergeMangaList)
                    false -> No
                }
            }
            .distinctUntilChanged()
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    /**
     * MACRO-LEVEL PERFORMANCE OPTIMIZATION (Overclock):
     *
     * Why: Previously, this flow was performing a blocking database query
     * `db.getManga(mangaId).executeAsBlocking()!!` inside the `combine` block. Because this is a
     * hot flow observed by the UI, it forced the reactive pipeline to block the thread on every
     * emission of chapters or preferences, leading to stuttering, CPU spikes, and frame drops.
     *
     * Architecture: We injected the `mangaFlow` directly into this `combine` operator. By using the
     * emitted `mangaItem` instead of performing a synchronous query, the flow becomes fully
     * reactive and avoids I/O operations on the main flow dispatcher.
     *
     * SECOND MACRO-LEVEL PERFORMANCE OPTIMIZATION (Overclock):
     *
     * Why: Previously, `allChapterFlow` called `downloadManager.isChapterDownloaded` and
     * `downloadManager.getQueuedDownloadOrNull` inside an O(N) map loop for every single chapter.
     * Since `getQueuedDownloadOrNull` iterates over the list of active downloads, this created an
     * O(N*M) bottleneck where N is chapters and M is queued items. In addition, checking the cache
     * for downloaded chapters unconditionally causes redundant overhead.
     *
     * Architecture: We perform a bulk O(1) hashmap association of the queued downloads before the
     * loop. We also check if the total `downloadCount` is 0 to completely bypass the O(N)
     * evaluation of `isChapterDownloaded` on un-downloaded manga, saving thousands of redundant
     * string allocations and map lookups on large libraries.
     */
    val allChapterFlow =
        combine(
                chapterRepository.observeChaptersForManga(mangaId),
                mangaFlow,
                mangaDexPreferences.blockedGroups().changes(),
                mangaDexPreferences.blockedUploaders().changes(),
            ) { dbChapters, mangaItem, blockedGroups, blockedUploaders ->
                val dbManga = mangaItem.toManga()

                // Pre-compute O(1) lookups outside the loop to prevent O(N*M) thrashing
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
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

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
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    init {
        combine(
                _mangaDetailScreenState
                    .map {
                        Triple(
                            it.track.loggedInTrackService,
                            it.track.tracks,
                            it.manga.inLibrary,
                        )
                    }
                    .distinctUntilChanged(),
                _activeTrackingDialog,
            ) { (services, tracks, inLibrary), activeDialog ->
                TrackingSheetUiStateMapper.map(
                    services = services,
                    tracks = tracks,
                    inLibrary = inLibrary,
                    dateFormat = getDateFormat(),
                    activeDialog = activeDialog,
                )
            }
            .distinctUntilChanged()
            .onEach { trackingSheetUiState ->
                _mangaDetailScreenState.update {
                    it.copy(track = it.track.copy(trackingSheetUiState = trackingSheetUiState))
                }
            }
            .launchIn(viewModelScope)

        combine(
                _mangaDetailScreenState
                    .map { it.manga.alternativeArtwork to it.manga.inLibrary }
                    .distinctUntilChanged(),
                _selectedArtworkId,
            ) { (alternativeArtwork, inLibrary), selectedId ->
                ArtworkSheetUiModelMapper.map(
                    alternativeArtwork = alternativeArtwork,
                    selectedArtworkId = selectedId,
                    inLibrary = inLibrary,
                )
            }
            .distinctUntilChanged()
            .onEach { artworkSheetUiModel ->
                _mangaDetailScreenState.update {
                    it.copy(manga = it.manga.copy(artworkSheetUiModel = artworkSheetUiModel))
                }
            }
            .launchIn(viewModelScope)

        _mangaDetailScreenState
            .map { state ->
                val mergedCount =
                    when (val merged = state.manga.isMerged) {
                        is Yes -> merged.mergedMangaList.size
                        is No -> 0
                    }
                HeaderActionsInput(
                    initialized = state.manga.initialized,
                    inLibrary = state.manga.inLibrary,
                    mergedCount = mergedCount,
                    loggedIntoTrackers = state.track.loggedInTrackService.isNotEmpty(),
                    trackServiceCount = state.track.trackServiceCount,
                )
            }
            .distinctUntilChanged()
            .map { input ->
                HeaderActionButtonMapper.map(
                    initialized = input.initialized,
                    inLibrary = input.inLibrary,
                    mergedCount = input.mergedCount,
                    loggedIntoTrackers = input.loggedIntoTrackers,
                    trackServiceCount = input.trackServiceCount,
                )
            }
            .distinctUntilChanged()
            .onEach { headerActions ->
                _mangaDetailScreenState.update {
                    it.copy(manga = it.manga.copy(headerActions = headerActions))
                }
            }
            .launchIn(viewModelScope)

        mergedFlow
            .onEach { isMerged ->
                _mangaDetailScreenState.update {
                    it.copy(manga = it.manga.copy(isMerged = isMerged))
                }
            }
            .launchIn(viewModelScope)

        combine(
                _mangaDetailScreenState
                    .map {
                        MergeSheetInputs(
                            isMerged = it.manga.isMerged,
                            currentTitle = it.manga.currentTitle,
                            originalTitle = it.manga.originalTitle,
                            alternativeTitles = it.manga.alternativeTitles,
                            validMergeTypes = it.merge.validMergeTypes,
                        )
                    }
                    .distinctUntilChanged(),
                _mergeSheetSearchResult,
            ) { inputs, searchResults ->
                withContext(Dispatchers.Default) {
                    buildMergeSheetUiState(
                        isMerged = inputs.isMerged,
                        currentTitle = inputs.currentTitle,
                        originalTitle = inputs.originalTitle,
                        alternativeTitles = inputs.alternativeTitles,
                        validMergeTypes = inputs.validMergeTypes,
                        searchResults = searchResults,
                    )
                }
            }
            .distinctUntilChanged()
            .onEach { mergeSheetUiState ->
                _mangaDetailScreenState.update {
                    it.copy(merge = it.merge.copy(mergeSheetUiState = mergeSheetUiState))
                }
            }
            .launchIn(viewModelScope)

        viewModelScope.launchIO {
            if (mangaRepository.getMangaById(mangaId)?.initialized == false) {
                onRefresh()
            }
        }

        // Debouncer for persisting filters to DB
        viewModelScope.launchIO {
            @OptIn(FlowPreview::class)
            _persistFilterChannel.receiveAsFlow().debounce(2000).collect {
                val manga = getDbManga() ?: return@collect
                val filterState = _mangaFilterState.value ?: return@collect

                // Apply state to DB object using the consolidated logic
                filterState.applyToManga(manga, mangaDetailsPreferences)

                mangaRepository.updateManga(manga)
                mangaRepository.updateChapterFlags(manga)
                mangaRepository.updateScanlatorFilter(manga)
                mangaRepository.updateLanguageFilter(manga)
            }
        }

        initialLoad()
        observeDownloads()

        viewModelScope.launchIO {
            combine(
                    combine(mangaFlow, staticChapterDataFlow, categoriesDataFlow, ::Triple),
                    combine(artworkFlow, tracksFlow, mergedFlow, ::Triple),
                    combine(
                        _mangaFilterState,
                        mangaDetailsPreferences.dynamicCovers().changes(),
                        historyFlow,
                        ::Triple,
                    ),
                ) {
                    (mangaItem, staticChapterData, categoriesData),
                    (artworkList, tracks, IsMerged),
                    (filterState, dynamicCover, history) ->
                    withContext(Dispatchers.Default) {
                        val effectiveManga =
                            if (filterState != null) {
                                val tempManga = mangaItem.toManga()
                                // Apply state to in-memory object using consolidated logic
                                filterState.applyToManga(tempManga, mangaDetailsPreferences)
                                tempManga.toMangaItem()
                            } else {
                                mangaItem
                            }

                        if (!effectiveManga.initialized) {
                            AllInfo(
                                mangaItem = MangaItem(title = effectiveManga.title),
                                artwork = createCurrentArtwork(effectiveManga),
                            )
                        } else {

                            if (dynamicCover && effectiveManga.favorite) {
                                dynamicCoverUpdateJob?.cancel()
                                dynamicCoverUpdateJob = viewModelScope.launchIO {
                                    delay(DYNAMIC_COVER_UPDATE_DELAY_MS)
                                    val lastReadChapterId =
                                        history.maxByOrNull { it.last_read }?.chapter_id
                                    updateDynamicCover(
                                        effectiveManga = effectiveManga,
                                        lastReadChapterId = lastReadChapterId,
                                        allChapters = staticChapterData.allChapters,
                                        artworkList = artworkList,
                                    )
                                }
                            }

                            val artwork = createCurrentArtwork(effectiveManga)

                            val alternativeArtwork =
                                createAltArtwork(
                                    manga = effectiveManga,
                                    currentArtwork = artwork,
                                    dbArtwork = artworkList,
                                    useDynamicCover = dynamicCover,
                                )

                            if (
                                (staticChapterData.allScanlators.size +
                                    staticChapterData.allUploaders.size +
                                    staticChapterData.allSources.size) <= 1 &&
                                    !effectiveManga.filteredScanlators.isEmpty()
                            ) {
                                val manga =
                                    effectiveManga.copy(filteredScanlators = listOf()).toManga()
                                mangaRepository.updateManga(manga)
                            }

                            val activeChapters =
                                chapterSort
                                    .getChaptersSorted(
                                        effectiveManga.toManga(),
                                        staticChapterData.allChapters,
                                    )
                                    .toList()

                            val nextUnread = getNextUnread(effectiveManga, activeChapters)
                            val activeChapterRows = ChapterRowUiModelMapper.mapList(activeChapters)

                            val allChapterInfo =
                                AllChapterInfo(
                                    nextUnread = nextUnread,
                                    activeChapters = activeChapters,
                                    activeChapterRows = activeChapterRows,
                                    allChapters = staticChapterData.allChapters,
                                    missingChapters = staticChapterData.missingChapters,
                                    allScanlators = staticChapterData.allScanlators,
                                    allUploaders = staticChapterData.allUploaders,
                                    allSources = staticChapterData.allSources,
                                    allLanguages = staticChapterData.allLanguages,
                                )

                            val loggedInTrackerService =
                                trackManager.services
                                    .mapNotNull {
                                        if (it.value.isLogged()) it.value.toTrackServiceItem()
                                        else null
                                    }
                                    .toList()

                            val trackCount = loggedInTrackerService.count { service ->
                                tracks.any { track ->
                                    service.id == track.trackServiceId &&
                                        (!service.isMdList ||
                                            !FollowStatus.isUnfollowed(track.status))
                                }
                            }

                            val displayFilter = getChapterDisplay(effectiveManga)
                            val sortFilter = getSortFilter(effectiveManga)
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

                            AllInfo(
                                mangaItem = effectiveManga,
                                isMerged = IsMerged,
                                dynamicCover = dynamicCover,
                                chapterDisplay = displayFilter,
                                chapterSourceFilter = sourceFilter,
                                chapterScanlatorFilter = scanlatorFilter,
                                chapterLanguageFilter = languageFilter,
                                chapterSortFilter = sortFilter,
                                chapterFilterText = chapterFilterText,
                                allCategories = categoriesData.all.toList(),
                                mangaCategories = categoriesData.current.toList(),
                                allChapterInfo = allChapterInfo,
                                artwork = artwork,
                                altArtwork = alternativeArtwork,
                                tracks = tracks,
                                loggedInTrackerService = loggedInTrackerService,
                                trackServiceCount = trackCount,
                            )
                        }
                    }
                }
                .distinctUntilChanged()
                .collectLatest { allInfo ->
                    val activeQuery = currentSearchQuery
                    val updatedSearchChapters =
                        if (activeQuery != null) {
                            filterChaptersByQuery(
                                allInfo.allChapterInfo.activeChapters,
                                activeQuery,
                            )
                        } else {
                            null
                        }
                    val updatedSearchChapterRows = updatedSearchChapters?.let {
                        ChapterRowUiModelMapper.mapList(it)
                    }
                    _mangaDetailScreenState.update {
                        it.copy(
                            general =
                                it.general.copy(
                                    vibrantColor = MangaCoverMetadata.getVibrantColor(mangaId),
                                    isRefreshing = allInfo.isRefreshing,
                                    searchChapters =
                                        updatedSearchChapters ?: it.general.searchChapters,
                                    searchChapterRows =
                                        updatedSearchChapterRows ?: it.general.searchChapterRows,
                                ),
                            manga =
                                it.manga.copy(
                                    alternativeTitles = allInfo.mangaItem.altTitles,
                                    artist = allInfo.mangaItem.artist,
                                    author = allInfo.mangaItem.author,
                                    alternativeArtwork = allInfo.altArtwork,
                                    artworkSheetUiModel =
                                        ArtworkSheetUiModelMapper.map(
                                            alternativeArtwork = allInfo.altArtwork,
                                            selectedArtworkId = _selectedArtworkId.value,
                                            inLibrary = allInfo.mangaItem.favorite,
                                        ),
                                    currentArtwork = allInfo.artwork,
                                    currentDescription = allInfo.mangaItem.getDescription(),
                                    currentTitle =
                                        allInfo.mangaItem.userTitle.ifEmpty {
                                            allInfo.mangaItem.title
                                        },
                                    externalLinks = allInfo.mangaItem.externalLinks.mapNotNull { link ->
                                        if (link is DexCreateThread) {
                                            if (!isLoggedInToMangaDex) return@mapNotNull null
                                            link.createAction = createMangaThreadAction()
                                        }
                                        link
                                    },
                                    genres = allInfo.mangaItem.genre,
                                    initialized = allInfo.mangaItem.initialized,
                                    inLibrary = allInfo.mangaItem.favorite,
                                    uuid = allInfo.mangaItem.uuid().ifBlank { it.manga.uuid },
                                    isMerged = allInfo.isMerged,
                                    isPornographic =
                                        allInfo.mangaItem.contentRating.equals(
                                            MdConstants.ContentRating.pornographic,
                                            ignoreCase = true,
                                        ),
                                    langFlag = allInfo.mangaItem.langFlag,
                                    missingChapters = allInfo.mangaItem.missingChapters,
                                    originalTitle = allInfo.mangaItem.title,
                                    stats =
                                        Stats(
                                            rating = allInfo.mangaItem.rating,
                                            follows = allInfo.mangaItem.users,
                                            threadId = allInfo.mangaItem.threadId,
                                            repliesCount = allInfo.mangaItem.repliesCount,
                                        ),
                                    status = allInfo.mangaItem.status,
                                    lastVolume = allInfo.mangaItem.lastVolumeNumber,
                                    lastChapter = allInfo.mangaItem.lastChapterNumber,
                                    estimatedMissingChapters =
                                        allInfo.allChapterInfo.missingChapters.estimatedChapters,
                                ),
                            chapters =
                                it.chapters.copy(
                                    activeChapters = allInfo.allChapterInfo.activeChapters,
                                    activeChapterRows = allInfo.allChapterInfo.activeChapterRows,
                                    nextUnreadChapter = allInfo.allChapterInfo.nextUnread,
                                    chapterFilter = allInfo.chapterDisplay,
                                    chapterFilterText = allInfo.chapterFilterText,
                                    chapterSortFilter = allInfo.chapterSortFilter,
                                    chapterScanlatorFilter = allInfo.chapterScanlatorFilter,
                                    chapterSourceFilter = allInfo.chapterSourceFilter,
                                    chapterLanguageFilter = allInfo.chapterLanguageFilter,
                                    allChapters = allInfo.allChapterInfo.allChapters,
                                    allSources = allInfo.allChapterInfo.allSources,
                                    allScanlators = allInfo.allChapterInfo.allScanlators,
                                    allUploaders = allInfo.allChapterInfo.allUploaders,
                                    allLanguages = allInfo.allChapterInfo.allLanguages,
                                ),
                            category =
                                it.category.copy(
                                    allCategories = allInfo.allCategories,
                                    currentCategories = allInfo.mangaCategories,
                                ),
                            track =
                                it.track.copy(
                                    tracks = allInfo.tracks,
                                    loggedInTrackService = allInfo.loggedInTrackerService,
                                    trackServiceCount = allInfo.trackServiceCount,
                                    trackingSheetUiState =
                                        TrackingSheetUiStateMapper.map(
                                            services = allInfo.loggedInTrackerService,
                                            tracks = allInfo.tracks,
                                            inLibrary = allInfo.mangaItem.favorite,
                                            dateFormat = getDateFormat(),
                                            activeDialog = _activeTrackingDialog.value,
                                        ),
                                ),
                        )
                    }

                    if (_mangaDetailScreenState.value.general.firstLoad) {
                        syncChaptersReadStatus()
                        autoAddTrackers(
                            allInfo.mangaItem,
                            allInfo.loggedInTrackerService,
                            allInfo.tracks,
                        )
                        _mangaDetailScreenState.update {
                            it.copy(general = it.general.copy(firstLoad = false))
                        }
                    }

                    if (allInfo.mangaItem.initialized) {
                        viewModelScope.launchIO {
                            mangaUseCases.updateMangaStatusAndMissingCount(
                                allInfo.mangaItem.toManga(),
                            )
                        }
                    }
                }
        }
    }

    fun onRefresh(isMerging: Boolean = false, isUnmerging: Boolean = false) {
        TimberKt.d { "On Refresh called" }
        viewModelScope.launchIO {
            if (!isOnline()) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.no_network_connection,
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
                return@launchIO
            }

            val mangaItem = getDbManga()?.toMangaItem() ?: return@launchIO

            _mangaDetailScreenState.update {
                it.copy(general = it.general.copy(isRefreshing = true))
            }

            mangaUpdateCoordinator
                .update(mangaItem = mangaItem, isMerging = isMerging)
                .onCompletion {
                    _mangaDetailScreenState.update {
                        it.copy(general = it.general.copy(isRefreshing = false))
                    }
                }
                .catch { e ->
                    e.message?.let {
                        appSnackbarManager.showSnackbar(
                            SnackbarState(
                                message = it,
                                snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                            ),
                        )
                    }
                }
                .collect { result ->
                    when (result) {
                        is MangaResult.Error -> {
                            appSnackbarManager.showSnackbar(
                                result.toSnackbarState(
                                    snackbarColor =
                                        _mangaDetailScreenState.value.general.snackbarColor,
                                    localNetworkHint =
                                        preferences.context.needsLocalNetworkHint(result.mergeType),
                                    openMergeSettings = {
                                        _navigation.trySend(
                                            Screens.Settings.Main(Screens.Settings.MergeSource),
                                        )
                                    },
                                ),
                            )
                        }

                        is MangaResult.Success -> {
                            syncChaptersReadStatus()
                            val mangaItem = getDbManga()?.toMangaItem() ?: return@collect

                            autoAddTrackers(
                                mangaItem,
                                mangaDetailScreenState.value.track.loggedInTrackService,
                                mangaDetailScreenState.value.track.tracks,
                            )
                        }

                        is MangaResult.ChaptersRemoved -> {
                            var removedChapters =
                                mangaDetailScreenState.value.chapters.allChapters.filter {
                                    it.chapter.id in result.chapterIdsRemoved && it.isDownloaded
                                }

                            if (removedChapters.isNotEmpty()) {
                                if (!isUnmerging) {
                                    when (preferences.deleteRemovedChapters().get()) {
                                        2 -> deleteChapters(removedChapters)
                                        1 -> Unit
                                        else -> {
                                            _mangaDetailScreenState.update {
                                                it.copy(
                                                    general =
                                                        it.general.copy(
                                                            removedChapters =
                                                                removedChapters.toList(),
                                                        ),
                                                )
                                            }
                                        }
                                    }
                                } else if (!libraryPreferences.enableLocalChapters().get()) {
                                    var mergeRemoved = emptyList<Chapter>()
                                    removedChapters
                                        .partition { it.chapter.isMergedChapter() }
                                        .apply {
                                            mergeRemoved =
                                                this.first.map {
                                                    it.chapter.toSChapter().toChapter()
                                                }
                                            removedChapters = this.second
                                        }

                                    try {
                                        val dbManga = getDbManga() ?: return@collect
                                        downloadManager.deleteChapters(dbManga, mergeRemoved)
                                    } catch (e: Exception) {
                                        TimberKt.e(e) {
                                            "Failed to delete chapters for merged manga"
                                        }
                                    }
                                    chapterRepository.deleteChapters(mergeRemoved)
                                }
                            }
                        }

                        else -> Unit
                    }
                }
        }
    }

    /** Delete the list of chapters */
    fun deleteChapters(
        chapterItems: List<ChapterItem>,
        isEverything: Boolean = false,
        canUndo: Boolean = false,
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
                            snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                        ),
                    )
                } else {
                    delete()
                }
            } else {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.no_chapters_to_delete,
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
            }
        }
    }

    fun createMangaFolder() {
        viewModelScope.launchIO { getManga()?.let { downloadManager.createMangaFolder(it) } }
    }

    fun markPreviousChapters(chapterItem: ChapterItem, read: Boolean) {
        val chapterList =
            if (mangaDetailScreenState.value.general.isSearching) {
                mangaDetailScreenState.value.general.searchChapters
            } else {
                mangaDetailScreenState.value.chapters.activeChapters
            }

        val result = chapterUseCases.markPreviousChapters(chapterItem, chapterList, read)
        if (result != null) {
            val (chaptersToMark, action) = result
            markChapters(chaptersToMark, action)
        }
    }

    fun markChapters(
        chapterItems: List<ChapterItem>,
        markAction: ChapterMarkActions,
        skipSync: Boolean = false,
    ) {
        viewModelScope.launchIO {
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
                        // dont delete bookmarked chapters
                        deleteChapters(
                            updatedChapterList.mapNotNull {
                                if (it.chapter.canDeleteChapter()) ChapterItem(chapter = it.chapter)
                                else null
                            },
                            updatedChapterList.size ==
                                mangaDetailScreenState.value.chapters.allChapters.size,
                        )
                    }
                    // get the highest chapter number and update tracking for it
                    updatedChapterList
                        .maxByOrNull { it.chapter.chapterNumber.toInt() }
                        ?.let {
                            kotlin
                                .runCatching {
                                    updateTrackChapterMarkedAsRead(
                                        it.chapter.toDbChapter(),
                                        mangaId,
                                    )
                                }
                                .onFailure {
                                    TimberKt.e(it) {
                                        "Failed to update track chapter marked as read"
                                    }
                                    viewModelScope.launchIO {
                                        appSnackbarManager.showSnackbar(
                                            SnackbarState(
                                                "Error trying to update tracked chapter marked as read ${it.message}",
                                                snackBarColor =
                                                    _mangaDetailScreenState.value.general
                                                        .snackbarColor,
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
                            viewModelScope.launchIO {
                                val originalDbChapters =
                                    updatedChapterList.map { it.chapter }.map { it.toDbChapter() }
                                chapterRepository.updateChaptersProgress(originalDbChapters)
                            }
                        },
                        dismissAction = { launchConfirmed { finalizeChapters() } },
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
            } else {
                finalizeChapters()
            }
        }
    }

    /** Handles user interactions emitted by [ChapterRow]. */
    fun onChapterUiAction(action: ChapterUiAction) {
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

    /** Validates and opens a chapter in the reader, emitting a notice if unavailable. */
    fun openChapter(chapterId: Long) {
        if (openChapterJob?.isActive == true) return
        openChapterJob = viewModelScope.launchIO {
            when (val result = chapterUseCases.openChapter(mangaId, chapterId)) {
                is OpenChapterUseCase.OpenResult.Success -> {
                    _uiEvents.send(MangaUiEvent.OpenReader(result.manga, result.chapter))
                }
                is OpenChapterUseCase.OpenResult.UnsupportedScanlator -> {
                    _uiEvents.send(
                        MangaUiEvent.ShowNotice(
                            UiText.StringResource(
                                R.string.scanlator_not_supported_try_webview,
                                result.scanlator,
                            ),
                        ),
                    )
                }
                is OpenChapterUseCase.OpenResult.ChapterUnavailable -> {
                    _uiEvents.send(
                        MangaUiEvent.ShowNotice(
                            UiText.StringResource(R.string.chapter_not_available),
                        ),
                    )
                }
            }
        }
    }

    /** Opens the next unread chapter in the reader if one exists. */
    fun openNextUnreadChapter() {
        val chapterId =
            mangaDetailScreenState.value.chapters.nextUnreadChapter.simpleChapter?.id ?: return
        openChapter(chapterId)
    }

    /** Opens a chapter in the browser or WebView if it is available. */
    fun openChapterInWebView(chapterId: Long) {
        viewModelScope.launchIO {
            val chapter =
                findChapterItem(chapterId)?.chapter
                    ?: run {
                        TimberKt.w { "Chapter $chapterId not found for OpenInBrowser" }
                        return@launchIO
                    }
            if (chapter.isUnavailable) {
                _uiEvents.send(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
            } else {
                try {
                    val url = getChapterUrl(chapter)
                    _uiEvents.send(MangaUiEvent.OpenWebView(url = url, title = chapter.name))
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    TimberKt.e(e) { "Failed to resolve chapter URL for chapter $chapterId" }
                    _uiEvents.send(
                        MangaUiEvent.ShowNotice(
                            UiText.StringResource(R.string.chapter_not_available),
                        ),
                    )
                }
            }
        }
    }

    private fun findChapterItem(chapterId: Long): ChapterItem? {
        val state = mangaDetailScreenState.value
        return state.chapters.activeChapters.firstOrNull { it.chapter.id == chapterId }
            ?: state.general.searchChapters.firstOrNull { it.chapter.id == chapterId }
            ?: state.chapters.allChapters.firstOrNull { it.chapter.id == chapterId }
    }

    /** Downloads, cancels, or removes chapters after validating download eligibility. */
    fun downloadChapters(chapterItems: List<ChapterItem>, downloadAction: DownloadAction) {
        viewModelScope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            val allChapterSize = mangaDetailScreenState.value.chapters.allChapters.size
            when (downloadAction) {
                is DownloadAction.ImmediateDownload -> {
                    val item = chapterItems.firstOrNull() ?: return@launchIO
                    if (!validateSingleDownloadOrNotify(item)) return@launchIO
                    addToLibrarySnack()
                    downloadManager.startDownloadNow(item.chapter.toDbChapter())
                }

                is DownloadAction.DownloadAll -> {
                    val eligibleChapters =
                        mangaDetailScreenState.value.chapters.activeChapters.mapNotNull {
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
                        mangaDetailScreenState.value.chapters.activeChapters
                            // Use asSequence to avoid intermediate memory allocations during
                            // multiple list operations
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
                        mangaDetailScreenState.value.chapters.activeChapters.mapNotNull {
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
                        mangaDetailScreenState.value.chapters.activeChapters,
                        mangaDetailScreenState.value.chapters.activeChapters.size == allChapterSize,
                        true,
                    )

                is DownloadAction.RemoveRead -> {
                    val filteredChapters =
                        mangaDetailScreenState.value.chapters.activeChapters.filter {
                            it.chapter.read && it.isDownloaded
                        }
                    deleteChapters(filteredChapters, filteredChapters.size == allChapterSize, true)
                }

                is DownloadAction.Cancel ->
                    deleteChapters(chapterItems, chapterItems.size == allChapterSize)
            }
        }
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
                _uiEvents.send(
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
                _uiEvents.send(
                    MangaUiEvent.ShowNotice(
                        UiText.StringResource(R.string.chapter_not_available),
                    ),
                )
                false
            }
        }
    }

    /** Checks if a manga is favorited, if not then snack action to add to library */
    private fun addToLibrarySnack() {
        viewModelScope.launchIO {
            if (!_mangaDetailScreenState.value.manga.inLibrary) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.add_to_library,
                        actionLabelRes = R.string.add,
                        action = { toggleFavorite(true) },
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
            }
        }
    }

    suspend fun isOnline(): Boolean {
        val networkState = downloadManager.networkStateFlow().firstOrNull()
        return networkState?.isOnline == true
    }

    fun initialLoad() {
        // refresh tracking
        viewModelScope.launchIO {
            if (!isOnline()) return@launchIO

            trackUseCases.refreshTracking.refreshTracking(
                mangaId = mangaId,
                onRefreshError = { error, serviceNameRes, errorMessage ->
                    delay(3000)
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            message = errorMessage,
                            fieldRes = serviceNameRes,
                            messageRes = R.string.error_refreshing_,
                            snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                        ),
                    )
                },
                onChaptersToMarkRead = { chaptersToMark ->
                    markChapters(chaptersToMark, ChapterMarkActions.Read())
                },
            )
        }

        viewModelScope.launchIO {
            val validMergeTypes =
                mergeMangaUseCases.getAvailableMergeSources.getConfiguredMergeTypes()

            val loggedInServices =
                trackManager.services
                    .mapNotNull { service ->
                        if (service.value.isLogged()) service.value.toTrackServiceItem() else null
                    }
                    .toList()

            _mangaDetailScreenState.update {
                it.copy(
                    general =
                        it.general.copy(
                            incognitoMode = securityPreferences.incognitoMode().get(),
                            hasDefaultCategory = libraryPreferences.defaultCategory().get() != -1,
                            hideButtonText = mangaDetailsPreferences.hideButtonText().get(),
                            backdropSize = mangaDetailsPreferences.backdropSize().get(),
                            forcePortrait = mangaDetailsPreferences.forcePortrait().get(),
                            themeBasedOffCovers = mangaDetailsPreferences.autoThemeByCover().get(),
                            wrapAltTitles = mangaDetailsPreferences.wrapAltTitles().get(),
                            chapterSwipeRightAction =
                                mangaDetailsPreferences.chapterSwipeRightAction().get(),
                            chapterSwipeLeftAction =
                                mangaDetailsPreferences.chapterSwipeLeftAction().get(),
                        ),
                    track = it.track.copy(loggedInTrackService = loggedInServices),
                    manga =
                        it.manga.copy(
                            dynamicCovers = mangaDetailsPreferences.dynamicCovers().get(),
                        ),
                    merge = it.merge.copy(validMergeTypes = validMergeTypes),
                )
            }
        }
    }

    private fun createInitialState(): MangaConstants.MangaDetailScreenState {
        val manga = runBlocking { mangaRepository.getMangaById(mangaId)?.toMangaItem() }
        val currentTitle = manga?.let { it.userTitle.ifEmpty { it.title } } ?: ""
        val originalTitle = manga?.title ?: ""
        val alternativeTitles = manga?.altTitles ?: listOf()
        return MangaConstants.MangaDetailScreenState(
            general = MangaConstants.MangaScreenGeneralState(mangaNotFound = manga == null),
            manga =
                MangaConstants.MangaScreenMangaState(
                    uuid = manga?.uuid().orEmpty(),
                    currentTitle = currentTitle,
                    originalTitle = originalTitle,
                    alternativeTitles = alternativeTitles,
                    currentArtwork =
                        manga?.let { createCurrentArtwork(it) } ?: Artwork(mangaId = mangaId),
                ),
        )
    }

    private fun createCurrentArtwork(manga: MangaItem): Artwork {
        return Artwork(
            cover = manga.userCover,
            dynamicCover = manga.dynamicCover,
            inLibrary = manga.favorite,
            originalCover = manga.coverUrl,
            mangaId = mangaId,
        )
    }

    private fun createAltArtwork(
        manga: MangaItem,
        currentArtwork: Artwork,
        dbArtwork: List<ArtworkImpl>,
        useDynamicCover: Boolean,
    ): List<Artwork> {
        val quality = mangaDexPreferences.coverQuality().get()

        return dbArtwork
            .map { aw ->
                Artwork(
                    mangaId = aw.mangaId,
                    cover = MdUtil.cdnCoverUrl(manga.uuid(), aw.fileName, quality),
                    volume = aw.volume,
                    description = aw.description,
                    active =
                        when {
                            // Priority 1: User custom cover
                            currentArtwork.cover.isNotBlank() ->
                                currentArtwork.cover.contains(aw.fileName)
                            // Priority 2: Dynamic cover (if enabled and available)
                            useDynamicCover && currentArtwork.dynamicCover.isNotBlank() ->
                                currentArtwork.dynamicCover.contains(aw.fileName)
                            // Priority 3: Default cover
                            else -> currentArtwork.originalCover.contains(aw.fileName)
                        },
                )
            }
            .toList()
    }

    /** Get current sort filter */
    private fun getChapterDisplay(mangaItem: MangaItem): MangaConstants.ChapterDisplay {
        val manga = mangaItem.toManga()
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

    /** Used to filter sources, or scanlators/uploaders */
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

        return MangaConstants.ScanlatorFilter(scanlators = scanlatorOptions.toList())
    }

    /** Used to filter sources, or scanlators/uploaders */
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

        return MangaConstants.LanguageFilter(languages = languageOptions.toList())
    }

    private fun getSortFilter(mangaItem: MangaItem): MangaConstants.SortFilter {
        val manga = mangaItem.toManga()
        val sortOrder = manga.chapterOrder(mangaDetailsPreferences)
        val status =
            when (manga.sortDescending(mangaDetailsPreferences)) {
                true -> MangaConstants.SortState.Descending
                false -> MangaConstants.SortState.Ascending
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
        mangaItem: MangaItem,
        activeChapters: List<ChapterItem>,
    ): NextUnreadChapter {
        val nextChapter =
            chapterSort.getNextUnreadChapter(mangaItem.toManga(), activeChapters)?.chapter
        return nextChapter?.let { chapter ->
            val id =
                if (chapter.lastPageRead > 0) {
                    R.string.continue_reading_
                } else {
                    R.string.start_reading_
                }

            val chapterText =
                when {
                    chapter.volume.isNotEmpty() -> "Vol. ${chapter.volume} ${chapter.chapterText}"
                    else -> chapter.chapterText
                }

            NextUnreadChapter(
                text = UiText.StringResource(id, chapterText),
                simpleChapter = chapter,
            )
        } ?: NextUnreadChapter()
    }

    fun onSearch(searchQuery: String?) {
        currentSearchQuery = searchQuery
        searchJob?.cancel()
        searchJob = viewModelScope.launchIO {
            val searchActive = searchQuery != null
            val filteredList =
                if (searchActive) {
                    filterChaptersByQuery(
                        mangaDetailScreenState.value.chapters.activeChapters,
                        searchQuery,
                    )
                } else {
                    emptyList()
                }
            val filteredRows = ChapterRowUiModelMapper.mapList(filteredList)

            _mangaDetailScreenState.update {
                it.copy(
                    general =
                        it.general.copy(
                            isSearching = searchActive,
                            searchChapters = filteredList,
                            searchChapterRows = filteredRows,
                        ),
                )
            }
        }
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

    fun addNewCategory(newCategory: String) {
        viewModelScope.launchIO { categoryUseCases.modifyCategory.addNewCategory(newCategory) }
    }

    fun updateMangaCategories(enabledCategories: List<CategoryItem>) {
        viewModelScope.launchIO {
            categoryUseCases.modifyCategory.updateMangaCategories(mangaId, enabledCategories)
        }
    }

    fun copiedToClipboard(message: String) {
        viewModelScope.launchIO {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string._copied_to_clipboard,
                        message = message,
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
            }
        }
    }

    fun setAltTitle(title: String?) {
        viewModelScope.launchNonCancellable {
            val previousTitle = mangaDetailScreenState.value.manga.currentTitle

            val dbManga =
                mangaUseCases.modifyManga.setAltTitle(mangaId, title) ?: return@launchNonCancellable

            appSnackbarManager.showSnackbar(
                SnackbarState(
                    messageRes = R.string.updated_title_to_,
                    message = dbManga.user_title,
                    actionLabelRes = R.string.undo,
                    action = { setAltTitle(previousTitle) },
                    snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                ),
            )
        }
    }

    /** Toggle a manga as favorite */
    fun toggleFavorite(shouldAddToDefaultCategory: Boolean) {
        viewModelScope.launchIO {
            val editManga = mangaUseCases.modifyManga.toggleFavorite(mangaId) ?: return@launchIO

            // Add to trackers if it was added to favorites
            if (editManga.favorite) {
                autoAddTrackers(
                    editManga.toMangaItem(),
                    mangaDetailScreenState.value.track.loggedInTrackService,
                    mangaDetailScreenState.value.track.tracks,
                )
            }
            // add to the default category if it exists and the user has the option set
            if (
                shouldAddToDefaultCategory &&
                    mangaDetailScreenState.value.general.hasDefaultCategory
            ) {
                val defaultCategoryId = libraryPreferences.defaultCategory().get()
                mangaDetailScreenState.value.category.allCategories
                    .firstOrNull { defaultCategoryId == it.id }
                    ?.let { updateMangaCategories(listOf(it)) }
            }
        }
    }

    fun onTrackingUiAction(action: TrackingUiAction) {
        val trackState = _mangaDetailScreenState.value.track
        val services = trackState.loggedInTrackService
        val tracks = trackState.tracks
        when (action) {
            is TrackingUiAction.OpenStatusDialog -> {
                _activeTrackingDialog.value =
                    TrackingSheetUiStateMapper.buildStatusDialog(action.serviceId, services, tracks)
            }
            is TrackingUiAction.OpenScoreDialog -> {
                _activeTrackingDialog.value =
                    TrackingSheetUiStateMapper.buildScoreDialog(action.serviceId, services, tracks)
            }
            is TrackingUiAction.OpenChapterDialog -> {
                _activeTrackingDialog.value =
                    TrackingSheetUiStateMapper.buildChapterDialog(
                        action.serviceId,
                        services,
                        tracks,
                    )
            }
            is TrackingUiAction.OpenRemoveDialog -> {
                _activeTrackingDialog.value =
                    TrackingSheetUiStateMapper.buildRemoveDialog(action.serviceId, services, tracks)
            }
            TrackingUiAction.DismissDialog,
            is TrackingUiAction.SearchTracker,
            is TrackingUiAction.OpenDateSheet -> {
                _activeTrackingDialog.value = null
            }
            is TrackingUiAction.UpdateStatus -> {
                _activeTrackingDialog.value = null
                resolveTrackAndService(action.serviceId, services, tracks)?.let {
                    updateTrackStatus(action.statusIndex, it)
                }
            }
            is TrackingUiAction.UpdateScore -> {
                _activeTrackingDialog.value = null
                resolveTrackAndService(action.serviceId, services, tracks)?.let {
                    updateTrackScore(action.scoreIndex, it)
                }
            }
            is TrackingUiAction.UpdateChapter -> {
                _activeTrackingDialog.value = null
                resolveTrackAndService(action.serviceId, services, tracks)?.let {
                    updateTrackChapter(action.newChapter, it)
                }
            }
            is TrackingUiAction.RemoveTracking -> {
                _activeTrackingDialog.value = null
                services
                    .firstOrNull { it.id == action.serviceId }
                    ?.let { service -> removeTracking(action.alsoRemoveFromTracker, service) }
            }
            is TrackingUiAction.OpenLink -> Unit
        }
    }

    private fun resolveTrackAndService(
        serviceId: Int,
        services: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ): TrackAndService? {
        val service = services.firstOrNull { it.id == serviceId } ?: return null
        val track = tracks.firstOrNull { it.trackServiceId == serviceId } ?: return null
        return TrackAndService(track, service)
    }

    /** Update tracker with new status */
    fun updateTrackStatus(statusIndex: Int, trackAndService: TrackAndService) {
        viewModelScope.launchIO {
            val trackingUpdate = trackUseCases.updateTrackStatus.await(statusIndex, trackAndService)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    /** Update tracker with new score */
    fun updateTrackScore(scoreIndex: Int, trackAndService: TrackAndService) {
        viewModelScope.launchIO {
            val trackingUpdate = trackUseCases.updateTrackScore.await(scoreIndex, trackAndService)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    /** Update the tracker with the new chapter information */
    fun updateTrackChapter(newChapterNumber: Int, trackAndService: TrackAndService) {
        viewModelScope.launchIO {
            val trackingUpdate =
                trackUseCases.updateTrackChapter.await(newChapterNumber, trackAndService)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    /** Update the tracker with the start/finished date */
    fun updateTrackDate(trackDateChange: TrackDateChange) {
        viewModelScope.launchIO {
            val trackingUpdate = trackUseCases.updateTrackDate.await(trackDateChange)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    /** Search Tracker */
    fun searchTracker(title: String, service: TrackServiceItem) {
        viewModelScope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            val previouslyTracked =
                mangaDetailScreenState.value.track.tracks.firstOrNull {
                    service.id == it.trackServiceId
                } != null

            val result =
                trackUseCases.searchTracker.awaitNonFlow(title, service, dbManga, previouslyTracked)
            _mangaDetailScreenState.update {
                it.copy(track = it.track.copy(trackSearchResult = result))
            }
        }
    }

    /** Register tracker with service */
    fun registerTracking(trackAndService: TrackAndService) {
        viewModelScope.launchIO {
            val trackingUpdate = trackUseCases.registerTracking.await(trackAndService, mangaId)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    /** Remove a tracker with an option to remove it from the tracking service */
    fun removeTracking(alsoRemoveFromTracker: Boolean, service: TrackServiceItem) {
        viewModelScope.launchIO {
            val trackingUpdate =
                trackUseCases.removeTracking.await(alsoRemoveFromTracker, service, mangaId)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    /** Handle the TrackingUpdate */
    private suspend fun handleTrackingUpdate(trackingUpdate: TrackingUpdate) {
        if (trackingUpdate is TrackingUpdate.Error) {
            TimberKt.e(trackingUpdate.exception) { "handle tracking update had error" }
            appSnackbarManager.showSnackbar(
                SnackbarState(
                    message = trackingUpdate.message,
                    snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                ),
            )
        }
    }

    private fun buildMergeSheetUiState(
        isMerged: MergeConstants.IsMergedManga,
        currentTitle: String,
        originalTitle: String,
        alternativeTitles: List<String>,
        validMergeTypes: List<MergeType>,
        searchResults: MergeSheetSearchResult,
    ): MergeSheetUiState {
        val mergedMangaList =
            when (isMerged) {
                is Yes -> isMerged.mergedMangaList
                is No -> emptyList()
            }
        val currentlyMergedTypes = mergedMangaList.map { it.mergeType.id }.toSet()
        val availableSources =
            mergeMangaUseCases.getAvailableMergeSources(
                validMergeTypes = validMergeTypes,
                currentlyMergedTypes = currentlyMergedTypes,
            )
        val mergedItems =
            mergeMangaUseCases.getAvailableMergeSources.mapMergedItems(mergedMangaList)
        val altTitles = buildList {
            if (originalTitle.isNotBlank()) {
                add(originalTitle)
            }
            addAll(alternativeTitles.filter { it.isNotBlank() })
        }
        return MergeSheetUiState(
            isMerged = isMerged is Yes,
            title = currentTitle,
            altTitles = altTitles,
            mergedItems = mergedItems,
            availableSources = availableSources,
            searchResults = searchResults,
        )
    }

    /** Remove merged manga entry */
    fun removeMergedManga(mergedItem: MergedItemUiModel) {
        viewModelScope.launchIO {
            val mergeManga =
                (_mangaDetailScreenState.value.manga.isMerged as? Yes)
                    ?.mergedMangaList
                    ?.firstOrNull {
                        (mergedItem.id != null && it.id == mergedItem.id) ||
                            (it.mergeType == mergedItem.mergeType && it.url == mergedItem.url)
                    }
                    ?: MergeMangaImpl(
                        id = mergedItem.id,
                        mangaId = mangaId,
                        coverUrl = mergedItem.coverUrl,
                        url = mergedItem.url,
                        title = mergedItem.title,
                        mergeType = mergedItem.mergeType,
                    )
            val removed = mergeMangaUseCases.removeMergedManga.execute(mangaId, mergeManga)
            if (!removed) onRefresh(isUnmerging = true)
        }
    }

    /** Cancel any active merge search and reset search state to initial. */
    fun clearMergeSearch() {
        mergeSearchJob?.cancel()
        mergeSearchJob = null
        _mergeSheetSearchResult.value = MergeSheetSearchResult.Initial
    }

    fun searchMergedManga(
        query: String,
        mergeType: MergeType,
    ) {
        mergeSearchJob?.cancel()
        _mergeSheetSearchResult.value = MergeSheetSearchResult.Loading
        mergeSearchJob = viewModelScope.launchIO {
            val existingUrls =
                when (val isMerged = _mangaDetailScreenState.value.manga.isMerged) {
                    is Yes ->
                        isMerged.mergedMangaList
                            .filter { it.mergeType.id == mergeType.id }
                            .map { it.url }
                    is No -> emptyList()
                }

            val result =
                mergeMangaUseCases.searchMergedManga.execute(query, mergeType, existingUrls)

            ensureActive()
            result.fold(
                { mergedMangaResults ->
                    val searchItems =
                        mergeMangaUseCases.getAvailableMergeSources.mapSearchResults(
                            mergedMangaResults,
                        )
                    ensureActive()
                    _mergeSheetSearchResult.value =
                        if (searchItems.isEmpty()) {
                            MergeSheetSearchResult.NoResult
                        } else {
                            MergeSheetSearchResult.Success(searchItems)
                        }
                },
                { errorMessage ->
                    _mergeSheetSearchResult.value = MergeSheetSearchResult.Error(errorMessage)
                },
            )
        }
    }

    /** Attach the selected merge manga entry */
    fun addMergedManga(searchItem: MergeSearchItemUiModel) {
        clearMergeSearch()
        viewModelScope.launchIO {
            val mergeManga =
                SourceMergeManga(
                    coverUrl = searchItem.coverUrl,
                    url = searchItem.url,
                    title = searchItem.title,
                    mergeType = searchItem.mergeType,
                    language = searchItem.language,
                )
            mergeMangaUseCases.addMergedManga.execute(mangaId, mergeManga)
            onRefresh(true)
        }
    }

    /** Get change Sort option */
    fun changeSortOption(sortOption: SortOption?) {
        _mangaFilterState.update { current ->
            val newState = current ?: MangaFilterState()
            newState.copy(sortOption = sortOption, forceGlobal = sortOption == null)
        }
        _persistFilterChannel.trySend(Unit)
    }

    /** Get current merge result */
    fun changeFilterOption(filterOption: MangaConstants.ChapterDisplayOptions?) {
        // 1. Update UI state optimistically
        if (filterOption != null) {
            _mangaDetailScreenState.update { state ->
                state.copy(
                    chapters =
                        state.chapters.copy(
                            chapterFilter =
                                chapterUseCases.calculateChapterFilter(
                                    state.chapters.chapterFilter,
                                    filterOption,
                                ),
                        ),
                )
            }
        }

        // 2. Update Local State (Accumulate values!)
        _mangaFilterState.update { current ->
            val base = current ?: MangaFilterState()

            if (filterOption == null) {
                base.copy(forceGlobal = true)
            } else {
                // Helper to get tri-state int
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
                        )

                    MangaConstants.ChapterDisplayType.Unread ->
                        base.copy(
                            readFilter =
                                getTriState(Manga.CHAPTER_SHOW_UNREAD, Manga.CHAPTER_SHOW_READ),
                        )

                    MangaConstants.ChapterDisplayType.Bookmarked ->
                        base.copy(
                            bookmarkedFilter =
                                getTriState(
                                    Manga.CHAPTER_SHOW_BOOKMARKED,
                                    Manga.CHAPTER_SHOW_NOT_BOOKMARKED,
                                ),
                        )

                    MangaConstants.ChapterDisplayType.Downloaded ->
                        base.copy(
                            downloadedFilter =
                                getTriState(
                                    Manga.CHAPTER_SHOW_DOWNLOADED,
                                    Manga.CHAPTER_SHOW_NOT_DOWNLOADED,
                                ),
                        )

                    MangaConstants.ChapterDisplayType.Available ->
                        base.copy(
                            availableFilter =
                                getTriState(
                                    Manga.CHAPTER_SHOW_AVAILABLE,
                                    Manga.CHAPTER_SHOW_UNAVAILABLE,
                                ),
                        )

                    MangaConstants.ChapterDisplayType.HideTitles ->
                        base.copy(
                            hideChapterTitles = filterOption.displayState == ToggleableState.On,
                        )
                }
            }
        }

        // 3. Queue DB write
        _persistFilterChannel.trySend(Unit)
    }

    /** Changes the filtered scanlators, if null then it resets the scanlator filter */
    fun changeScanlatorOption(scanlatorOption: MangaConstants.ScanlatorOption?) {
        viewModelScope.launchIO {
            val manga = getDbManga() ?: return@launchIO

            val newFilteredScanlators =
                if (scanlatorOption != null) {
                    val filteredScanlators =
                        ChapterUtil.getScanlators(manga.filtered_scanlators).toMutableSet()
                    // Merge with local overrides
                    val local = _mangaFilterState.value?.scanlators
                    val effective = local?.toMutableSet() ?: filteredScanlators

                    when (scanlatorOption.disabled) {
                        true -> effective.add(scanlatorOption.name)
                        false -> effective.remove(scanlatorOption.name)
                    }
                    effective
                } else {
                    emptySet()
                }

            _mangaFilterState.update { current ->
                (current ?: MangaFilterState()).copy(scanlators = newFilteredScanlators)
            }
            _persistFilterChannel.trySend(Unit)
        }
    }

    /** Changes the filtered scanlators, if null then it resets the scanlator filter */
    fun changeLanguageOption(languageOptions: MangaConstants.LanguageOption?) {
        viewModelScope.launchIO {
            val manga = getDbManga() ?: return@launchIO
            val newFilteredLanguages =
                if (languageOptions != null) {
                    val filteredLanguages =
                        ChapterUtil.getLanguages(manga.filtered_language).toMutableSet()
                    val local = _mangaFilterState.value?.languages
                    val effective = local?.toMutableSet() ?: filteredLanguages

                    when (languageOptions.disabled) {
                        true -> effective.add(languageOptions.name)
                        false -> effective.remove(languageOptions.name)
                    }
                    effective
                } else {
                    emptySet()
                }

            _mangaFilterState.update { current ->
                (current ?: MangaFilterState()).copy(languages = newFilteredLanguages)
            }
            _persistFilterChannel.trySend(Unit)
        }
    }

    /** Changes the filtered scanlators, if null then it resets the scanlator filter */
    fun setGlobalOption(option: MangaConstants.SetGlobal) {
        viewModelScope.launchIO {
            val manga = getDbManga() ?: return@launchIO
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
        }
    }

    /** Update the current artwork with the vibrant color */
    fun updateMangaColor(vibrantColor: Int) {
        viewModelScope.launchIO {
            MangaCoverMetadata.addVibrantColor(mangaId, vibrantColor)
            _mangaDetailScreenState.update {
                it.copy(
                    general =
                        it.general.copy(vibrantColor = MangaCoverMetadata.getVibrantColor(mangaId)),
                )
            }
        }
    }

    fun clearRemovedChapters() {
        viewModelScope.launchIO {
            _mangaDetailScreenState.update {
                it.copy(general = it.general.copy(removedChapters = listOf()))
            }
        }
    }

    fun autoAddTrackers(
        mangaItem: MangaItem,
        loggedInTrackerService: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ) {
        viewModelScope.launchIO {
            trackUseCases.autoAddTrackers(
                mangaItem = mangaItem,
                loggedInTrackerService = loggedInTrackerService,
                tracks = tracks,
                onShowSnackbar = { message, prefixRes ->
                    viewModelScope.launchUI {
                        appSnackbarManager.showSnackbar(
                            SnackbarState(
                                message = message,
                                prefixRes = prefixRes,
                                snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                            ),
                        )
                    }
                },
            )
        }
    }

    fun selectArtwork(artworkId: String) {
        _selectedArtworkId.value = artworkId
    }

    private fun resolveArtworkById(artworkId: String): Artwork? {
        return _mangaDetailScreenState.value.manga.alternativeArtwork.firstOrNull {
            it.cover == artworkId
        }
    }

    fun saveCoverById(artworkId: String, destDir: UniFile? = null) {
        resolveArtworkById(artworkId)?.let { saveCover(it, destDir) }
    }

    fun setCoverById(artworkId: String) {
        resolveArtworkById(artworkId)?.let { artwork ->
            _selectedArtworkId.value = null
            setCover(artwork)
        }
    }

    /** Prepares the manga share payload and emits a one-off share event. */
    fun shareManga() {
        if (shareJob?.isActive == true) return
        shareJob = viewModelScope.launchIO {
            val artwork = _mangaDetailScreenState.value.manga.currentArtwork
            mangaUseCases
                .prepareMangaSharePayload(mangaId, artwork)
                .onSuccess { payload ->
                    _shareEvents.send(MangaConstants.MangaShareEvent.LaunchShareManga(payload))
                }
                .onFailure { error ->
                    TimberKt.e(error) { "Error preparing manga share payload" }
                    _shareEvents.send(
                        MangaConstants.MangaShareEvent.ShowError(
                            UiText.StringResource(R.string.unknown_error),
                        ),
                    )
                }
        }
    }

    /** Prepares a shareable URI for the given artwork ID and emits a one-off cover share event. */
    fun shareCover(artworkId: String) {
        if (shareJob?.isActive == true) return
        val artwork = resolveArtworkById(artworkId)
        if (artwork == null) {
            TimberKt.w { "Unable to resolve artwork for share: $artworkId" }
            _shareEvents.trySend(
                MangaConstants.MangaShareEvent.ShowError(
                    UiText.StringResource(R.string.unknown_error),
                ),
            )
            return
        }
        shareJob = viewModelScope.launchIO {
            mangaUseCases.prepareMangaSharePayload
                .prepareCoverUri(mangaId, artwork)
                .onSuccess { coverUri ->
                    _shareEvents.send(MangaConstants.MangaShareEvent.LaunchShareCover(coverUri))
                }
                .onFailure { error ->
                    TimberKt.e(error) { "Error preparing cover share URI" }
                    _shareEvents.send(
                        MangaConstants.MangaShareEvent.ShowError(
                            UiText.StringResource(R.string.unknown_error),
                        ),
                    )
                }
        }
    }

    /** Save the given url cover to file */
    fun saveCover(artwork: Artwork, destDir: UniFile? = null) {
        viewModelScope.launchIO {
            try {
                val directory = destDir ?: storageManager.getCoverDirectory()!!

                val destinationUri = saveCover(directory, artwork)
                preferences.context.let { context ->
                    DiskUtil.scanMedia(context, destinationUri)
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            messageRes = R.string.cover_saved,
                            snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                        ),
                    )
                }
            } catch (e: Exception) {
                TimberKt.e(e) { "error saving cover" }
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.error_saving_cover,
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
            }
        }
    }

    /** Save Cover to directory, if given a url save that specific cover */
    private fun saveCover(directory: UniFile, artwork: Artwork): Uri {
        val dbManga = runBlocking { mangaRepository.getMangaById(mangaId)!! }
        val cover =
            when (artwork.cover.isBlank() || dbManga.thumbnail_url == artwork.cover) {
                true ->
                    coverCache.getCustomCoverFile(dbManga).takeIf { it.exists() }
                        ?: coverCache.getCoverFile(dbManga.thumbnail_url, dbManga.favorite)

                false -> coverCache.getCoverFile(artwork.cover)
            }

        val type =
            cover.inputStream().use { ImageUtil.findImageType(it) }
                ?: throw Exception("Not an image")

        // Build destination file.
        val fileNameNoExtension =
            listOfNotNull(dbManga.title, artwork.volume.ifEmpty { null }, dbManga.uuid())
                .joinToString("-")

        val filename = DiskUtil.buildValidFilename("$fileNameNoExtension.${type.extension}")

        val destFile = directory.createFile(filename)!!

        cover.inputStream().use { input ->
            destFile.openOutputStream().use { output -> input.copyTo(output) }
        }
        return destFile.uri
    }

    /** Set custom cover */
    fun setCover(artwork: Artwork) {
        viewModelScope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            coverCache.setCustomCoverToCache(dbManga, artwork.cover)
            MangaCoverMetadata.remove(mangaId)
            dbManga.user_cover = artwork.cover
            mangaRepository.updateManga(dbManga)
        }
    }

    /** Reset cover */
    fun resetCover() {
        _selectedArtworkId.value = null
        viewModelScope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            coverCache.deleteCustomCover(dbManga)
            MangaCoverMetadata.remove(mangaId)
            dbManga.user_cover = null
            mangaRepository.updateManga(dbManga)
        }
    }

    fun openComment(chapterId: String) {
        viewModelScope.launchIO {
            when (!isOnline()) {
                true ->
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            message = "No network connection, cannot open comments",
                            snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                        ),
                    )

                false -> {
                    _mangaDetailScreenState.update {
                        it.copy(general = it.general.copy(isRefreshing = true))
                    }
                    val threadId =
                        sourceManager.mangaDex
                            .getChapterCommentId(chapterId)
                            .onErr { TimberKt.e { it.message() } }
                            .getOrElse { null }
                    _mangaDetailScreenState.update {
                        it.copy(general = it.general.copy(isRefreshing = false))
                    }
                    if (threadId == null) {
                        appSnackbarManager.showSnackbar(
                            SnackbarState(messageRes = R.string.comments_unavailable),
                        )
                    } else {
                        val url = MdConstants.forumUrl + threadId
                        _uiEvents.send(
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

    fun createMangaThreadAction(): (DexCreateThread) -> Unit = { createThread ->
        runBlocking(Dispatchers.IO) {
            if (!isOnline()) return@runBlocking
            _mangaDetailScreenState.update {
                it.copy(general = it.general.copy(isRefreshing = true))
            }
            val manga = mangaRepository.getMangaById(mangaId) ?: return@runBlocking
            val mangaUUID = MdUtil.getMangaUUID(manga.url)
            val threadId =
                sourceManager.mangaDex
                    .getMangaCommentId(mangaUUID)
                    .onErr { TimberKt.e { it.message() } }
                    .getOrElse { null }
            _mangaDetailScreenState.update {
                it.copy(general = it.general.copy(isRefreshing = false))
            }
            if (threadId != null) {
                createThread.id = threadId
                manga.thread_id = threadId
                mangaRepository.updateManga(manga)
                _mangaDetailScreenState.update {
                    it.copy(manga = it.manga.copy(externalLinks = manga.getExternalLinks()))
                }
            }
        }
    }

    private fun syncChaptersReadStatus() {
        viewModelScope.launchIO {
            if (
                !mangaDexPreferences.readingSync().get() || !loginHelper.isLoggedIn() || !isOnline()
            ) {
                return@launchIO
            }

            runCatching {
                val dbManga = getDbManga() ?: return@launchIO
                statusHandler.getReadChapterIds(dbManga.uuid()).collect { chapterIds ->
                    val chaptersToMarkRead =
                        mangaDetailScreenState.value.chapters.allChapters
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
            }
                .onErr {
                    TimberKt.e(it) { "Error trying to mark chapters read from MangaDex" }
                    viewModelScope.launchIO {
                        delay(3000)
                        appSnackbarManager.showSnackbar(
                            SnackbarState(
                                "Error trying to mark chapters read from MangaDex $it",
                                snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                            ),
                        )
                    }
                }
        }
    }

    private fun observeDownloads() {
        viewModelScope.launchIO {
            downloadManager
                .statusFlow()
                .filter { it.mangaItem.id == mangaId }
                .catch { error -> TimberKt.e(error) }
                .collect { updateDownloadState(it) }
        }

        viewModelScope.launchIO {
            downloadManager
                .progressFlow()
                .filter { it.mangaItem.id == mangaId }
                .conflate()
                .catch { error -> TimberKt.e(error) }
                .collect { updateDownloadState(it) }
        }
    }

    private fun updateDownloadState(download: Download) {
        viewModelScope.launchIO {
            if (download.status == Download.State.ERROR && download.errorMessage != null) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        message = download.errorMessage,
                        snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                    ),
                )
            }
            val mappedDownloadState = download.status.toChapterDownloadState()
            _mangaDetailScreenState.update { state ->
                state.copy(
                    chapters =
                        state.chapters.copy(
                            allChapters =
                                updateChapterListForDownloadState(
                                    chapterId = download.chapterItem.id,
                                    downloadStatus = download.status,
                                    downloadProgress = download.progress,
                                    chapters = state.chapters.allChapters,
                                ),
                            activeChapters =
                                updateChapterListForDownloadState(
                                    chapterId = download.chapterItem.id,
                                    downloadStatus = download.status,
                                    downloadProgress = download.progress,
                                    chapters = state.chapters.activeChapters,
                                ),
                            activeChapterRows =
                                updateChapterRowListForDownloadState(
                                    chapterId = download.chapterItem.id,
                                    downloadState = mappedDownloadState,
                                    downloadProgress = download.progress,
                                    rows = state.chapters.activeChapterRows,
                                ),
                        ),
                    general =
                        state.general.copy(
                            searchChapters =
                                updateChapterListForDownloadState(
                                    chapterId = download.chapterItem.id,
                                    downloadStatus = download.status,
                                    downloadProgress = download.progress,
                                    chapters = state.general.searchChapters,
                                ),
                            searchChapterRows =
                                updateChapterRowListForDownloadState(
                                    chapterId = download.chapterItem.id,
                                    downloadState = mappedDownloadState,
                                    downloadProgress = download.progress,
                                    rows = state.general.searchChapterRows,
                                ),
                        ),
                )
            }
        }
    }

    fun updateChapterListForDownloadState(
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
        viewModelScope.launchIO {
            chapterItems.forEach { chapterItem ->
                _mangaDetailScreenState.update { state ->
                    state.copy(
                        chapters =
                            state.chapters.copy(
                                allChapters =
                                    updateChapterListForDownloadState(
                                        chapterId = chapterItem.chapter.id,
                                        downloadStatus = Download.State.NOT_DOWNLOADED,
                                        downloadProgress = 0,
                                        chapters = state.chapters.allChapters,
                                    ),
                                activeChapters =
                                    updateChapterListForDownloadState(
                                        chapterId = chapterItem.chapter.id,
                                        downloadStatus = Download.State.NOT_DOWNLOADED,
                                        downloadProgress = 0,
                                        chapters = state.chapters.activeChapters,
                                    ),
                                activeChapterRows =
                                    updateChapterRowListForDownloadState(
                                        chapterId = chapterItem.chapter.id,
                                        downloadState = ChapterDownloadState.None,
                                        downloadProgress = 0,
                                        rows = state.chapters.activeChapterRows,
                                    ),
                            ),
                        general =
                            state.general.copy(
                                searchChapters =
                                    updateChapterListForDownloadState(
                                        chapterId = chapterItem.chapter.id,
                                        downloadStatus = Download.State.NOT_DOWNLOADED,
                                        downloadProgress = 0,
                                        chapters = state.general.searchChapters,
                                    ),
                                searchChapterRows =
                                    updateChapterRowListForDownloadState(
                                        chapterId = chapterItem.chapter.id,
                                        downloadState = ChapterDownloadState.None,
                                        downloadProgress = 0,
                                        rows = state.general.searchChapterRows,
                                    ),
                            ),
                    )
                }
            }
        }
    }

    /** This page's manga from the database, or null when it was deleted. */
    fun getManga(): Manga? {
        return runBlocking { getDbManga() }
    }

    /**
     * This page's manga for an action, or null when it was deleted. Logs a null, because the action
     * then stops and shows nothing.
     */
    private suspend fun getDbManga(): Manga? {
        val manga = mangaRepository.getMangaById(mangaId)
        if (manga == null) TimberKt.w { "Manga $mangaId not found in database" }
        return manga
    }

    fun getChapterUrl(chapter: SimpleChapter): String {
        return chapter.getHttpSource(sourceManager).getChapterUrl(chapter)
    }

    fun openLinksInBrowser(): Boolean = preferences.openLinksInBrowser().get()

    fun blockScanlator(blockType: MangaConstants.BlockType, name: String) {
        viewModelScope.launchIO {
            mangaUseCases.blockScanlator.block(blockType, name, this)
            appSnackbarManager.showSnackbar(
                SnackbarState(
                    messageRes = R.string.globally_blocked_group_,
                    message = name,
                    actionLabelRes = R.string.undo,
                    action = {
                        viewModelScope.launchIO {
                            mangaUseCases.blockScanlator.unblock(blockType, name)
                        }
                    },
                    snackBarColor = _mangaDetailScreenState.value.general.snackbarColor,
                ),
            )
        }
    }

    fun updateSnackbarColor(snackbarColor: SnackbarColor) {
        viewModelScope.launch {
            _mangaDetailScreenState.update {
                it.copy(general = it.general.copy(snackbarColor = snackbarColor))
            }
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

    // --- Consolidated logic to apply filter state to a Manga object ---
    private fun MangaFilterState.applyToManga(manga: Manga, prefs: MangaDetailsPreferences) {
        // 1. Apply Sort
        if (sortOption != null) {
            sortOption.applyToManga(manga)
        } else if (forceGlobal) {
            manga.setSortToGlobal()
        }

        // 2. Handle Global Reset (Exit Early)
        if (forceGlobal) {
            manga.setFilterToGlobal()
            // IMPORTANT: Even if resetting global, we might still have scanlator filters!
            // Don't return here if you want scanlators to persist independently of "Global
            // Sort/Filter" mode.
            // However, historically scanlators are independent of "Global Chapter Filters".
            // So we should continue execution, but we need to be careful not to overwrite the
            // global reset above.
            // For now, assuming scanlators are independent of the "Force Global" sort/filter
            // toggle:
        }

        // 3. Apply Explicit Overrides
        if (readFilter != null) manga.readFilter = readFilter
        if (downloadedFilter != null) manga.downloadedFilter = downloadedFilter
        if (bookmarkedFilter != null) manga.bookmarkedFilter = bookmarkedFilter
        if (availableFilter != null) manga.availableFilter = availableFilter
        if (hideChapterTitles != null) {
            manga.displayMode =
                if (hideChapterTitles) Manga.CHAPTER_DISPLAY_NUMBER else Manga.CHAPTER_DISPLAY_NAME
        }

        // 4. Check if we need to enable Local Mode
        val hasFilterOverrides =
            readFilter != null ||
                downloadedFilter != null ||
                bookmarkedFilter != null ||
                availableFilter != null ||
                hideChapterTitles != null

        // 5. Handle Transition (Global -> Local)
        if (!forceGlobal && hasFilterOverrides) {
            val wasGlobal = !manga.usesLocalFilter
            manga.setFilterToLocal()

            if (wasGlobal) {
                if (readFilter == null) manga.readFilter = prefs.filterChapterByRead().get()
                if (downloadedFilter == null)
                    manga.downloadedFilter = prefs.filterChapterByDownloaded().get()
                if (bookmarkedFilter == null)
                    manga.bookmarkedFilter = prefs.filterChapterByBookmarked().get()
                if (availableFilter == null)
                    manga.availableFilter = prefs.filterChapterByAvailable().get()
                if (hideChapterTitles == null) manga.hideChapterTitle(prefs)
            }
        }

        // 6. Apply Scanlators & Languages (THIS WAS MISSING)
        this.scanlators?.let {
            manga.filtered_scanlators =
                if (it.isEmpty()) null else ChapterUtil.getScanlatorString(it)
        }
        this.languages?.let {
            manga.filtered_language = if (it.isEmpty()) null else ChapterUtil.getLanguageString(it)
        }
    }

    private suspend fun updateDynamicCover(
        effectiveManga: MangaItem,
        lastReadChapterId: Long?,
        allChapters: List<ChapterItem>,
        artworkList: List<ArtworkImpl>,
    ) {
        if (artworkList.isEmpty()) return

        // 1. Flatten the target volume derivation
        var volumeFromAggregate: String? = null
        if (lastReadChapterId != null) {
            val chapter = allChapters.find { it.chapter.id == lastReadChapterId }?.chapter
            if (chapter != null) {
                val mangaDexChapterId = chapter.mangaDexChapterId
                val chapterNumber = chapter.chapterNumber
                val chapterNumberStr =
                    if (chapterNumber % 1 == 0f) {
                        chapterNumber.toInt().toString()
                    } else {
                        chapterNumber.toString()
                    }

                val mangaId = effectiveManga.id
                var dbAggregate = mangaAggregateRepository.getMangaAggregate(mangaId)

                if (dbAggregate == null) {
                    mangaUseCases.updateMangaAggregate(
                        effectiveManga.id,
                        effectiveManga.url,
                        effectiveManga.favorite,
                    )
                }

                dbAggregate = mangaAggregateRepository.getMangaAggregate(mangaId)

                val volumes: Map<String, AggregateVolume>? =
                    if (dbAggregate != null) {
                        Json.parseToJsonElement(dbAggregate.volumes).asMdMap<AggregateVolume>()
                    } else {
                        null
                    }

                if (volumes != null) {
                    for ((_, volumeInfo) in volumes) {
                        val chaptersInVolume = volumeInfo.chapters.values
                        val matchById = chaptersInVolume.any {
                            it.id == mangaDexChapterId || it.others.contains(mangaDexChapterId)
                        }
                        val matchByNumber = chaptersInVolume.any { it.chapter == chapterNumberStr }

                        if (matchById || matchByNumber) {
                            volumeFromAggregate = volumeInfo.volume
                            break
                        }
                    }
                }
            }
        }

        val targetVolume =
            lastReadChapterId?.let { chapterId ->
                val volume =
                    volumeFromAggregate
                        ?: allChapters.find { it.chapter.id == chapterId }?.chapter?.volume

                when {
                    volume.isNullOrBlank() -> "Vol.1"
                    volume.startsWith("Vol", ignoreCase = true) -> volume
                    else -> "Vol.$volume"
                }
            } ?: "Vol.1"

        val matchedArt = artworkList.firstOrNull { it.volume == targetVolume }

        val dynamicArt =
            matchedArt
                ?: run {
                    // Fallback: If no read history and "Vol.1" is missing, find the lowest numeric
                    // volume
                    if (lastReadChapterId == null) {
                        artworkList.minByOrNull { art ->
                            // Strip non-numeric characters (like "Vol.") so toFloatOrNull() works
                            art.volume.replace(Regex("[^0-9.]"), "").toFloatOrNull()
                                ?: Float.MAX_VALUE
                        }
                    } else {
                        null
                    }
                }
                ?: return // Exit entirely if we still have no artwork to apply

        // 3. Apply the update
        val quality = mangaDexPreferences.coverQuality().get()
        val url = MdUtil.cdnCoverUrl(effectiveManga.uuid(), dynamicArt.fileName, quality)

        if (url != effectiveManga.dynamicCover) {
            val dbManga = effectiveManga.copy(dynamicCover = url).toManga()
            mangaRepository.updateManga(dbManga)
        }
    }

    fun getDateFormat(): DateFormat {
        return getDateFormatUseCase()
    }
}

private data class AllInfo(
    val mangaItem: MangaItem,
    val isMerged: MergeConstants.IsMergedManga = No,
    val dynamicCover: Boolean = false,
    val isRefreshing: Boolean = false,
    val mangaStatusCompleted: Boolean = false,
    val chapterDisplay: MangaConstants.ChapterDisplay = MangaConstants.ChapterDisplay(),
    val chapterSourceFilter: MangaConstants.ScanlatorFilter = MangaConstants.ScanlatorFilter(),
    val chapterScanlatorFilter: MangaConstants.ScanlatorFilter = MangaConstants.ScanlatorFilter(),
    val chapterLanguageFilter: MangaConstants.LanguageFilter = MangaConstants.LanguageFilter(),
    val chapterSortFilter: MangaConstants.SortFilter = MangaConstants.SortFilter(),
    val chapterFilterText: String = "",
    val allCategories: List<CategoryItem> = listOf(),
    val mangaCategories: List<CategoryItem> = listOf(),
    val allChapterInfo: AllChapterInfo = AllChapterInfo(),
    val artwork: Artwork,
    val altArtwork: List<Artwork> = listOf(),
    val tracks: List<TrackItem> = listOf(),
    val loggedInTrackerService: List<TrackServiceItem> = listOf(),
    val trackServiceCount: Int = 0,
)

private data class AllChapterInfo(
    val nextUnread: NextUnreadChapter = NextUnreadChapter(),
    val missingChapters: MissingChapterHolder = MissingChapterHolder(),
    val activeChapters: List<ChapterItem> = listOf(),
    val activeChapterRows: List<ChapterRowUiModel> = listOf(),
    val allChapters: List<ChapterItem> = listOf(),
    val allScanlators: Set<String> = setOf(),
    val allUploaders: Set<String> = setOf(),
    val allSources: Set<String> = setOf(),
    val allLanguages: Set<String> = setOf(),
)
