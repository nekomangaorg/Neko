package eu.kanade.tachiyomi.ui.manga

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.external.ExternalLink
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants.DownloadAction
import eu.kanade.tachiyomi.ui.manga.MangaConstants.SortOption
import eu.kanade.tachiyomi.ui.manga.MergeConstants.IsMergedManga.No
import eu.kanade.tachiyomi.ui.manga.MergeConstants.IsMergedManga.Yes
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackAndService
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackDateChange
import eu.kanade.tachiyomi.ui.manga.controller.MangaArtworkController
import eu.kanade.tachiyomi.ui.manga.controller.MangaArtworkControllerImpl
import eu.kanade.tachiyomi.ui.manga.controller.MangaArtworkState
import eu.kanade.tachiyomi.ui.manga.controller.MangaChapterController
import eu.kanade.tachiyomi.ui.manga.controller.MangaChapterControllerImpl
import eu.kanade.tachiyomi.ui.manga.controller.MangaChapterState
import eu.kanade.tachiyomi.ui.manga.controller.MangaMergeController
import eu.kanade.tachiyomi.ui.manga.controller.MangaMergeControllerImpl
import eu.kanade.tachiyomi.ui.manga.controller.MangaMergeState
import eu.kanade.tachiyomi.ui.manga.controller.MangaTrackingController
import eu.kanade.tachiyomi.ui.manga.controller.MangaTrackingControllerImpl
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import java.text.DateFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.nekomanga.R
import org.nekomanga.constants.MdConstants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.manga.Stats
import org.nekomanga.domain.manga.getDescription
import org.nekomanga.domain.manga.toManga
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.domain.manga.uuid
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toTrackItem
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.ChapterUiAction
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import org.nekomanga.presentation.components.sheets.TrackingUiAction
import org.nekomanga.presentation.screens.Screens
import org.nekomanga.presentation.screens.manga.HeaderActionButtonMapper
import org.nekomanga.presentation.screens.settings.needsLocalNetworkHint
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Coordinates manga detail screen state across artwork, tracking, merge, and chapter domains. */
class MangaViewModel(
    val mangaId: Long,
    private val preferences: PreferencesHelper = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val securityPreferences: SecurityPreferences = Injekt.get(),
    private val mangaDetailsPreferences: MangaDetailsPreferences = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val historyRepository: HistoryRepository = Injekt.get(),
    private val artworkRepository: ArtworkRepository = Injekt.get(),
    private val trackRepository: TrackRepository = Injekt.get(),
    private val mergeMangaRepository: MergeMangaRepository = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    val appSnackbarManager: AppSnackbarManager = Injekt.get(),
    private val mangaUpdateCoordinator: MangaUpdateCoordinator = Injekt.get(),
    private val categoryUseCases: CategoryUseCases = Injekt.get(),
    private val mangaUseCases: MangaUseCases = Injekt.get(),
    chapterController: MangaChapterController? = null,
    artworkController: MangaArtworkController? = null,
    trackingController: MangaTrackingController? = null,
    mergeController: MangaMergeController? = null,
) : ViewModel() {

    class Factory(private val mangaId: Long) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MangaViewModel(mangaId) as T
        }
    }

    private val initialManga: MangaItem? = runBlocking {
        mangaRepository.getMangaById(mangaId)?.toMangaItem()
    }

    private val _generalState =
        MutableStateFlow(
            MangaConstants.MangaScreenGeneralState(mangaNotFound = initialManga == null),
        )
    private val _coreMangaState = MutableStateFlow(createInitialCoreMangaState(initialManga))
    private val _categoryState = MutableStateFlow(MangaConstants.MangaScreenCategoryState())
    private var refreshJob: Job? = null

    // trySend fails unless this manga screen is collecting. AppSnackbarManager is app-wide, so the
    // snackbar can show on another screen, and a buffered tap from there would navigate once the
    // user comes back here.
    private val _navigation = Channel<NavKey>()

    /** Screens the manga screen should navigate to, sent by snackbar actions. */
    val navigation: Flow<NavKey> = _navigation.receiveAsFlow()

    private val _uiEvents = Channel<MangaUiEvent>(Channel.BUFFERED)

    /** One-shot UI events for opening the reader, opening web views, or showing notices. */
    val uiEvents: Flow<MangaUiEvent> = _uiEvents.receiveAsFlow()

    val mangaFlow =
        mangaRepository
            .observeMangaById(mangaId)
            // Run before mapNotNull, which drops the null of a deleted manga.
            .onEach { manga -> _generalState.update { it.copy(mangaNotFound = manga == null) } }
            .mapNotNull { it?.toMangaItem() }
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
                MangaConstants.CategoriesData(all = allCategories, current = currentCategories)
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

    private val chapterController: MangaChapterController =
        chapterController
            ?: MangaChapterControllerImpl(
                mangaId = mangaId,
                scope = viewModelScope,
                mangaFlow = mangaFlow,
                isOnline = ::isOnline,
                isInLibrary = { _coreMangaState.value.inLibrary },
                onAddToLibrary = { if (!_coreMangaState.value.inLibrary) toggleFavorite(true) },
                getSnackbarColor = { _generalState.value.snackbarColor },
                emitUiEvent = { _uiEvents.send(it) },
                setRefreshing = { refreshing ->
                    _generalState.update { it.copy(isRefreshing = refreshing) }
                },
            )

    private val artworkController: MangaArtworkController =
        artworkController
            ?: MangaArtworkControllerImpl(
                mangaId = mangaId,
                scope = viewModelScope,
                mangaFlow = mangaFlow,
                artworkFlow = artworkFlow,
                historyFlow = historyFlow,
                allChapterFlow = this.chapterController.allChapterFlow,
                initialManga = initialManga,
                getSnackbarColor = { _generalState.value.snackbarColor },
            )

    private val trackingController: MangaTrackingController =
        trackingController
            ?: MangaTrackingControllerImpl(
                mangaId = mangaId,
                scope = viewModelScope,
                mangaFlow = mangaFlow,
                tracksFlow = tracksFlow,
                historyFlow = historyFlow,
                getSnackbarColor = { _generalState.value.snackbarColor },
            )

    private val mergeController: MangaMergeController =
        mergeController
            ?: MangaMergeControllerImpl(
                mangaId = mangaId,
                scope = viewModelScope,
                mangaFlow = mangaFlow,
                mergedFlow = mergedFlow,
                initialManga = initialManga,
                onRefresh = ::onRefresh,
            )

    /** One-off events for launching share sheets and showing share errors. */
    val shareEvents: Flow<MangaConstants.MangaShareEvent> = this.artworkController.shareEvents

    val mangaDetailScreenState: StateFlow<MangaConstants.MangaDetailScreenState> =
        combine(
                combine(_generalState, _coreMangaState, _categoryState, ::Triple),
                combine(
                    this.artworkController.state,
                    this.trackingController.state,
                    this.mergeController.state,
                    this.chapterController.state,
                    ::ControllerStates,
                ),
            ) { (general, coreManga, category), controllers ->
                val mergedCount =
                    when (val merged = controllers.merge.isMerged) {
                        is Yes -> merged.mergedMangaList.size
                        is No -> 0
                    }
                val headerActions =
                    HeaderActionButtonMapper.map(
                        initialized = coreManga.initialized,
                        inLibrary = coreManga.inLibrary,
                        mergedCount = mergedCount,
                        loggedIntoTrackers = controllers.track.loggedInTrackService.isNotEmpty(),
                        trackServiceCount = controllers.track.trackServiceCount,
                    )

                MangaConstants.MangaDetailScreenState(
                    general =
                        general.copy(
                            vibrantColor = controllers.artwork.vibrantColor,
                            isSearching = controllers.chapter.isSearching,
                            searchChapters = controllers.chapter.searchChapters,
                            searchChapterRows = controllers.chapter.searchChapterRows,
                            removedChapters = controllers.chapter.removedChapters,
                        ),
                    manga =
                        MangaConstants.MangaScreenMangaState(
                            initialized = coreManga.initialized,
                            inLibrary = coreManga.inLibrary,
                            uuid = coreManga.uuid,
                            headerActions = headerActions,
                            isMerged = controllers.merge.isMerged,
                            currentTitle = coreManga.currentTitle,
                            originalTitle = coreManga.originalTitle,
                            alternativeTitles = coreManga.alternativeTitles,
                            artist = coreManga.artist,
                            author = coreManga.author,
                            currentDescription = coreManga.currentDescription,
                            genres = coreManga.genres,
                            status = coreManga.status,
                            isPornographic = coreManga.isPornographic,
                            langFlag = coreManga.langFlag,
                            missingChapters = coreManga.missingChapters,
                            estimatedMissingChapters = controllers.chapter.estimatedMissingChapters,
                            stats = coreManga.stats,
                            lastVolume = coreManga.lastVolume,
                            lastChapter = coreManga.lastChapter,
                            year = coreManga.year,
                            externalLinks = coreManga.externalLinks,
                            currentArtwork = controllers.artwork.currentArtwork,
                            alternativeArtwork = controllers.artwork.alternativeArtwork,
                            artworkSheetUiModel = controllers.artwork.artworkSheetUiModel,
                            dynamicCovers = controllers.artwork.dynamicCovers,
                        ),
                    chapters = controllers.chapter.chapterState,
                    track = controllers.track,
                    merge =
                        MangaConstants.MangaScreenMergeState(
                            validMergeTypes = controllers.merge.validMergeTypes,
                            mergeSheetUiState = controllers.merge.mergeSheetUiState,
                        ),
                    category = category,
                )
            }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, createInitialState(initialManga))

    init {
        mangaFlow
            .onEach { mangaItem ->
                _coreMangaState.update { previous ->
                    if (!mangaItem.initialized) {
                        CoreMangaState(
                            initialized = false,
                            inLibrary = false,
                            uuid = previous.uuid,
                            currentTitle = mangaItem.title,
                            originalTitle = mangaItem.title,
                        )
                    } else {
                        CoreMangaState(
                            initialized = true,
                            inLibrary = mangaItem.favorite,
                            uuid = mangaItem.uuid().ifBlank { previous.uuid },
                            currentTitle = mangaItem.userTitle.ifEmpty { mangaItem.title },
                            originalTitle = mangaItem.title,
                            alternativeTitles = mangaItem.altTitles,
                            artist = mangaItem.artist,
                            author = mangaItem.author,
                            currentDescription = mangaItem.getDescription(),
                            externalLinks = mangaItem.externalLinks,
                            genres = mangaItem.genre,
                            isPornographic =
                                mangaItem.contentRating.equals(
                                    MdConstants.ContentRating.pornographic,
                                    ignoreCase = true,
                                ),
                            langFlag = mangaItem.langFlag,
                            missingChapters = mangaItem.missingChapters,
                            stats =
                                Stats(
                                    rating = mangaItem.rating,
                                    follows = mangaItem.users,
                                    threadId = mangaItem.threadId,
                                    repliesCount = mangaItem.repliesCount,
                                ),
                            status = mangaItem.status,
                            lastVolume = mangaItem.lastVolumeNumber,
                            lastChapter = mangaItem.lastChapterNumber,
                            year = mangaItem.year,
                        )
                    }
                }
                if (mangaItem.initialized) {
                    viewModelScope.launchIO {
                        mangaUseCases.updateMangaStatusAndMissingCount(mangaItem.toManga())
                    }
                }
            }
            .launchIn(viewModelScope)

        categoriesDataFlow
            .onEach { categories ->
                _categoryState.value =
                    MangaConstants.MangaScreenCategoryState(
                        allCategories = categories.all.toList(),
                        currentCategories = categories.current.toList(),
                    )
            }
            .launchIn(viewModelScope)

        viewModelScope.launchIO {
            val (mangaItem, tracks) =
                combine(
                        mangaFlow,
                        this@MangaViewModel.chapterController.allChapterFlow,
                        tracksFlow,
                    ) { manga, _, trackList ->
                        manga to trackList
                    }
                    .first()
            if (_generalState.value.firstLoad) {
                this@MangaViewModel.chapterController.syncChaptersReadStatus()
                if (mangaItem.initialized) {
                    this@MangaViewModel.trackingController.autoAddTrackers(
                        mangaItem = mangaItem,
                        tracks = tracks,
                    )
                } else {
                    this@MangaViewModel.trackingController.autoAddTrackers(
                        mangaItem = MangaItem(title = mangaItem.title),
                        loggedInTrackerService = emptyList(),
                        tracks = emptyList(),
                    )
                }
                _generalState.update { it.copy(firstLoad = false) }
            }
        }

        viewModelScope.launchIO {
            if (mangaRepository.getMangaById(mangaId)?.initialized == false) {
                onRefresh()
            }
        }

        initialLoad()
    }

    fun onRefresh(isMerging: Boolean = false, isUnmerging: Boolean = false) {
        if (refreshJob?.isActive == true) {
            if (isMerging || isUnmerging) {
                refreshJob?.cancel()
            } else {
                return
            }
        }
        TimberKt.d { "On Refresh called" }
        refreshJob = viewModelScope.launchIO {
            val currentJob = coroutineContext[Job]
            if (!isOnline()) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.no_network_connection,
                        snackBarColor = _generalState.value.snackbarColor,
                    ),
                )
                return@launchIO
            }

            val mangaItem = getDbManga()?.toMangaItem() ?: return@launchIO

            _generalState.update { it.copy(isRefreshing = true) }

            mangaUpdateCoordinator
                .update(mangaItem = mangaItem, isMerging = isMerging)
                .onCompletion {
                    if (refreshJob == currentJob) {
                        _generalState.update { it.copy(isRefreshing = false) }
                    }
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    e.message?.let {
                        appSnackbarManager.showSnackbar(
                            SnackbarState(
                                message = it,
                                snackBarColor = _generalState.value.snackbarColor,
                            ),
                        )
                    }
                }
                .collect { result ->
                    when (result) {
                        is MangaResult.Error -> {
                            appSnackbarManager.showSnackbar(
                                result.toSnackbarState(
                                    snackbarColor = _generalState.value.snackbarColor,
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
                            chapterController.syncChaptersReadStatus()
                            val refreshedMangaItem = getDbManga()?.toMangaItem() ?: return@collect

                            trackingController.autoAddTrackers(mangaItem = refreshedMangaItem)
                        }

                        is MangaResult.ChaptersRemoved -> {
                            chapterController.handleRemovedChapters(
                                chapterIdsRemoved = result.chapterIdsRemoved,
                                isUnmerging = isUnmerging,
                            )
                        }

                        else -> Unit
                    }
                }
        }
    }

    fun initialLoad() {
        trackingController.refreshTracking(
            isOnline = ::isOnline,
            onChaptersToMarkRead = { chaptersToMark ->
                markChapters(chaptersToMark, ChapterMarkActions.Read())
            },
        )

        viewModelScope.launchIO {
            _generalState.update {
                it.copy(
                    incognitoMode = securityPreferences.incognitoMode().get(),
                    hasDefaultCategory = libraryPreferences.defaultCategory().get() != -1,
                    hideButtonText = mangaDetailsPreferences.hideButtonText().get(),
                    backdropSize = mangaDetailsPreferences.backdropSize().get(),
                    forcePortrait = mangaDetailsPreferences.forcePortrait().get(),
                    themeBasedOffCovers = mangaDetailsPreferences.autoThemeByCover().get(),
                    wrapAltTitles = mangaDetailsPreferences.wrapAltTitles().get(),
                    chapterSwipeRightAction =
                        mangaDetailsPreferences.chapterSwipeRightAction().get(),
                    chapterSwipeLeftAction = mangaDetailsPreferences.chapterSwipeLeftAction().get(),
                )
            }
        }
    }

    suspend fun isOnline(): Boolean {
        val networkState = downloadManager.networkStateFlow().firstOrNull()
        return networkState?.isOnline == true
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
                        snackBarColor = _generalState.value.snackbarColor,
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
                    snackBarColor = _generalState.value.snackbarColor,
                ),
            )
        }
    }

    /** Toggles the favorite flag and applies default category and auto-tracking when added. */
    fun toggleFavorite(shouldAddToDefaultCategory: Boolean) {
        viewModelScope.launchIO {
            val editManga = mangaUseCases.modifyManga.toggleFavorite(mangaId) ?: return@launchIO

            if (editManga.favorite) {
                trackingController.autoAddTrackers(mangaItem = editManga.toMangaItem())
            }
            if (
                editManga.favorite &&
                    shouldAddToDefaultCategory &&
                    _generalState.value.hasDefaultCategory
            ) {
                val defaultCategoryId = libraryPreferences.defaultCategory().get()
                _categoryState.value.allCategories
                    .firstOrNull { defaultCategoryId == it.id }
                    ?.let { updateMangaCategories(listOf(it)) }
            }
        }
    }

    /** Returns this page's manga from the database, or null when it was deleted. */
    fun getManga(): Manga? {
        return runBlocking { getDbManga() }
    }

    fun openLinksInBrowser(): Boolean = preferences.openLinksInBrowser().get()

    fun updateSnackbarColor(snackbarColor: SnackbarColor) {
        viewModelScope.launch { _generalState.update { it.copy(snackbarColor = snackbarColor) } }
    }

    // --- Chapter controller delegations ---

    fun deleteChapters(
        chapterItems: List<ChapterItem>,
        isEverything: Boolean = false,
        canUndo: Boolean = false,
    ) = chapterController.deleteChapters(chapterItems, isEverything, canUndo)

    fun createMangaFolder() = chapterController.createMangaFolder()

    fun markPreviousChapters(chapterItem: ChapterItem, read: Boolean) =
        chapterController.markPreviousChapters(chapterItem, read)

    fun markChapters(
        chapterItems: List<ChapterItem>,
        markAction: ChapterMarkActions,
        skipSync: Boolean = false,
    ) = chapterController.markChapters(chapterItems, markAction, skipSync)

    fun onChapterUiAction(action: ChapterUiAction) = chapterController.onChapterUiAction(action)

    fun openChapter(chapterId: Long) = chapterController.openChapter(chapterId)

    fun openNextUnreadChapter() = chapterController.openNextUnreadChapter()

    fun openChapterInWebView(chapterId: Long) = chapterController.openChapterInWebView(chapterId)

    fun downloadChapters(chapterItems: List<ChapterItem>, downloadAction: DownloadAction) =
        chapterController.downloadChapters(chapterItems, downloadAction)

    fun onSearch(searchQuery: String?) = chapterController.onSearch(searchQuery)

    fun changeSortOption(sortOption: SortOption?) = chapterController.changeSortOption(sortOption)

    fun changeFilterOption(filterOption: MangaConstants.ChapterDisplayOptions?) =
        chapterController.changeFilterOption(filterOption)

    fun changeScanlatorOption(scanlatorOption: MangaConstants.ScanlatorOption?) =
        chapterController.changeScanlatorOption(scanlatorOption)

    fun changeLanguageOption(languageOptions: MangaConstants.LanguageOption?) =
        chapterController.changeLanguageOption(languageOptions)

    fun setGlobalOption(option: MangaConstants.SetGlobal) =
        chapterController.setGlobalOption(option)

    fun clearRemovedChapters() = chapterController.clearRemovedChapters()

    fun openComment(chapterId: String) = chapterController.openComment(chapterId)

    fun getChapterUrl(chapter: SimpleChapter): String = chapterController.getChapterUrl(chapter)

    fun blockScanlator(blockType: MangaConstants.BlockType, name: String) =
        chapterController.blockScanlator(blockType, name)

    fun updateChapterListForDownloadState(
        chapterId: Long,
        downloadStatus: Download.State,
        downloadProgress: Int,
        chapters: List<ChapterItem>,
    ): List<ChapterItem> =
        chapterController.updateChapterListForDownloadState(
            chapterId = chapterId,
            downloadStatus = downloadStatus,
            downloadProgress = downloadProgress,
            chapters = chapters,
        )

    // --- Tracking controller delegations ---

    fun onTrackingUiAction(action: TrackingUiAction) = trackingController.onTrackingUiAction(action)

    fun updateTrackStatus(statusIndex: Int, trackAndService: TrackAndService) =
        trackingController.updateTrackStatus(statusIndex, trackAndService)

    fun updateTrackScore(scoreIndex: Int, trackAndService: TrackAndService) =
        trackingController.updateTrackScore(scoreIndex, trackAndService)

    fun updateTrackChapter(newChapterNumber: Int, trackAndService: TrackAndService) =
        trackingController.updateTrackChapter(newChapterNumber, trackAndService)

    fun updateTrackDate(trackDateChange: TrackDateChange) =
        trackingController.updateTrackDate(trackDateChange)

    fun searchTracker(title: String, service: TrackServiceItem) =
        trackingController.searchTracker(title, service)

    fun registerTracking(trackAndService: TrackAndService) =
        trackingController.registerTracking(trackAndService)

    fun removeTracking(alsoRemoveFromTracker: Boolean, service: TrackServiceItem) =
        trackingController.removeTracking(alsoRemoveFromTracker, service)

    fun autoAddTrackers(
        mangaItem: MangaItem,
        loggedInTrackerService: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ) = trackingController.autoAddTrackers(mangaItem, loggedInTrackerService, tracks)

    fun getDateFormat(): DateFormat = trackingController.getDateFormat()

    // --- Merge controller delegations ---

    fun removeMergedManga(mergedItem: MergedItemUiModel) =
        mergeController.removeMergedManga(mergedItem)

    fun clearMergeSearch() = mergeController.clearMergeSearch()

    fun searchMergedManga(query: String, mergeType: MergeType) =
        mergeController.searchMergedManga(query, mergeType)

    fun addMergedManga(searchItem: MergeSearchItemUiModel) =
        mergeController.addMergedManga(searchItem)

    // --- Artwork controller delegations ---

    fun selectArtwork(artworkId: String) = artworkController.selectArtwork(artworkId)

    fun saveCoverById(artworkId: String, destDir: UniFile? = null) =
        artworkController.saveCoverById(artworkId, destDir)

    fun setCoverById(artworkId: String) = artworkController.setCoverById(artworkId)

    fun shareManga() = artworkController.shareManga()

    fun shareCover(artworkId: String) = artworkController.shareCover(artworkId)

    fun saveCover(artwork: Artwork, destDir: UniFile? = null) =
        artworkController.saveCover(artwork, destDir)

    fun setCover(artwork: Artwork) = artworkController.setCover(artwork)

    fun resetCover() = artworkController.resetCover()

    fun updateMangaColor(vibrantColor: Int) = artworkController.updateMangaColor(vibrantColor)

    private suspend fun getDbManga(): Manga? {
        val manga = mangaRepository.getMangaById(mangaId)
        if (manga == null) TimberKt.w { "Manga $mangaId not found in database" }
        return manga
    }

    private fun createInitialCoreMangaState(manga: MangaItem?): CoreMangaState {
        return CoreMangaState(
            uuid = manga?.uuid().orEmpty(),
            currentTitle = manga?.let { it.userTitle.ifEmpty { it.title } } ?: "",
            originalTitle = manga?.title ?: "",
            alternativeTitles = manga?.altTitles ?: emptyList(),
        )
    }

    private fun createInitialState(manga: MangaItem?): MangaConstants.MangaDetailScreenState {
        val currentTitle = manga?.let { it.userTitle.ifEmpty { it.title } } ?: ""
        val originalTitle = manga?.title ?: ""
        val alternativeTitles = manga?.altTitles ?: emptyList()
        return MangaConstants.MangaDetailScreenState(
            general =
                MangaConstants.MangaScreenGeneralState(
                    mangaNotFound = manga == null,
                    vibrantColor = artworkController.state.value.vibrantColor,
                ),
            manga =
                MangaConstants.MangaScreenMangaState(
                    uuid = manga?.uuid().orEmpty(),
                    currentTitle = currentTitle,
                    originalTitle = originalTitle,
                    alternativeTitles = alternativeTitles,
                    currentArtwork = artworkController.state.value.currentArtwork,
                ),
        )
    }

    private data class CoreMangaState(
        val initialized: Boolean = false,
        val inLibrary: Boolean = false,
        val uuid: String = "",
        val currentTitle: String = "",
        val originalTitle: String = "",
        val alternativeTitles: List<String> = emptyList(),
        val artist: String = "",
        val author: String = "",
        val currentDescription: String = "",
        val genres: List<String> = emptyList(),
        val status: Int = 0,
        val isPornographic: Boolean = false,
        val langFlag: String? = null,
        val missingChapters: String = "",
        val stats: Stats? = null,
        val lastVolume: Int? = null,
        val lastChapter: Int? = null,
        val year: Int? = null,
        val externalLinks: List<ExternalLink> = emptyList(),
    )

    private data class ControllerStates(
        val artwork: MangaArtworkState,
        val track: MangaConstants.MangaScreenTrackState,
        val merge: MangaMergeState,
        val chapter: MangaChapterState,
    )
}
