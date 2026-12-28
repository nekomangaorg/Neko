package eu.kanade.tachiyomi.data.library

import com.skydoves.sandwich.ApiResponse
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.network.services.MangaDexAuthorizedUserService
import eu.kanade.tachiyomi.network.services.NetworkServices
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.TrackRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class LibraryUpdateJobReadingStatusTest {

    private val authService = mockk<MangaDexAuthorizedUserService>()

    /** The statuses the update stores, in order. */
    private val storedStatuses = mutableListOf<Int>()

    private val track =
        Track.create(TrackManager.MDLIST).apply {
            manga_id = 1L
            status = FollowStatus.READING.int
        }

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(
            mockk<NetworkServices> {
                every { authService } returns this@LibraryUpdateJobReadingStatusTest.authService
            },
        )
        Injekt.addSingleton(StatusHandler())
        Injekt.addSingleton(
            mockk<PreferencesHelper> {
                every { downloadNewChapters().get() } returns false
                every { deleteRemovedChapters().get() } returns 0
            },
        )
        Injekt.addSingleton(mockk<MangaDexLoginHelper> { every { isLoggedIn() } returns true })
        Injekt.addSingleton(
            mockk<TrackManager> { every { mdList.id } returns TrackManager.MDLIST },
        )
        Injekt.addSingleton(
            mockk<TrackRepository> {
                coEvery { getTracksForMangaByIds(listOf(1L)) } returns listOf(track)
                coEvery { insertTracks(any()) } answers
                    {
                        storedStatuses += firstArg<List<Track>>().map { it.status }
                    }
            },
        )
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `a status changed on MangaDex is stored`() = runTest {
        coEvery { authService.readingStatusAllManga(any()) } returns
            ApiResponse.Success(
                MdUtil.jsonParser.decodeFromString(
                    """{"result":"ok","statuses":{"id-1":"dropped"}}""",
                ),
            )

        updateReadingStatus()

        assertEquals(listOf(FollowStatus.DROPPED.int), storedStatuses)
    }

    @Test
    fun `a failed status request does not change the stored status`() = runTest {
        coEvery { authService.readingStatusAllManga(any()) } returns
            ApiResponse.Failure.Exception(IOException("timeout"))

        updateReadingStatus()

        assertEquals(emptyList<Int>(), storedStatuses)
    }

    private suspend fun updateReadingStatus() {
        val manga =
            LibraryManga().apply {
                id = 1L
                url = "/title/id-1"
                title = "Title"
            }
        LibraryUpdateJob(mockk(relaxed = true), mockk(relaxed = true))
            .updateReadingStatus(listOf(manga))
    }
}
