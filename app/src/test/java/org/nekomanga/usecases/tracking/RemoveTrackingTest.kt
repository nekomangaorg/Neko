package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.track.TrackServiceItem

class RemoveTrackingTest {

    private val track = Track.create(TrackManager.MDLIST).apply { manga_id = MANGA_ID }
    private val trackRepository =
        mockk<TrackRepository>(relaxed = true) {
            coEvery { getTracksForManga(MANGA_ID) } returns listOf(track)
        }
    private val service =
        mockk<TrackService> {
            every { id } returns TrackManager.MDLIST
            every { canRemoveFromService() } returns true
        }
    private val serviceItem =
        mockk<TrackServiceItem> {
            every { id } returns TrackManager.MDLIST
            every { nameRes } returns NAME_RES
        }
    private val trackManager =
        mockk<TrackManager> { every { getService(TrackManager.MDLIST) } returns service }
    private val useCase = RemoveTracking(trackRepository, trackManager)

    @Test
    fun `given the tracker removes the title when tracking is removed then it succeeds`() =
        runTest {
            coEvery { service.removeFromService(track) } returns true

            useCase.await(true, serviceItem, MANGA_ID) shouldBe TrackingUpdate.Success

            verifyTrackDeleted()
        }

    @Test
    fun `given the tracker keeps the title when tracking is removed then the tracker is named`() =
        runTest {
            coEvery { service.removeFromService(track) } returns false

            useCase.await(true, serviceItem, MANGA_ID) shouldBe TrackingUpdate.NotRemoved(NAME_RES)

            verifyTrackDeleted()
        }

    @Test
    fun `given the request fails when tracking is removed then the tracker is named`() = runTest {
        coEvery { service.removeFromService(track) } throws IOException("offline")

        useCase.await(true, serviceItem, MANGA_ID) shouldBe TrackingUpdate.NotRemoved(NAME_RES)

        verifyTrackDeleted()
    }

    @Test
    fun `given only Neko is chosen when tracking is removed then the tracker is not asked`() =
        runTest {
            useCase.await(false, serviceItem, MANGA_ID) shouldBe TrackingUpdate.Success

            verifyTrackDeleted()
            coVerify(exactly = 0) { service.removeFromService(any()) }
        }

    private fun verifyTrackDeleted() = coVerify {
        trackRepository.deleteTrackByMangaIdAndTrackServiceId(MANGA_ID, TrackManager.MDLIST)
    }

    private companion object {
        const val MANGA_ID = 1L
        const val NAME_RES = 42
    }
}
