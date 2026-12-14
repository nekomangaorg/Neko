package org.nekomanga.presentation.components.sheets

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Test
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem

class TrackingSheetUiStateMapperTest {

    private val utcDateFormat =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

    private val sampleVector: ImageVector =
        ImageVector.Builder(
                name = "TrackerIcon",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .addPath(
                pathData = emptyList(),
                fill = SolidColor(Color.Black),
            )
            .build()

    private fun createService(
        id: Int,
        nameRes: Int = 100 + id,
        logoRes: Int = 200 + id,
        logoVector: ImageVector? = null,
        logoColor: Int = 0xFF123456.toInt(),
        statusList: List<Int> = listOf(1, 2, 3),
        supportsReadingDates: Boolean = true,
        canRemoveFromService: Boolean = true,
        isAutoAddTracker: Boolean = false,
        isMdList: Boolean = false,
        scoreList: List<String> = listOf("-", "1", "5", "8.5", "10"),
        completedStatusCode: Int = 2,
    ): TrackServiceItem {
        return TrackServiceItem(
            id = id,
            nameRes = nameRes,
            logoRes = logoRes,
            logoVector = logoVector,
            logoColor = logoColor,
            statusList = statusList,
            supportsReadingDates = supportsReadingDates,
            canRemoveFromService = canRemoveFromService,
            isAutoAddTracker = isAutoAddTracker,
            isMdList = isMdList,
            status = { code ->
                when (code) {
                    1 -> "Reading"
                    2 -> "Completed"
                    3 -> "Plan to Read"
                    else -> "Unknown ($code)"
                }
            },
            displayScore = { track ->
                if (track.score == 0f) "-" else String.format(Locale.US, "%.1f", track.score)
            },
            scoreList = scoreList,
            indexToScore = { index -> index.toFloat() },
            isCompletedStatus = { code -> code == completedStatusCode },
        )
    }

    private fun createTrack(
        trackServiceId: Int,
        id: Long? = 1L,
        mangaId: Long = 50L,
        mediaId: Long = 999L,
        libraryId: Long? = 10L,
        title: String = "Tracked Manga $trackServiceId",
        lastChapterRead: Float = 14f,
        totalChapters: Int = 100,
        score: Float = 8.5f,
        status: Int = 1,
        trackingUrl: String = "https://tracker.example/manga/$trackServiceId",
        startedReadingDate: Long = 0L,
        finishedReadingDate: Long = 0L,
    ): TrackItem {
        return TrackItem(
            id = id,
            mangaId = mangaId,
            trackServiceId = trackServiceId,
            mediaId = mediaId,
            libraryId = libraryId,
            title = title,
            lastChapterRead = lastChapterRead,
            totalChapters = totalChapters,
            score = score,
            status = status,
            trackingUrl = trackingUrl,
            startedReadingDate = startedReadingDate,
            finishedReadingDate = finishedReadingDate,
        )
    }

    @Test
    fun `given empty services and tracks when mapped then returns empty services list and null activeDialog`() {
        // Given
        val emptyServices = emptyList<TrackServiceItem>()
        val emptyTracks = emptyList<TrackItem>()

        // When
        val result =
            TrackingSheetUiStateMapper.map(
                services = emptyServices,
                tracks = emptyTracks,
                inLibrary = true,
                dateFormat = utcDateFormat,
                activeDialog = null,
            )

        // Then
        result shouldBe TrackingSheetUiState(services = emptyList(), activeDialog = null)
        result.services.shouldBeEmpty()
        result.activeDialog.shouldBeNull()
    }

    @Test
    fun `given duplicate services and mixed tracked and untracked items when mapped then deduplicates by id and maps tracked and untracked cards`() {
        // Given
        val trackedService =
            createService(
                id = 1,
                nameRes = 101,
                logoRes = 201,
                logoVector = sampleVector,
                logoColor = 111,
                supportsReadingDates = true,
                isMdList = true,
            )
        val duplicateTrackedService =
            createService(
                id = 1,
                nameRes = 999,
                logoRes = 999,
                logoColor = 999,
            )
        val untrackedService =
            createService(
                id = 2,
                nameRes = 102,
                logoRes = 202,
                logoVector = null,
                logoColor = 222,
                supportsReadingDates = false,
                isMdList = false,
            )
        val completedTrack =
            createTrack(
                trackServiceId = 1,
                title = "Berserk",
                lastChapterRead = 364.8f,
                totalChapters = 376,
                score = 9.5f,
                status = 2,
                trackingUrl = "https://mangadex.org/title/berserk",
            )

        // When
        val state =
            TrackingSheetUiStateMapper.map(
                services = listOf(trackedService, untrackedService, duplicateTrackedService),
                tracks = listOf(completedTrack),
                inLibrary = true,
                dateFormat = utcDateFormat,
            )

        // Then
        state.services shouldHaveSize 2
        state.services[0] shouldBe
            TrackServiceCardUiModel(
                serviceId = 1,
                nameRes = 101,
                logoRes = 201,
                logoVector = sampleVector,
                logoColor = 111,
                isTracked = true,
                trackTitle = "Berserk",
                trackingUrl = "https://mangadex.org/title/berserk",
                isMdList = true,
                showRemoveButton = true,
                supportsReadingDates = true,
                statusText = "Completed",
                isCompletedStatus = true,
                lastChapterRead = 364,
                totalChapters = 376,
                scoreText = "9.5",
                hasScore = true,
                startDateText = null,
                finishDateText = null,
            )
        state.services[1] shouldBe
            TrackServiceCardUiModel(
                serviceId = 2,
                nameRes = 102,
                logoRes = 202,
                logoVector = null,
                logoColor = 222,
                isTracked = false,
                isMdList = false,
                supportsReadingDates = false,
            )
    }

    @Test
    fun `given autoAddTracker and standard tracker when mapped with inLibrary true and false then computes showRemoveButton accurately`() {
        // Given
        val autoAddService = createService(id = 1, isAutoAddTracker = true)
        val regularService = createService(id = 2, isAutoAddTracker = false)
        val services = listOf(autoAddService, regularService)
        val tracks = listOf(createTrack(trackServiceId = 1), createTrack(trackServiceId = 2))

        // When
        val inLibraryState =
            TrackingSheetUiStateMapper.map(
                services = services,
                tracks = tracks,
                inLibrary = true,
                dateFormat = utcDateFormat,
            )
        val notInLibraryState =
            TrackingSheetUiStateMapper.map(
                services = services,
                tracks = tracks,
                inLibrary = false,
                dateFormat = utcDateFormat,
            )

        // Then: !(isAutoAddTracker && inLibrary)
        inLibraryState.services.map { it.serviceId to it.showRemoveButton } shouldContainExactly
            listOf(1 to false, 2 to true)
        notInLibraryState.services.map { it.serviceId to it.showRemoveButton } shouldContainExactly
            listOf(1 to true, 2 to true)
    }

    @Test
    fun `given zero vs positive scores and non-positive vs positive reading dates when mapped then formats score and dates accurately`() {
        // Given
        val service1 = createService(id = 1)
        val service2 = createService(id = 2)
        // 2024-01-01T00:00:00Z and 2024-02-15T00:00:00Z
        val startEpochMillis = 1_704_067_200_000L
        val finishEpochMillis = 1_707_955_200_000L

        val zeroScoreNonPositiveDatesTrack =
            createTrack(
                trackServiceId = 1,
                score = 0f,
                startedReadingDate = 0L,
                finishedReadingDate = -500L,
            )
        val positiveScorePositiveDatesTrack =
            createTrack(
                trackServiceId = 2,
                score = 8.0f,
                startedReadingDate = startEpochMillis,
                finishedReadingDate = finishEpochMillis,
            )

        // When
        val state =
            TrackingSheetUiStateMapper.map(
                services = listOf(service1, service2),
                tracks = listOf(zeroScoreNonPositiveDatesTrack, positiveScorePositiveDatesTrack),
                inLibrary = true,
                dateFormat = utcDateFormat,
            )

        // Then
        val firstCard = state.services[0]
        firstCard.hasScore shouldBe false
        firstCard.scoreText shouldBe "-"
        firstCard.startDateText.shouldBeNull()
        firstCard.finishDateText.shouldBeNull()

        val secondCard = state.services[1]
        secondCard.hasScore shouldBe true
        secondCard.scoreText shouldBe "8.0"
        secondCard.startDateText shouldBe "2024-01-01"
        secondCard.finishDateText shouldBe "2024-02-15"
    }

    @Test
    fun `given activeDialog for tracked untracked and missing serviceId when mapped then preserves tracked dialog and evicts stale dialogs to null`() {
        // Given
        val trackedService = createService(id = 1)
        val untrackedService = createService(id = 2)
        val services = listOf(trackedService, untrackedService)
        val tracks = listOf(createTrack(trackServiceId = 1))

        val trackedDialog =
            TrackingDialogUiState.Chapter(
                serviceId = 1,
                currentChapter = 14,
                totalChapters = 100,
            )
        val untrackedDialog =
            TrackingDialogUiState.Chapter(
                serviceId = 2,
                currentChapter = 1,
                totalChapters = 10,
            )
        val missingServiceDialog =
            TrackingDialogUiState.Remove(
                serviceId = 99,
                nameRes = 199,
                canRemoveFromService = true,
            )

        // When
        val preservedState =
            TrackingSheetUiStateMapper.map(
                services = services,
                tracks = tracks,
                inLibrary = true,
                dateFormat = utcDateFormat,
                activeDialog = trackedDialog,
            )
        val evictedUntrackedState =
            TrackingSheetUiStateMapper.map(
                services = services,
                tracks = tracks,
                inLibrary = true,
                dateFormat = utcDateFormat,
                activeDialog = untrackedDialog,
            )
        val evictedMissingState =
            TrackingSheetUiStateMapper.map(
                services = services,
                tracks = tracks,
                inLibrary = true,
                dateFormat = utcDateFormat,
                activeDialog = missingServiceDialog,
            )

        // Then
        preservedState.activeDialog shouldBe trackedDialog
        evictedUntrackedState.activeDialog.shouldBeNull()
        evictedMissingState.activeDialog.shouldBeNull()
    }

    @Test
    fun `given valid tracked service when building Status Score Chapter and Remove dialogs then returns populated dialog states`() {
        // Given
        val service =
            createService(
                id = 3,
                nameRes = 303,
                statusList = listOf(1, 2, 3),
                canRemoveFromService = false,
                scoreList = listOf("-", "7.0", "8.5", "10.0"),
            )
        val track =
            createTrack(
                trackServiceId = 3,
                lastChapterRead = 27.9f,
                totalChapters = 80,
                score = 8.5f,
                status = 3,
            )
        val services = listOf(service)
        val tracks = listOf(track)

        // When
        val statusDialog = TrackingSheetUiStateMapper.buildStatusDialog(3, services, tracks)
        val scoreDialog = TrackingSheetUiStateMapper.buildScoreDialog(3, services, tracks)
        val chapterDialog = TrackingSheetUiStateMapper.buildChapterDialog(3, services, tracks)
        val removeDialog = TrackingSheetUiStateMapper.buildRemoveDialog(3, services, tracks)

        // Then
        statusDialog shouldBe
            TrackingDialogUiState.Status(
                serviceId = 3,
                nameRes = 303,
                currentStatusIndex = 2,
                statusOptions = listOf("Reading", "Completed", "Plan to Read"),
            )
        scoreDialog shouldBe
            TrackingDialogUiState.Score(
                serviceId = 3,
                nameRes = 303,
                currentScore = "8.5",
                scoreList = listOf("-", "7.0", "8.5", "10.0"),
            )
        chapterDialog shouldBe
            TrackingDialogUiState.Chapter(
                serviceId = 3,
                currentChapter = 27,
                totalChapters = 80,
            )
        removeDialog shouldBe
            TrackingDialogUiState.Remove(
                serviceId = 3,
                nameRes = 303,
                canRemoveFromService = false,
            )
    }

    @Test
    fun `given unknown or untracked serviceId when building dialogs then all builders return null`() {
        // Given
        val trackedService = createService(id = 1)
        val untrackedService = createService(id = 2)
        val services = listOf(trackedService, untrackedService)
        val tracks = listOf(createTrack(trackServiceId = 1))

        // When / Then: Untracked serviceId (2)
        TrackingSheetUiStateMapper.buildStatusDialog(2, services, tracks).shouldBeNull()
        TrackingSheetUiStateMapper.buildScoreDialog(2, services, tracks).shouldBeNull()
        TrackingSheetUiStateMapper.buildChapterDialog(2, services, tracks).shouldBeNull()
        TrackingSheetUiStateMapper.buildRemoveDialog(2, services, tracks).shouldBeNull()

        // When / Then: Unknown serviceId (404)
        TrackingSheetUiStateMapper.buildStatusDialog(404, services, tracks).shouldBeNull()
        TrackingSheetUiStateMapper.buildScoreDialog(404, services, tracks).shouldBeNull()
        TrackingSheetUiStateMapper.buildChapterDialog(404, services, tracks).shouldBeNull()
        TrackingSheetUiStateMapper.buildRemoveDialog(404, services, tracks).shouldBeNull()
    }

    @Test
    fun `given track status absent from service statusList when buildStatusDialog called then coerces currentStatusIndex to zero`() {
        // Given
        val service = createService(id = 5, nameRes = 505, statusList = listOf(1, 2, 3))
        val trackWithUnlistedStatus = createTrack(trackServiceId = 5, status = 99)

        // When
        val statusDialog =
            TrackingSheetUiStateMapper.buildStatusDialog(
                serviceId = 5,
                services = listOf(service),
                tracks = listOf(trackWithUnlistedStatus),
            )

        // Then
        statusDialog shouldBe
            TrackingDialogUiState.Status(
                serviceId = 5,
                nameRes = 505,
                currentStatusIndex = 0,
                statusOptions = listOf("Reading", "Completed", "Plan to Read"),
            )
    }
}
