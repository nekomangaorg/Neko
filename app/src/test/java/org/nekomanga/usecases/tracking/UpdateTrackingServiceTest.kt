package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toDbTrack

class UpdateTrackingServiceTest {

    private val trackItem =
        TrackItem(
            id = 1L,
            mangaId = 2L,
            trackServiceId = 3,
            mediaId = 4L,
            libraryId = 5L,
            title = "Title",
            lastChapterRead = 6f,
            totalChapters = 10,
            score = 7f,
            status = 1,
            trackingUrl = "url",
            startedReadingDate = 0L,
            finishedReadingDate = 0L,
        )

    private val serviceItem =
        TrackServiceItem(
            id = 3,
            nameRes = 0,
            logoRes = 0,
            logoColor = 0,
            statusList = listOf(),
            supportsReadingDates = false,
            canRemoveFromService = false,
            isAutoAddTracker = false,
            isMdList = false,
            status = { "" },
            displayScore = { "" },
            scoreList = listOf(),
            indexToScore = { 0f },
        )

    @Test
    fun `given valid service and track item when update is successful then returns success`() =
        runTest {
            // Arrange
            val trackRepository = mockk<TrackRepository>()
            val trackManager = mockk<TrackManager>()
            val trackService = mockk<TrackService>()
            val useCase = UpdateTrackingService(trackRepository, trackManager)

            every { trackManager.getService(3) } returns trackService
            coEvery { trackService.update(any(), any()) } returns mockk<Track>()
            coEvery { trackRepository.insertTrack(any()) } returns 1L

            // Act
            val result = useCase.await(trackItem, serviceItem)

            // Assert
            assertEquals(TrackingUpdate.Success, result)
        }

    @Test
    fun `given missing service when update is called then returns error wrapping IllegalStateException`() =
        runTest {
            // Arrange
            val trackRepository = mockk<TrackRepository>()
            val trackManager = mockk<TrackManager>()
            val useCase = UpdateTrackingService(trackRepository, trackManager)

            every { trackManager.getService(3) } returns null

            // Act
            val result = useCase.await(trackItem, serviceItem)

            // Assert
            assertTrue(result is TrackingUpdate.Error)
            result as TrackingUpdate.Error
            assertTrue(result.exception is IllegalStateException)
            assertEquals("Service not found", result.exception.message)
            assertEquals("Error updating tracker", result.message)
        }

    @Test
    fun `given service throws error when update is called then returns error`() = runTest {
        // Arrange
        val trackRepository = mockk<TrackRepository>()
        val trackManager = mockk<TrackManager>()
        val trackService = mockk<TrackService>()
        val useCase = UpdateTrackingService(trackRepository, trackManager)
        val expectedException = RuntimeException("Network error")

        every { trackManager.getService(3) } returns trackService
        coEvery { trackService.update(any(), any()) } throws expectedException

        // Act
        val result = useCase.await(trackItem, serviceItem)

        // Assert
        assertTrue(result is TrackingUpdate.Error)
        result as TrackingUpdate.Error
        assertEquals(expectedException, result.exception)
        assertEquals("Error updating tracker", result.message)
    }

    @Test
    fun `given the tracker call is cancelled when update is called then the cancellation is rethrown`() =
        runTest {
            val trackManager = mockk<TrackManager>()
            val trackService = mockk<TrackService>()
            val useCase = UpdateTrackingService(mockk(), trackManager)

            every { trackManager.getService(3) } returns trackService
            coEvery { trackService.update(any(), any()) } throws
                CancellationException("The manga screen was closed")

            val thrown = runCatching { useCase.await(trackItem, serviceItem) }.exceptionOrNull()

            assertTrue(thrown is CancellationException, "Expected a cancellation, got $thrown")
        }

    @Test
    fun `given reading the saved track is cancelled when edit is called then the cancellation is rethrown`() =
        runTest {
            val trackRepository = mockk<TrackRepository>()
            val useCase = UpdateTrackingService(trackRepository, mockk())
            var sent = false

            coEvery { trackRepository.getTrackByMangaIdAndTrackServiceId(any(), any()) } throws
                CancellationException("The manga screen was closed")

            val thrown = runCatching {
                useCase.edit(trackItem) {
                    sent = true
                    TrackingUpdate.Success
                }
            }
                .exceptionOrNull()

            assertTrue(thrown is CancellationException, "Expected a cancellation, got $thrown")
            assertFalse(sent)
        }

    @Test
    fun `given an edit is still sending when another tracker of the same manga is edited then that edit does not wait`() =
        runTest {
            assertEditDoesNotWait(trackItem.copy(trackServiceId = 4))
        }

    @Test
    fun `given an edit is still sending when the same tracker of another manga is edited then that edit does not wait`() =
        runTest {
            assertEditDoesNotWait(trackItem.copy(mangaId = 9L))
        }

    /** Holds an edit of [trackItem] in its send, then checks that an edit of [other] finishes. */
    private fun TestScope.assertEditDoesNotWait(other: TrackItem) {
        val trackRepository = mockk<TrackRepository>()
        coEvery { trackRepository.getTrackByMangaIdAndTrackServiceId(any(), any()) } answers
            {
                trackItem
                    .copy(mangaId = firstArg<Long>(), trackServiceId = secondArg<Int>())
                    .toDbTrack()
            }
        val useCase = UpdateTrackingService(trackRepository, mockk())
        val firstSend = CompletableDeferred<TrackingUpdate>()

        launch { useCase.edit(trackItem) { firstSend.await() } }
        runCurrent()
        val otherEdit = async { useCase.edit(other) { TrackingUpdate.Success } }
        runCurrent()

        try {
            assertTrue(otherEdit.isCompleted, "The second edit waited for the first one")
        } finally {
            firstSend.complete(TrackingUpdate.Success)
        }
    }
}
