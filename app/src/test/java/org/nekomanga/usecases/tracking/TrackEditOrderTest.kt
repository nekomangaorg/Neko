package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.ReadingDate
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackAndService
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackDateChange
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toDbTrack
import org.nekomanga.domain.track.toTrackItem

/**
 * A tracking dialog keeps the track it opened with. Each test opens two dialogs on the same copy
 * and checks that the second edit keeps what the first one changed. Every use case gets its own
 * UpdateTrackingService, as in TrackUseCases.
 */
class TrackEditOrderTest {

    private val trackRepository = mockk<TrackRepository>()
    private val tracker = mockk<TrackService>()
    private val mdList = mockk<MdList>()
    private val trackManager = mockk<TrackManager>()

    private val updateTrackStatus =
        UpdateTrackStatus(UpdateTrackingService(trackRepository, trackManager), trackManager)
    private val updateTrackScore =
        UpdateTrackScore(UpdateTrackingService(trackRepository, trackManager), trackManager)
    private val updateTrackChapter =
        UpdateTrackChapter(UpdateTrackingService(trackRepository, trackManager))
    private val updateTrackDate =
        UpdateTrackDate(UpdateTrackingService(trackRepository, trackManager))

    /** The row in the database, or null once the tracker was removed. */
    private var saved: TrackItem? = null

    /** Every track sent to a tracker, in order. */
    private val sent = mutableListOf<TrackItem>()

    @BeforeEach
    fun setup() {
        coEvery { trackRepository.getTrackByMangaIdAndTrackServiceId(any(), any()) } answers
            {
                saved
                    ?.takeIf {
                        it.mangaId == firstArg<Long>() && it.trackServiceId == secondArg<Int>()
                    }
                    ?.toDbTrack()
            }
        coEvery { trackRepository.insertTrack(any()) } answers
            {
                saved = firstArg<Track>().toTrackItem()
                1L
            }
        every { trackManager.getService(TRACKER_ID) } returns tracker
        every { trackManager.getService(TrackManager.MDLIST) } returns mdList
        every { trackManager.mdList } returns mdList
        coEvery { tracker.update(any(), any()) } answers { record(firstArg()) }
        coEvery { mdList.update(any(), any()) } answers { record(firstArg()) }
        coEvery { mdList.updateScore(any()) } answers { saved = record(firstArg()).toTrackItem() }
        coEvery { mdList.unfollow(any()) } answers { record(firstArg()) }
    }

    @Test
    fun `a score picked in a dialog opened before a status change keeps that status`() = runTest {
        saved = original
        val opened = TrackAndService(original, trackerItem)

        updateTrackStatus.await(statusIndex = 1, trackAndService = opened)
        updateTrackScore.await(scoreIndex = 8, trackAndService = opened)

        assertEquals(listOf(2 to 0f, 2 to 8f), sent.map { it.status to it.score })
        assertEquals(2 to 8f, saved!!.status to saved!!.score)
    }

