package org.nekomanga.presentation.components.sheets

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.DateFormat
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.presentation.components.icons.logoVector

@Immutable
data class TrackingSheetUiState(
    val services: List<TrackServiceCardUiModel> = emptyList(),
    val activeDialog: TrackingDialogUiState? = null,
)

@Immutable
data class TrackServiceCardUiModel(
    val serviceId: Int,
    val nameRes: Int,
    val logoRes: Int,
    val logoVector: ImageVector? = null,
    val logoColor: Int,
    val isTracked: Boolean,
    val trackTitle: String = "",
    val trackingUrl: String? = null,
    val isMdList: Boolean = false,
    val showRemoveButton: Boolean = false,
    val supportsReadingDates: Boolean = false,
    val statusText: String = "",
    val isCompletedStatus: Boolean = false,
    val lastChapterRead: Int = 0,
    val totalChapters: Int = 0,
    val scoreText: String = "",
    val hasScore: Boolean = false,
    val startDateText: String? = null,
    val finishDateText: String? = null,
)

@Immutable
sealed interface TrackingDialogUiState {
    val serviceId: Int

    data class Status(
        override val serviceId: Int,
        val nameRes: Int,
        val currentStatusIndex: Int,
        val statusOptions: List<String>,
    ) : TrackingDialogUiState

    data class Score(
        override val serviceId: Int,
        val nameRes: Int,
        val currentScore: String,
        val scoreList: List<String>,
    ) : TrackingDialogUiState

    data class Chapter(
        override val serviceId: Int,
        val currentChapter: Int,
        val totalChapters: Int,
    ) : TrackingDialogUiState

    data class Remove(
        override val serviceId: Int,
        val nameRes: Int,
        val canRemoveFromService: Boolean,
    ) : TrackingDialogUiState
}

sealed interface TrackingUiAction {
    data class OpenLink(val url: String, val title: String) : TrackingUiAction

    data class SearchTracker(val serviceId: Int) : TrackingUiAction

    data class OpenStatusDialog(val serviceId: Int) : TrackingUiAction

    data class OpenScoreDialog(val serviceId: Int) : TrackingUiAction

    data class OpenChapterDialog(val serviceId: Int) : TrackingUiAction

    data class OpenRemoveDialog(val serviceId: Int) : TrackingUiAction

    data class OpenDateSheet(val serviceId: Int, val isStartDate: Boolean) : TrackingUiAction

    data object DismissDialog : TrackingUiAction

    data class UpdateStatus(val serviceId: Int, val statusIndex: Int) : TrackingUiAction

    data class UpdateScore(val serviceId: Int, val scoreIndex: Int) : TrackingUiAction

    data class UpdateChapter(val serviceId: Int, val newChapter: Int) : TrackingUiAction

    data class RemoveTracking(val serviceId: Int, val alsoRemoveFromTracker: Boolean) :
        TrackingUiAction
}

/** Maps tracking services, tracks, and dialog state into [TrackingSheetUiState]. */
object TrackingSheetUiStateMapper {

    fun map(
        services: List<TrackServiceItem>,
        tracks: List<TrackItem>,
        inLibrary: Boolean,
        dateFormat: DateFormat,
        activeDialog: TrackingDialogUiState? = null,
    ): TrackingSheetUiState {
        val cards =
            services
                .distinctBy { it.id }
                .map { service ->
                    val track = tracks.firstOrNull { it.trackServiceId == service.id }
                    if (track == null) {
                        TrackServiceCardUiModel(
                            serviceId = service.id,
                            nameRes = service.nameRes,
                            logoRes = service.logoRes,
                            logoVector = service.logoVector(),
                            logoColor = service.logoColor,
                            isTracked = false,
                            isMdList = service.isMdList,
                            supportsReadingDates = service.supportsReadingDates,
                        )
                    } else {
                        TrackServiceCardUiModel(
                            serviceId = service.id,
                            nameRes = service.nameRes,
                            logoRes = service.logoRes,
                            logoVector = service.logoVector(),
                            logoColor = service.logoColor,
                            isTracked = true,
                            trackTitle = track.title,
                            trackingUrl = track.trackingUrl,
                            isMdList = service.isMdList,
                            showRemoveButton = !(service.isAutoAddTracker && inLibrary),
                            supportsReadingDates = service.supportsReadingDates,
                            statusText = service.status(track.status),
                            isCompletedStatus = service.isCompletedStatus(track.status),
                            lastChapterRead = track.lastChapterRead.toInt(),
                            totalChapters = track.totalChapters,
                            scoreText = service.displayScore(track),
                            hasScore = track.score != 0f,
                            startDateText =
                                track.startedReadingDate
                                    .takeIf { it > 0L }
                                    ?.let { dateFormat.format(it) },
                            finishDateText =
                                track.finishedReadingDate
                                    .takeIf { it > 0L }
                                    ?.let { dateFormat.format(it) },
                        )
                    }
                }

        val validDialog = activeDialog?.takeIf { dialog ->
            cards.any { it.serviceId == dialog.serviceId && it.isTracked }
        }

        return TrackingSheetUiState(
            services = cards,
            activeDialog = validDialog,
        )
    }

    fun buildStatusDialog(
        serviceId: Int,
        services: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ): TrackingDialogUiState.Status? {
        val service = services.firstOrNull { it.id == serviceId } ?: return null
        val track = tracks.firstOrNull { it.trackServiceId == serviceId } ?: return null
        val currentStatusIndex = service.statusList.indexOf(track.status).coerceAtLeast(0)
        val statusOptions = service.statusList.map { service.status(it) }
        return TrackingDialogUiState.Status(
            serviceId = service.id,
            nameRes = service.nameRes,
            currentStatusIndex = currentStatusIndex,
            statusOptions = statusOptions,
        )
    }

    fun buildScoreDialog(
        serviceId: Int,
        services: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ): TrackingDialogUiState.Score? {
        val service = services.firstOrNull { it.id == serviceId } ?: return null
        val track = tracks.firstOrNull { it.trackServiceId == serviceId } ?: return null
        return TrackingDialogUiState.Score(
            serviceId = service.id,
            nameRes = service.nameRes,
            currentScore = service.displayScore(track),
            scoreList = service.scoreList,
        )
    }

    fun buildChapterDialog(
        serviceId: Int,
        services: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ): TrackingDialogUiState.Chapter? {
        val service = services.firstOrNull { it.id == serviceId } ?: return null
        val track = tracks.firstOrNull { it.trackServiceId == serviceId } ?: return null
        return TrackingDialogUiState.Chapter(
            serviceId = service.id,
            currentChapter = track.lastChapterRead.toInt(),
            totalChapters = track.totalChapters,
        )
    }

    fun buildRemoveDialog(
        serviceId: Int,
        services: List<TrackServiceItem>,
        tracks: List<TrackItem>,
    ): TrackingDialogUiState.Remove? {
        val service = services.firstOrNull { it.id == serviceId } ?: return null
        tracks.firstOrNull { it.trackServiceId == serviceId } ?: return null
        return TrackingDialogUiState.Remove(
            serviceId = service.id,
            nameRes = service.nameRes,
            canRemoveFromService = service.canRemoveFromService,
        )
    }
}
