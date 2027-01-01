package eu.kanade.tachiyomi.ui.manga.controller

import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.ui.manga.TrackingConstants
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackAndService
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackDateChange
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchUI
import java.text.DateFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.snackbar.SnackbarColor
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toTrackItem
import org.nekomanga.domain.track.toTrackServiceItem
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.sheets.TrackingDialogUiState
import org.nekomanga.presentation.components.sheets.TrackingSheetUiStateMapper
import org.nekomanga.presentation.components.sheets.TrackingUiAction
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import org.nekomanga.usecases.tracking.TrackUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [MangaTrackingController] scoped to a manga detail screen. */
class MangaTrackingControllerImpl(
    private val mangaId: Long,
    private val scope: CoroutineScope,
    mangaFlow: Flow<MangaItem>,
    tracksFlow: Flow<List<TrackItem>>,
    historyFlow: Flow<List<History>>,
    private val getSnackbarColor: () -> SnackbarColor?,
    private val trackManager: TrackManager = Injekt.get(),
    private val trackUseCases: TrackUseCases = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val trackRepository: TrackRepository = Injekt.get(),
    private val getDateFormatUseCase: GetDateFormatUseCase = Injekt.get(),
    private val appSnackbarManager: AppSnackbarManager = Injekt.get(),
) : MangaTrackingController {

    private var trackerSearchJob: Job? = null

    private val _activeTrackingDialog = MutableStateFlow<TrackingDialogUiState?>(null)
    private val _trackSearchResult =
        MutableStateFlow<TrackingConstants.TrackSearchResult>(
            TrackingConstants.TrackSearchResult.Loading,
        )

    private val _state = MutableStateFlow(MangaConstants.MangaScreenTrackState())
    override val state: StateFlow<MangaConstants.MangaScreenTrackState> = _state.asStateFlow()

    init {
        combine(
                mangaFlow,
                tracksFlow.onStart { emit(emptyList()) },
                historyFlow.onStart { emit(emptyList()) },
                _activeTrackingDialog,
                _trackSearchResult,
            ) { mangaItem, tracks, history, activeDialog, searchResult ->
                withContext(Dispatchers.Default) {
                    val loggedInServices = getLoggedInTrackServices()
                    if (!mangaItem.initialized) {
                        MangaConstants.MangaScreenTrackState(
                            loggedInTrackService = loggedInServices,
                            trackSearchResult = searchResult,
                            trackingSheetUiState =
                                TrackingSheetUiStateMapper.map(
                                    services = loggedInServices,
                                    tracks = emptyList(),
                                    inLibrary = false,
                                    dateFormat = getDateFormat(),
                                    activeDialog = activeDialog,
                                ),
                        )
                    } else {
                        val trackCount = loggedInServices.count { service ->
                            tracks.any { track ->
                                service.id == track.trackServiceId &&
                                    (!service.isMdList || !FollowStatus.isUnfollowed(track.status))
                            }
                        }
                        val validReadTimestamps = history.mapNotNull { entry ->
                            entry.last_read.takeIf { it > 0L }
                        }
                        val suggestedDates =
                            if (validReadTimestamps.isNotEmpty()) {
                                TrackingConstants.TrackingSuggestedDates(
                                    startDate = validReadTimestamps.min(),
                                    finishedDate = validReadTimestamps.max(),
                                )
                            } else {
                                null
                            }
                        MangaConstants.MangaScreenTrackState(
                            tracks = tracks,
                            loggedInTrackService = loggedInServices,
                            trackServiceCount = trackCount,
                            trackingSuggestedDates = suggestedDates,
                            trackSearchResult = searchResult,
                            trackingSheetUiState =
                                TrackingSheetUiStateMapper.map(
                                    services = loggedInServices,
                                    tracks = tracks,
                                    inLibrary = mangaItem.favorite,
                                    dateFormat = getDateFormat(),
                                    activeDialog = activeDialog,
                                ),
                        )
                    }
                }
            }
            .distinctUntilChanged()
            .onEach { nextState -> _state.value = nextState }
            .launchIn(scope)
    }

    override fun onTrackingUiAction(action: TrackingUiAction) {
        val trackState = _state.value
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

    override fun updateTrackStatus(statusIndex: Int, trackAndService: TrackAndService) {
        scope.launchIO {
            val trackingUpdate = trackUseCases.updateTrackStatus.await(statusIndex, trackAndService)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    override fun updateTrackScore(scoreIndex: Int, trackAndService: TrackAndService) {
        scope.launchIO {
            val trackingUpdate = trackUseCases.updateTrackScore.await(scoreIndex, trackAndService)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    override fun updateTrackChapter(newChapterNumber: Int, trackAndService: TrackAndService) {
        scope.launchIO {
            val trackingUpdate =
                trackUseCases.updateTrackChapter.await(newChapterNumber, trackAndService)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    override fun updateTrackDate(trackDateChange: TrackDateChange) {
        scope.launchIO {
            val trackingUpdate = trackUseCases.updateTrackDate.await(trackDateChange)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    override fun searchTracker(title: String, service: TrackServiceItem) {
        trackerSearchJob?.cancel()
        _trackSearchResult.value = TrackingConstants.TrackSearchResult.Loading
        trackerSearchJob = scope.launchIO {
            val dbManga = getDbManga() ?: return@launchIO
            val previouslyTracked = _state.value.tracks.any { service.id == it.trackServiceId }

            val result =
                trackUseCases.searchTracker.awaitNonFlow(title, service, dbManga, previouslyTracked)
            ensureActive()
            _trackSearchResult.value = result
        }
    }

    override fun registerTracking(trackAndService: TrackAndService) {
        scope.launchIO {
            val trackingUpdate = trackUseCases.registerTracking.await(trackAndService, mangaId)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    override fun removeTracking(alsoRemoveFromTracker: Boolean, service: TrackServiceItem) {
        scope.launchIO {
            val trackingUpdate =
                trackUseCases.removeTracking.await(alsoRemoveFromTracker, service, mangaId)
            handleTrackingUpdate(trackingUpdate)
        }
    }

    override fun autoAddTrackers(
        mangaItem: MangaItem,
        loggedInTrackerService: List<TrackServiceItem>?,
        tracks: List<TrackItem>?,
    ) {
        scope.launchIO {
            val resolvedServices = loggedInTrackerService ?: getLoggedInTrackServices()
            val resolvedTracks =
                tracks ?: trackRepository.getTracksForManga(mangaId).map { it.toTrackItem() }
            trackUseCases.autoAddTrackers(
                mangaItem = mangaItem,
                loggedInTrackerService = resolvedServices,
                tracks = resolvedTracks,
                onShowSnackbar = { message, prefixRes ->
                    scope.launchUI {
                        appSnackbarManager.showSnackbar(
                            SnackbarState(
                                message = message,
                                prefixRes = prefixRes,
                                snackBarColor = getSnackbarColor(),
                            ),
                        )
                    }
                },
            )
        }
    }

    override fun refreshTracking(
        isOnline: suspend () -> Boolean,
        onChaptersToMarkRead: (List<ChapterItem>) -> Unit,
    ) {
        scope.launchIO {
            if (!isOnline()) return@launchIO

            trackUseCases.refreshTracking.refreshTracking(
                mangaId = mangaId,
                onRefreshError = { _, serviceNameRes, errorMessage ->
                    delay(3000)
                    appSnackbarManager.showSnackbar(
                        SnackbarState(
                            message = errorMessage,
                            fieldRes = serviceNameRes,
                            messageRes = R.string.error_refreshing_,
                            snackBarColor = getSnackbarColor(),
                        ),
                    )
                },
                onChaptersToMarkRead = onChaptersToMarkRead,
            )
        }
    }

    override fun getDateFormat(): DateFormat {
        return getDateFormatUseCase()
    }

    private fun getLoggedInTrackServices(): List<TrackServiceItem> {
        return trackManager.services
            .mapNotNull { service ->
                if (service.value.isLogged()) service.value.toTrackServiceItem() else null
            }
            .toList()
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

    private suspend fun getDbManga(): Manga? {
        val manga = mangaRepository.getMangaById(mangaId)
        if (manga == null) TimberKt.w { "Manga $mangaId not found in database" }
        return manga
    }

    private suspend fun handleTrackingUpdate(trackingUpdate: TrackingUpdate) {
        when (trackingUpdate) {
            is TrackingUpdate.Success -> Unit
            is TrackingUpdate.Error -> {
                TimberKt.e(trackingUpdate.exception) { "handle tracking update had error" }
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        message = trackingUpdate.message,
                        snackBarColor = getSnackbarColor(),
                    ),
                )
            }
            is TrackingUpdate.NotRemoved ->
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.could_not_remove_from_,
                        fieldRes = trackingUpdate.trackerNameRes,
                        snackBarColor = getSnackbarColor(),
                    ),
                )
        }
    }
}
