package eu.kanade.tachiyomi.ui.setting

import com.skydoves.sandwich.ApiResponse
import eu.kanade.tachiyomi.network.services.MangaDexAuthorizedUserService
import eu.kanade.tachiyomi.network.services.NetworkServices
import eu.kanade.tachiyomi.source.online.handlers.FollowsHandler
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.nekomanga.R
import org.nekomanga.presentation.components.UiText
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class DebugSettingsViewModelTest {

    private val authService = mockk<MangaDexAuthorizedUserService>()
    private val followsHandler =
        mockk<FollowsHandler> { coEvery { updateFollowStatus(any(), any()) } returns true }

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(
            mockk<NetworkServices> {
                every { authService } returns this@DebugSettingsViewModelTest.authService
            },
        )
        Injekt.addSingleton(StatusHandler())
        Injekt.addSingleton(followsHandler)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `removing the statuses unfollows each title that has one`() = runTest {
        coEvery { authService.readingStatusAllManga(any()) } returns
            ApiResponse.Success(
                MdUtil.jsonParser.decodeFromString(
                    """{"result":"ok","statuses":{"a":"reading","b":null,"c":"dropped"}}""",
                ),
            )

        assertEquals(
            listOf(
                UiText.StringResource(R.string.started),
                UiText.StringResource(R.string.complete),
            ),
            toastsOfRemovingStatuses(),
        )
        coVerify(exactly = 1) { followsHandler.updateFollowStatus("a", FollowStatus.UNFOLLOWED) }
        coVerify(exactly = 1) { followsHandler.updateFollowStatus("c", FollowStatus.UNFOLLOWED) }
        confirmVerified(followsHandler)
    }

    @Test
    fun `removing the statuses shows the error when MangaDex does not send them`() = runTest {
        coEvery { authService.readingStatusAllManga(any()) } returns
            ApiResponse.Failure.Exception(IOException("timeout"))

        assertEquals(
            listOf(
                UiText.StringResource(R.string.started),
                UiText.String("Unknown Error: 'timeout'"),
            ),
            toastsOfRemovingStatuses(),
        )
    }

    private suspend fun TestScope.toastsOfRemovingStatuses(): List<UiText> {
        val viewModel = DebugSettingsViewModel()
        val toasts =
            async(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.toastEvent.take(2).toList()
            }
        viewModel.removeAllMangaWithStatusOnMangaDex()
        return toasts.await()
    }
}
