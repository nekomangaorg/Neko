package eu.kanade.tachiyomi.source.online.handlers

import android.util.Log
import com.skydoves.sandwich.ApiResponse
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.network.services.MangaDexAuthorizedUserService
import eu.kanade.tachiyomi.network.services.NetworkServices
import eu.kanade.tachiyomi.source.online.models.dto.ReadingStatusDto
import eu.kanade.tachiyomi.source.online.models.dto.ResultDto
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.testing.InjektResetExtension
import retrofit2.Response
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class FollowsHandlerTest {

    private val authService = mockk<MangaDexAuthorizedUserService>()
    private val errors = mutableListOf<String>()

    @BeforeEach
    fun setup() {
        Timber.plant(
            object : Timber.Tree() {
                override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                    if (priority == Log.ERROR) errors += message
                }
            },
        )
        Injekt.addSingleton(
            mockk<NetworkServices> {
                every { authService } returns this@FollowsHandlerTest.authService
            },
        )
        coEvery { authService.updateReadingStatusForManga(MANGA_ID, any()) } returns ok()
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
    }

    @Test
    fun `a failed follow does not send the status while the title is not followed`() = runTest {
        coEvery { authService.followManga(MANGA_ID) } returns
            ApiResponse.Failure.Exception(IOException("connection reset"))
        coEvery { authService.userFollowsManga(MANGA_ID) } returns httpError(404)

        assertFalse(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.READING))
        coVerify(exactly = 0) { authService.updateReadingStatusForManga(any(), any()) }
    }

    @Test
    fun `a failed unfollow does not send the status while the title is still followed`() = runTest {
        coEvery { authService.unfollowManga(MANGA_ID) } returns httpError(500)
        coEvery { authService.userFollowsManga(MANGA_ID) } returns ok()

        assertFalse(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.DROPPED))
        coVerify(exactly = 0) { authService.updateReadingStatusForManga(any(), any()) }
    }

    @Test
    fun `a failed follow returns false when MangaDex cannot say whether the title is followed`() =
        runTest {
            coEvery { authService.followManga(MANGA_ID) } returns httpError(503)
            coEvery { authService.userFollowsManga(MANGA_ID) } returns
                ApiResponse.Failure.Exception(IOException("connection reset"))

            assertFalse(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.READING))
            coVerify(exactly = 0) { authService.updateReadingStatusForManga(any(), any()) }
        }

    @Test
    fun `a failed unfollow does not send the status when the follow check fails`() = runTest {
        coEvery { authService.unfollowManga(MANGA_ID) } returns httpError(500)
        coEvery { authService.userFollowsManga(MANGA_ID) } returns httpError(500)

        assertFalse(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.DROPPED))
        coVerify(exactly = 0) { authService.updateReadingStatusForManga(any(), any()) }
    }

    @Test
    fun `an unfollow answered with 404 sends the status when the title is not followed`() =
        runTest {
            coEvery { authService.unfollowManga(MANGA_ID) } returns httpError(404)
            coEvery { authService.userFollowsManga(MANGA_ID) } returns httpError(404)

            assertTrue(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.DROPPED))
            coVerify {
                authService.updateReadingStatusForManga(MANGA_ID, ReadingStatusDto("dropped"))
            }
        }

    @Test
    fun `a failed follow sends the status when the title is already followed`() = runTest {
        coEvery { authService.followManga(MANGA_ID) } returns httpError(500)
        coEvery { authService.userFollowsManga(MANGA_ID) } returns ok()

        assertTrue(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.READING))
        coVerify { authService.updateReadingStatusForManga(MANGA_ID, ReadingStatusDto("reading")) }
    }

    @Test
    fun `a follow that succeeds sends the status without checking the follow list`() = runTest {
        coEvery { authService.followManga(MANGA_ID) } returns ok()

        assertTrue(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.READING))
        coVerify { authService.updateReadingStatusForManga(MANGA_ID, ReadingStatusDto("reading")) }
        coVerify(exactly = 0) { authService.userFollowsManga(any()) }
    }

    @Test
    fun `a failed status update returns false`() = runTest {
        coEvery { authService.followManga(MANGA_ID) } returns ok()
        coEvery { authService.updateReadingStatusForManga(MANGA_ID, any()) } returns httpError(500)

        assertFalse(FollowsHandler().updateFollowStatus(MANGA_ID, FollowStatus.READING))
    }

    @Test
    fun `removing a score answered with 404 counts as removed`() = runTest {
        coEvery { authService.removeRating(MANGA_ID) } returns httpError(404)

        assertTrue(FollowsHandler().updateRating(track(score = 0f)))
        assertTrue(errors.isEmpty(), "Expected no error log, got $errors")
    }

    @Test
    fun `a failed score removal returns false`() = runTest {
        coEvery { authService.removeRating(MANGA_ID) } returns httpError(500)

        assertFalse(FollowsHandler().updateRating(track(score = 0f)))
    }

    @Test
    fun `a removed score returns true`() = runTest {
        coEvery { authService.removeRating(MANGA_ID) } returns ok()

        assertTrue(FollowsHandler().updateRating(track(score = 0f)))
    }

    @Test
    fun `a score answered with 404 returns false`() = runTest {
        coEvery { authService.updateRating(MANGA_ID, any()) } returns httpError(404)

        assertFalse(FollowsHandler().updateRating(track(score = 7f)))
    }

    @Test
    fun `a refused score is logged`() = runTest {
        coEvery { authService.updateRating(MANGA_ID, any()) } returns httpError(500)

        assertFalse(FollowsHandler().updateRating(track(score = 7f)))
        assertTrue(
            errors.any { MANGA_ID in it },
            "Expected an error log for $MANGA_ID, got $errors",
        )
    }

    private fun track(score: Float) =
        Track.create(TrackManager.MDLIST).apply {
            tracking_url = "https://mangadex.org/title/$MANGA_ID"
            this.score = score
        }

    private fun ok(): ApiResponse<ResultDto> = ApiResponse.Success(ResultDto("ok"))

    private fun httpError(code: Int): ApiResponse<ResultDto> =
        ApiResponse.Failure.Error(
            Response.error<ResultDto>(
                code,
                """{"result":"error"}""".toResponseBody("application/json".toMediaType()),
            ),
        )

    private companion object {
        const val MANGA_ID = "00000000-0000-4000-8000-000000000001"
    }
}