    @Test
    fun `a score picked while a status change is still sending waits for it`() = runTest {
        saved = original
        val opened = TrackAndService(original, trackerItem)
        val statusAnswer = CompletableDeferred<Unit>()
        coEvery { tracker.update(any(), any()) } coAnswers
            {
                val track = record(firstArg())
                if (sent.size == 1) statusAnswer.await()
                track
            }

        launch { updateTrackStatus.await(statusIndex = 1, trackAndService = opened) }
        launch { updateTrackScore.await(scoreIndex = 8, trackAndService = opened) }
        runCurrent()

        assertEquals(listOf(2 to 0f), sent.map { it.status to it.score })

        statusAnswer.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(2 to 0f, 2 to 8f), sent.map { it.status to it.score })
        assertEquals(2 to 8f, saved!!.status to saved!!.score)
    }

    @Test
    fun `a chapter set in a dialog opened before a score change keeps that score`() = runTest {
        saved = original
        val opened = TrackAndService(original, trackerItem)

        updateTrackScore.await(scoreIndex = 8, trackAndService = opened)
        updateTrackChapter.await(newChapterNumber = 5, trackAndService = opened)

        assertEquals(8f to 5f, sent.last().score to sent.last().lastChapterRead)
        assertEquals(8f to 5f, saved!!.score to saved!!.lastChapterRead)
    }

    @Test
    fun `a date set in a dialog opened before a status change keeps that status`() = runTest {
        saved = original
        val opened = TrackAndService(original, trackerItem)

        updateTrackStatus.await(statusIndex = 1, trackAndService = opened)
        updateTrackDate.await(
            TrackDateChange.EditTrackingDate(ReadingDate.Start, LocalDate.of(2026, 12, 1), opened),
        )

        assertEquals(2, sent.last().status)
        assertTrue(sent.last().startedReadingDate > 0L)
        assertEquals(2, saved!!.status)
    }

    @Test
    fun `an MDList score picked in a dialog opened before a status change keeps that status`() =
        runTest {
            saved = mdListOriginal
            val opened = TrackAndService(mdListOriginal, mdListItem)

            val onHold = indexOf(FollowStatus.ON_HOLD)

            updateTrackStatus.await(statusIndex = onHold, trackAndService = opened)
            updateTrackScore.await(scoreIndex = 8, trackAndService = opened)

            assertEquals(FollowStatus.ON_HOLD.int to 8f, sent.last().status to sent.last().score)
        }

    @Test
    fun `an MDList unfollow picked in a dialog opened before a score change keeps that score`() =
        runTest {
            saved = mdListOriginal
            val opened = TrackAndService(mdListOriginal, mdListItem)

            val unfollowed = indexOf(FollowStatus.UNFOLLOWED)

            updateTrackScore.await(scoreIndex = 8, trackAndService = opened)
            updateTrackStatus.await(statusIndex = unfollowed, trackAndService = opened)

            coVerify(exactly = 1) { mdList.unfollow(any()) }
            assertEquals(
                FollowStatus.UNFOLLOWED.int to 8f,
                sent.last().status to sent.last().score,
            )
        }

    @Test
    fun `an edit of a removed tracker sends and saves nothing`() = runTest {
        saved = null

        val result =
            updateTrackStatus.await(
                statusIndex = 1,
                trackAndService = TrackAndService(original, trackerItem),
            )

        assertEquals(TrackingUpdate.Success, result)
        assertEquals(emptyList<TrackItem>(), sent)
        coVerify(exactly = 0) { trackRepository.insertTrack(any()) }
    }

    @Test
    fun `an edit whose saved track can't be read sends nothing and returns an error`() = runTest {
        val failure = IllegalStateException("database closed")
        coEvery { trackRepository.getTrackByMangaIdAndTrackServiceId(any(), any()) } throws failure

        val result =
            updateTrackScore.await(
                scoreIndex = 8,
                trackAndService = TrackAndService(original, trackerItem),
            )

        assertTrue(result is TrackingUpdate.Error, "Expected an error, got $result")
        assertEquals(failure, (result as TrackingUpdate.Error).exception)
        assertEquals(emptyList<TrackItem>(), sent)
    }

    /** Notes what a tracker was sent and answers with the same track. */
    private fun record(track: Track): Track {
        sent += track.toTrackItem()
        return track
    }

    private fun indexOf(status: FollowStatus) = mdListItem.statusList.indexOf(status.int)

    private fun serviceItem(id: Int, isMdList: Boolean, statusList: List<Int>) =
        TrackServiceItem(
            id = id,
            nameRes = 0,
            logoRes = 0,
            logoColor = 0,
            statusList = statusList,
            supportsReadingDates = true,
            canRemoveFromService = false,
            isAutoAddTracker = false,
            isMdList = isMdList,
            status = { "" },
            displayScore = { "" },
            scoreList = (0..10).map(Int::toString),
            indexToScore = { index -> index.toFloat() },
        )

    private val trackerItem = serviceItem(TRACKER_ID, isMdList = false, listOf(1, 2, 3, 4, 5, 6))

    private val mdListItem =
        serviceItem(TrackManager.MDLIST, isMdList = true, FollowStatus.entries.map { it.int })

    private val original =
        TrackItem(
            id = 9L,
            mangaId = MANGA_ID,
            trackServiceId = TRACKER_ID,
            mediaId = 10L,
            libraryId = 11L,
            title = "Title",
            lastChapterRead = 3f,
            totalChapters = 20,
            score = 0f,
            status = 1,
            trackingUrl = "https://tracker.example/manga/10",
            startedReadingDate = 0L,
            finishedReadingDate = 0L,
        )

    private val mdListOriginal =
        original.copy(
            id = 12L,
            trackServiceId = TrackManager.MDLIST,
            libraryId = null,
            status = FollowStatus.READING.int,
            trackingUrl = "https://mangadex.org/title/00000000-0000-0000-0000-000000000001",
        )

    private companion object {
        const val MANGA_ID = 1L
        const val TRACKER_ID = 3
    }
}
