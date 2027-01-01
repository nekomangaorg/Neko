package eu.kanade.tachiyomi.ui.manga.controller

import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.HistoryImpl
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.ReadingDate
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackAndService
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackDateChange
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackSearchResult
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackingSuggestedDates
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.presentation.components.sheets.TrackingDialogUiState
import org.nekomanga.presentation.components.sheets.TrackingUiAction
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import org.nekomanga.usecases.tracking.AutoAddTrackers
import org.nekomanga.usecases.tracking.RefreshTrackingUseCase
import org.nekomanga.usecases.tracking.RegisterTracking
import org.nekomanga.usecases.tracking.RemoveTracking
import org.nekomanga.usecases.tracking.SearchTracker
import org.nekomanga.usecases.tracking.TrackUseCases
import org.nekomanga.usecases.tracking.UpdateTrackChapter
import org.nekomanga.usecases.tracking.UpdateTrackDate
import org.nekomanga.usecases.tracking.UpdateTrackScore
import org.nekomanga.usecases.tracking.UpdateTrackStatus

class MangaTrackingControllerTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val mangaFlow = MutableStateFlow(MangaItem(id = MANGA_ID, initialized = true))
    private val tracksFlow = MutableStateFlow<List<TrackItem>>(emptyList())
    private val historyFlow = MutableStateFlow<List<History>>(emptyList())

    private val trackManager: TrackManager = mockk()
    private val mangaRepository: MangaRepository = mockk()
    private val trackRepository: TrackRepository = mockk()
    private val getDateFormatUseCase: GetDateFormatUseCase = mockk()
    private val appSnackbarManager: AppSnackbarManager = mockk(relaxed = true)

    private val registerTracking: RegisterTracking = mockk()
    private val removeTracking: RemoveTracking = mockk()
    private val updateTrackStatus: UpdateTrackStatus = mockk()
    private val updateTrackScore: UpdateTrackScore = mockk()
    private val updateTrackChapter: UpdateTrackChapter = mockk()
    private val updateTrackDate: UpdateTrackDate = mockk()
    private val searchTracker: SearchTracker = mockk()
    private val refreshTracking: RefreshTrackingUseCase = mockk(relaxed = true)
    private val autoAddTrackers: AutoAddTrackers = mockk(relaxed = true)

    private val trackUseCases: TrackUseCases = mockk()
    private val controllerScopes = mutableListOf<CoroutineScope>()

    private val dateFormat: DateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    @BeforeEach
    fun setUp() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher

        every { getDateFormatUseCase.invoke() } returns dateFormat
        every { trackManager.services } returns hashMapOf()

        every { trackUseCases.registerTracking } returns registerTracking
        every { trackUseCases.removeTracking } returns removeTracking
        every { trackUseCases.updateTrackStatus } returns updateTrackStatus
        every { trackUseCases.updateTrackScore } returns updateTrackScore
        every { trackUseCases.updateTrackChapter } returns updateTrackChapter
        every { trackUseCases.updateTrackDate } returns updateTrackDate
        every { trackUseCases.searchTracker } returns searchTracker
        every { trackUseCases.refreshTracking } returns refreshTracking
        every { trackUseCases.autoAddTrackers } returns autoAddTrackers
    }

    @AfterEach
    fun tearDown() {
        controllerScopes.forEach { it.cancel() }
        controllerScopes.clear()
        unmockkAll()
    }

    private fun createController(): MangaTrackingControllerImpl {
        val scope = CoroutineScope(SupervisorJob() + mainDispatcherExtension.testDispatcher)
        controllerScopes += scope
        return MangaTrackingControllerImpl(
            mangaId = MANGA_ID,
            scope = scope,
            mangaFlow = mangaFlow,
            tracksFlow = tracksFlow,
            historyFlow = historyFlow,
            getSnackbarColor = { null },
            trackManager = trackManager,
            trackUseCases = trackUseCases,
            mangaRepository = mangaRepository,
            trackRepository = trackRepository,
            getDateFormatUseCase = getDateFormatUseCase,
            appSnackbarManager = appSnackbarManager,
        )
    }

    private fun mockLoggedInTrackService(serviceId: Int = 2): TrackService {
        val service = mockk<TrackService>(relaxed = true)
        every { service.id } returns serviceId
        every { service.isLogged() } returns true
        every { service.isMdList() } returns false
        every { service.getStatusList() } returns listOf(1, 2)
        every { service.getScoreList() } returns listOf("0", "1")
        every { service.getStatus(any()) } returns "Reading"
        every { service.displayScore(any()) } returns "1"
        return service
    }

    private fun sampleServiceItem(id: Int = 2): TrackServiceItem {
        return TrackServiceItem(
            id = id,
            nameRes = 0,
            logoColor = 0,
            statusList = listOf(1, 2),
            supportsReadingDates = true,
            canRemoveFromService = true,
            isAutoAddTracker = false,
            isMdList = false,
            status = { "Reading" },
            displayScore = { "0" },
            scoreList = listOf("0", "1"),
            indexToScore = { it.toFloat() },
        )
    }

    private fun sampleTrackItem(id: Long = 10L, serviceId: Int = 2): TrackItem {
        return TrackItem(
            id = id,
            mangaId = MANGA_ID,
            trackServiceId = serviceId,
            mediaId = 100L,
            libraryId = null,
            title = "Test Manga",
            lastChapterRead = 5f,
            totalChapters = 10,
            score = 8f,
            status = 1,
            trackingUrl = "https://tracker.test/100",
            startedReadingDate = 0L,
            finishedReadingDate = 0L,
        )
    }

    @Test
    fun `given history with zero and positive last_read when state updates then trackingSuggestedDates uses min and max positive timestamps`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            historyFlow.value =
                listOf(
                    HistoryImpl().apply {
                        chapter_id = 1L
                        last_read = 0L
                    },
                    HistoryImpl().apply {
                        chapter_id = 2L
                        last_read = -5L
                    },
                )
            val controller = createController()
            advanceUntilIdle()

            // Then (no valid timestamps > 0L)
            controller.state.value.trackingSuggestedDates shouldBe null

            // When
            historyFlow.value =
                listOf(
                    HistoryImpl().apply {
                        chapter_id = 1L
                        last_read = 0L
                    },
                    HistoryImpl().apply {
                        chapter_id = 2L
                        last_read = 5000L
                    },
                    HistoryImpl().apply {
                        chapter_id = 3L
                        last_read = 1000L
                    },
                    HistoryImpl().apply {
                        chapter_id = 4L
                        last_read = 9000L
                    },
                )
            advanceUntilIdle()

            // Then
            controller.state.value.trackingSuggestedDates shouldBe
                TrackingSuggestedDates(startDate = 1000L, finishedDate = 9000L)
        }

    @Test
    fun `given uninitialized manga when state emits then loggedInTrackService is preserved while tracks remain empty`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val service = mockLoggedInTrackService(serviceId = 2)
            every { trackManager.services } returns hashMapOf(2 to service)
            mangaFlow.value = MangaItem(id = MANGA_ID, initialized = false)
            tracksFlow.value = listOf(sampleTrackItem(serviceId = 2))

            // When
            val controller = createController()
            advanceUntilIdle()

            // Then
            controller.state.value.loggedInTrackService shouldHaveSize 1
            controller.state.value.loggedInTrackService.first().id shouldBe 2
            controller.state.value.tracks.shouldBeEmpty()
            controller.state.value.trackServiceCount shouldBe 0
        }

    @Test
    fun `given null services and tracks when autoAddTrackers is called then fresh services and tracks are resolved`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val service = mockLoggedInTrackService(serviceId = 2)
            every { trackManager.services } returns hashMapOf(2 to service)
            val dbTrack =
                Track.create(2).apply {
                    id = 11L
                    manga_id = MANGA_ID
                    media_id = 500L
                    title = "Fresh Track"
                }
            coEvery { trackRepository.getTracksForManga(MANGA_ID) } returns listOf(dbTrack)

            val controller = createController()
            advanceUntilIdle()
            val mangaItem = MangaItem(id = MANGA_ID, title = "Manga", initialized = true)

            // When
            controller.autoAddTrackers(mangaItem)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { trackRepository.getTracksForManga(MANGA_ID) }
            coVerify(exactly = 1) {
                autoAddTrackers.invoke(
                    mangaItem = mangaItem,
                    loggedInTrackerService = match { it.size == 1 && it.first().id == 2 },
                    tracks = match { it.size == 1 && it.first().title == "Fresh Track" },
                    onShowSnackbar = any(),
                )
            }
        }

    @Test
    fun `given overlapping tracker searches when searchTracker is called then Loading resets and stale search is cancelled`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val dbManga = Manga.create("/manga/1", "Test", 1L).apply { id = MANGA_ID }
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns dbManga
            val serviceItem = sampleServiceItem(id = 2)
            val controller = createController()
            advanceUntilIdle()

            val firstGate = CompletableDeferred<Unit>()
            val secondGate = CompletableDeferred<Unit>()
            coEvery { searchTracker.awaitNonFlow("stale", serviceItem, dbManga, false) } coAnswers
                {
                    firstGate.await()
                    TrackSearchResult.NoResult
                }
            coEvery { searchTracker.awaitNonFlow("fresh", serviceItem, dbManga, false) } coAnswers
                {
                    secondGate.await()
                    TrackSearchResult.Success(emptyList())
                }

            // When
            controller.searchTracker("stale", serviceItem)
            controller.state.value.trackSearchResult shouldBe TrackSearchResult.Loading
            runCurrent()

            controller.searchTracker("fresh", serviceItem)
            controller.state.value.trackSearchResult shouldBe TrackSearchResult.Loading
            runCurrent()

            firstGate.complete(Unit)
            runCurrent()
            controller.state.value.trackSearchResult shouldBe TrackSearchResult.Loading

            secondGate.complete(Unit)
            advanceUntilIdle()

            // Then
            (controller.state.value.trackSearchResult is TrackSearchResult.Success) shouldBe true
        }

    @Test
    fun `given missing manga when searchTracker is called then searchTracker use case is skipped`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null
            val controller = createController()
            advanceUntilIdle()

            // When
            controller.searchTracker("query", sampleServiceItem())
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { searchTracker.awaitNonFlow(any(), any(), any(), any()) }
        }

    @Test
    fun `given tracking actions when register remove and updateTrack methods are called then use cases execute and errors show snackbar`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val serviceItem = sampleServiceItem(id = 2)
            val trackItem = sampleTrackItem(serviceId = 2)
            val trackAndService = TrackAndService(trackItem, serviceItem)
            val dateChange =
                TrackDateChange.EditTrackingDate(
                    ReadingDate.Start,
                    LocalDate.of(2026, 1, 1),
                    trackAndService,
                )

            coEvery { registerTracking.await(trackAndService, MANGA_ID) } returns
                TrackingUpdate.Success
            coEvery { removeTracking.await(true, serviceItem, MANGA_ID) } returns
                TrackingUpdate.Success
            coEvery { updateTrackStatus.await(1, trackAndService) } returns TrackingUpdate.Success
            coEvery { updateTrackScore.await(1, trackAndService) } returns TrackingUpdate.Success
            coEvery { updateTrackChapter.await(12, trackAndService) } returns TrackingUpdate.Success
            coEvery { updateTrackDate.await(dateChange) } returns
                TrackingUpdate.Error("Date error", RuntimeException("boom"))

            val controller = createController()
            advanceUntilIdle()

            // When
            controller.registerTracking(trackAndService)
            controller.removeTracking(alsoRemoveFromTracker = true, service = serviceItem)
            controller.updateTrackStatus(1, trackAndService)
            controller.updateTrackScore(1, trackAndService)
            controller.updateTrackChapter(12, trackAndService)
            controller.updateTrackDate(dateChange)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { registerTracking.await(trackAndService, MANGA_ID) }
            coVerify(exactly = 1) { removeTracking.await(true, serviceItem, MANGA_ID) }
            coVerify(exactly = 1) { updateTrackStatus.await(1, trackAndService) }
            coVerify(exactly = 1) { updateTrackScore.await(1, trackAndService) }
            coVerify(exactly = 1) { updateTrackChapter.await(12, trackAndService) }
            coVerify(exactly = 1) { updateTrackDate.await(dateChange) }
            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(match { it.message == "Date error" })
            }
        }

    @Test
    fun `given the tracker keeps the title when tracking is removed then a snackbar names the tracker`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val serviceItem = sampleServiceItem(id = 2)
            coEvery { removeTracking.await(true, serviceItem, MANGA_ID) } returns
                TrackingUpdate.NotRemoved(R.string.mdlist)
            val controller = createController()
            advanceUntilIdle()

            controller.removeTracking(alsoRemoveFromTracker = true, service = serviceItem)
            advanceUntilIdle()

            coVerify(exactly = 1) {
                appSnackbarManager.showSnackbar(
                    SnackbarState(
                        messageRes = R.string.could_not_remove_from_,
                        fieldRes = R.string.mdlist,
                    ),
                )
            }
        }

    @Test
    fun `given dialog actions when onTrackingUiAction is called then dialog state updates and actions dispatch`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val service = mockLoggedInTrackService(serviceId = 2)
            every { trackManager.services } returns hashMapOf(2 to service)
            tracksFlow.value = listOf(sampleTrackItem(serviceId = 2))
            coEvery { updateTrackStatus.await(1, any()) } returns TrackingUpdate.Success

            val controller = createController()
            advanceUntilIdle()

            // When
            controller.onTrackingUiAction(TrackingUiAction.OpenStatusDialog(serviceId = 2))
            advanceUntilIdle()

            // Then
            (controller.state.value.trackingSheetUiState.activeDialog
                is TrackingDialogUiState.Status) shouldBe true

            // When
            controller.onTrackingUiAction(
                TrackingUiAction.UpdateStatus(serviceId = 2, statusIndex = 1),
            )
            advanceUntilIdle()

            // Then
            controller.state.value.trackingSheetUiState.activeDialog shouldBe null
            coVerify(exactly = 1) { updateTrackStatus.await(1, any()) }
        }

    companion object {
        private const val MANGA_ID = 1L
    }
}
