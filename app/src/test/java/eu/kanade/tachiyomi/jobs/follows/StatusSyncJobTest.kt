package eu.kanade.tachiyomi.jobs.follows

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.mdlist.MdList
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.network.services.MangaDexAuthorizedUserService
import eu.kanade.tachiyomi.network.services.NetworkServices
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.FollowsHandler
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notificationManager
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.tryToSetForeground
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.SourceManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/** Runs the job with the input its start functions queue, through a real FollowsSyncProcessor. */
@ExtendWith(InjektResetExtension::class)
class StatusSyncJobTest {

    @JvmField
    @RegisterExtension
    val mainDispatcherExtension = MainDispatcherExtension(UnconfinedTestDispatcher())

    private val context: Context = mockk(relaxed = true)
    private val workManager: WorkManager = mockk()
    private val queuedRequest = slot<OneTimeWorkRequest>()
    private val gate = LibraryRepairGate(context, showToast = {})
    private val mangaDexSettings: PendingIntent = mockk()

    private val mangaRepository: MangaRepository = mockk {
        coEvery { getMangaByIds(any()) } returns emptyList()
        coEvery { getLibraryList() } returns emptyList()
        coEvery { getMangaByUrls(any()) } returns emptyList()
    }
    private val mangaDex: MangaDex = mockk {
        every { id } returns 1L
        coEvery { fetchAllFollows() } returns Ok(emptyList())
    }
    private val loginHelper: MangaDexLoginHelper = mockk { every { isLoggedIn() } returns true }

    private var storedPushIds = ""
    private val followsPushIds: Preference<String> = mockk {
        every { get() } answers { storedPushIds }
        every { set(any()) } answers { storedPushIds = firstArg() }
        every { delete() } answers { storedPushIds = "" }
    }

    @BeforeEach
    fun setup() {
        Injekt.addSingleton(gate)
        Injekt.addSingleton(FollowsSyncProcessor())
        Injekt.addSingleton(loginHelper)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(
            mockk<SourceManager> { every { mangaDex } returns this@StatusSyncJobTest.mangaDex },
        )
        Injekt.addSingleton(
            mockk<CategoryRepository> { coEvery { getCategories() } returns emptyList() },
        )
        Injekt.addSingleton(
            mockk<MangaDexPreferences> {
                every { mangaDexPullToLibraryIndices().get() } returns
                    setOf(FollowStatus.READING.int.toString())
                every { followsPushIds() } returns this@StatusSyncJobTest.followsPushIds
                every { readingSync().get() } returns false
            },
        )
        Injekt.addSingleton(
            mockk<LibraryPreferences> { every { defaultCategory().get() } returns 0 },
        )

        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        every { workManager.enqueueUniqueWork(any(), any(), capture(queuedRequest)) } returns
            mockk()

        mockkObject(NotificationReceiver.Companion)
        every { NotificationReceiver.cancelFollowSyncPendingIntent(any()) } returns mockk()
        mockkObject(NotificationHandler)
        every { NotificationHandler.openMangaDexSettingsPendingActivity(any()) } returns
            mangaDexSettings
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        coEvery { any<CoroutineWorker>().tryToSetForeground() } just runs
        every { any<Context>().notificationBuilder(any(), any()) } returns
            mockk<NotificationCompat.Builder>(relaxed = true)
        every { any<Context>().notificationManager } returns mockk(relaxed = true)
        every { any<Context>().toast(any<String>(), any()) } just runs

        // The test clock skips the three seconds the job waits before it clears its notifications
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns StandardTestDispatcher()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `selecting only manga id 1 pushes that manga and does not pull follows`() = runTest {
        StatusSyncJob.startSelectedNow(workManager, listOf(1L))

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))

        coVerify(exactly = 1) { mangaRepository.getMangaByIds(listOf(1L)) }
        coVerify(exactly = 0) { mangaDex.fetchAllFollows() }
    }

    @Test
    fun `selected manga are pushed by id and the rest of the library is not`() = runTest {
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))

        coVerify(exactly = 1) { mangaRepository.getMangaByIds(listOf(5L, 7L)) }
        coVerify(exactly = 0) { mangaRepository.getLibraryList() }
        coVerify(exactly = 0) { mangaDex.fetchAllFollows() }
    }

    @Test
    fun `pull from settings pulls follows and pushes nothing`() = runTest {
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))

        coVerify(exactly = 1) { mangaDex.fetchAllFollows() }
        coVerify(exactly = 0) { mangaRepository.getMangaByIds(any()) }
        coVerify(exactly = 0) { mangaRepository.getLibraryList() }
    }

    @Test
    fun `push from settings pushes the whole library`() = runTest {
        StatusSyncJob.startNow(context, StatusSyncJob.entireLibraryToDex)

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))

        coVerify(exactly = 1) { mangaRepository.getLibraryList() }
        coVerify(exactly = 0) { mangaRepository.getMangaByIds(any()) }
        coVerify(exactly = 0) { mangaDex.fetchAllFollows() }
    }

    @Test
    fun `ids queued as the sync type by the previous version are still pushed`() = runTest {
        val queuedByOldVersion = Data.Builder().putString("sync_type", "5, 7").build()

        assertEquals(Result.success(), runJob(queuedByOldVersion))

        coVerify(exactly = 1) { mangaRepository.getMangaByIds(listOf(5L, 7L)) }
        coVerify(exactly = 0) { mangaRepository.getLibraryList() }
        coVerify(exactly = 0) { mangaDex.fetchAllFollows() }
    }

    @Test
    fun `an empty selection queues nothing and keeps the ids of a queued push`() {
        storedPushIds = "5,7"

        StatusSyncJob.startSelectedNow(workManager, emptyList())

        verify(exactly = 0) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
        assertEquals("5,7", storedPushIds)
    }

    @Test
    fun `a selected push with no stored ids pushes nothing and shows no notification`() = runTest {
        val noStoredIds = Data.Builder().putBoolean("selected_manga", true).build()

        assertEquals(Result.success(), runJob(noStoredIds))

        coVerify(exactly = 0) { mangaRepository.getMangaByIds(any()) }
        coVerify(exactly = 0) { mangaRepository.getLibraryList() }
        coVerify(exactly = 0) { any<CoroutineWorker>().tryToSetForeground() }
    }

    @Test
    fun `a job with no input pushes and pulls nothing`() = runTest {
        assertEquals(Result.success(), runJob(Data.EMPTY))

        coVerify(exactly = 0) { mangaRepository.getMangaByIds(any()) }
        coVerify(exactly = 0) { mangaRepository.getLibraryList() }
        coVerify(exactly = 0) { mangaDex.fetchAllFollows() }
    }

    @Test
    fun `a selection too big for the job input is queued and every id is pushed`() = runTest {
        val selection = (10_000_000L until 10_002_500L).toList()
        val pushed = mutableListOf<List<Long>>()
        coEvery { mangaRepository.getMangaByIds(capture(pushed)) } returns emptyList()

        StatusSyncJob.startSelectedNow(workManager, selection)

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals(selection, pushed.flatten())
    }

    @Test
    fun `the stored ids are removed when the push finishes`() = runTest {
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))

        assertEquals("", storedPushIds)
    }

    @Test
    fun `a push stopped part way still has its ids when WorkManager runs it again`() = runTest {
        var pushes = 0
        val pushStarted = CompletableDeferred<Unit>()
        coEvery { mangaRepository.getMangaByIds(listOf(5L, 7L)) } coAnswers
            {
                pushes++
                if (pushes == 1) {
                    pushStarted.complete(Unit)
                    awaitCancellation()
                }
                emptyList()
            }
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))
        val input = queuedRequest.captured.workSpec.input

        val stopped = launch { runJob(input) }
        pushStarted.await()
        stopped.cancelAndJoin()

        assertEquals(Result.success(), runJob(input))
        assertEquals(2, pushes)
    }

    @Test
    fun `a selection made while a push waits is added to it`() = runTest {
        storedPushIds = "1,2,3"
        val pushed = mutableListOf<List<Long>>()
        coEvery { mangaRepository.getMangaByIds(capture(pushed)) } returns emptyList()

        StatusSyncJob.startSelectedNow(workManager, listOf(3L, 5L))

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals(listOf(1L, 2L, 3L, 5L), pushed.flatten())
    }

    @Test
    fun `a selection made during a push is left for the push queued after it`() = runTest {
        val pushed = mutableListOf<List<Long>>()
        coEvery { mangaRepository.getMangaByIds(capture(pushed)) } answers
            {
                if (pushed.size == 1) StatusSyncJob.startSelectedNow(workManager, listOf(9L))
                emptyList()
            }
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals("9", storedPushIds)

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals(listOf(listOf(5L, 7L), listOf(9L)), pushed)
        assertEquals("", storedPushIds)
    }

    @Test
    fun `a selected push waits for a running sync and a sync from settings does not`() {
        val policies = mutableListOf<ExistingWorkPolicy>()
        every {
            workManager.enqueueUniqueWork(any(), capture(policies), any<OneTimeWorkRequest>())
        } returns mockk()

        StatusSyncJob.startSelectedNow(workManager, listOf(5L))
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        assertEquals(
            listOf(ExistingWorkPolicy.APPEND_OR_REPLACE, ExistingWorkPolicy.KEEP),
            policies,
        )
    }

    @Test
    fun `a pull from settings leaves the stored ids to the push queued after it`() = runTest {
        storedPushIds = "1,2,3"

        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        assertEquals(Result.success(), runJob(queuedRequest.captured.workSpec.input))
        coVerify(exactly = 1) { mangaDex.fetchAllFollows() }
        coVerify(exactly = 0) { mangaRepository.getMangaByIds(any()) }
        assertEquals("1,2,3", storedPushIds)
    }

    @Test
    fun `a pull that cannot fetch the follows shows the reason and does not say it is complete`() =
        runTest {
            val screen = recordScreen()
            coEvery { mangaDex.fetchAllFollows() } returns
                Err(ResultError.HttpError(503, "Http error code: 503"))
            StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

            runJob(queuedRequest.captured.workSpec.input)

            val error = failedSync("Http error code: 503")
            assertEquals(listOf(error), screen.posted)
            assertEquals(listOf(error), screen.notifications.values.toList())
            assertEquals(listOf("Syncing follows failed"), screen.toasts)
        }

    @Test
    fun `a push queued behind a failed pull still runs and leaves the error of the pull up`() =
        runTest {
            val screen = recordScreen()
            coEvery { mangaDex.fetchAllFollows() } returns Err(ResultError.Generic("timeout"))
            StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)
            val pull = queuedRequest.captured.workSpec.input
            StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))
            val push = queuedRequest.captured.workSpec.input

            // WorkManager fails the work queued behind a job that fails
            assertEquals(Result.success(), runJob(pull))
            assertEquals(Result.success(), runJob(push))

            coVerify(exactly = 1) { mangaRepository.getMangaByIds(listOf(5L, 7L)) }
            assertEquals(
                listOf(failedSync("timeout")),
                screen.notifications.values.toList(),
            )
        }

    @Test
    fun `a pull that works removes the error of the pull before it`() = runTest {
        val screen = recordScreen()
        coEvery { mangaDex.fetchAllFollows() } returnsMany
            listOf(Err(ResultError.Generic("timeout")), Ok(emptyList()))
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)
        val pull = queuedRequest.captured.workSpec.input

        runJob(pull)
        assertEquals(1, screen.notifications.size)
        runJob(pull)

        assertEquals(emptyMap<Int, Posted>(), screen.notifications)
        assertEquals("Syncing follows complete", screen.posted.last().title)
        assertEquals("Pulled 0 new manga from MangaDex", screen.toasts.last())
    }

    @Test
    fun `a pull that throws shows the reason`() = runTest {
        val screen = recordScreen()
        coEvery { mangaRepository.getMangaByUrls(any()) } throws IllegalStateException("disk full")
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        assertEquals(Result.failure(), runJob(queuedRequest.captured.workSpec.input))

        assertEquals(listOf(failedSync("disk full")), screen.notifications.values.toList())
        assertEquals(listOf("Syncing follows failed"), screen.toasts)
    }

    @Test
    fun `a push that throws shows the reason`() = runTest {
        val screen = recordScreen()
        coEvery { mangaRepository.getLibraryList() } throws IllegalStateException("disk full")
        StatusSyncJob.startNow(context, StatusSyncJob.entireLibraryToDex)

        assertEquals(Result.failure(), runJob(queuedRequest.captured.workSpec.input))

        assertEquals(listOf(failedSync("disk full")), screen.notifications.values.toList())
        assertEquals(listOf("Syncing follows failed"), screen.toasts)
    }

    @Test
    fun `a push that works removes the error of the push before it and leaves the one of a pull`() =
        runTest {
            val screen = recordScreen()
            coEvery { mangaDex.fetchAllFollows() } returns Err(ResultError.Generic("timeout"))
            coEvery { mangaRepository.getLibraryList() } throws
                IllegalStateException("disk full") andThen
                emptyList()
            StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)
            val pull = queuedRequest.captured.workSpec.input
            StatusSyncJob.startNow(context, StatusSyncJob.entireLibraryToDex)
            val push = queuedRequest.captured.workSpec.input

            runJob(pull)
            runJob(push)
            assertEquals(
                setOf(failedSync("timeout"), failedSync("disk full")),
                screen.notifications.values.toSet(),
            )
            runJob(push)

            assertEquals(listOf(failedSync("timeout")), screen.notifications.values.toList())
        }

    @Test
    fun `quick titles give two progress updates a second with the newest title`() = runTest {
        val screen = recordScreen()
        selectForPush(List(20) { "title $it" to 70.milliseconds })

        runJob(queuedRequest.captured.workSpec.input)

        assertEquals(
            listOf(
                0L to progress("title 0", "0/20"),
                500L to progress("title 7", "7/20"),
                1000L to progress("title 14", "14/20"),
                1400L to complete("Syncing Manga to Follows List complete"),
            ),
            screen.timeline,
        )
    }

    @Test
    fun `a slow title shows within half a second when quick titles came before it`() = runTest {
        val screen = recordScreen()
        selectForPush(
            listOf(
                "quick" to 10.milliseconds,
                "quick too" to 10.milliseconds,
                "slow" to 8.seconds,
            ),
        )

        runJob(queuedRequest.captured.workSpec.input)

        assertEquals(
            listOf(
                0L to progress("quick", "0/3"),
                500L to progress("slow", "2/3"),
                8020L to complete("Syncing Manga to Follows List complete"),
            ),
            screen.timeline,
        )
    }

    @Test
    fun `a push that completes while an update is being posted ends with its message`() = runTest {
        val screen = recordScreen()
        selectForPush(listOf("A title" to 10.milliseconds))
        screen.whilePosting = { advanceTimeBy(1.seconds) }

        runJob(queuedRequest.captured.workSpec.input)

        assertEquals(
            listOf("A title", "Syncing Manga to Follows List complete"),
            screen.posted.map { it.title },
        )
    }

    @Test
    fun `a push that stops while an update is being posted leaves no notification`() = runTest {
        val screen = recordScreen()
        selectForPush(listOf("A title" to 8.seconds))
        val push =
            launch(start = CoroutineStart.LAZY) { runJob(queuedRequest.captured.workSpec.input) }
        screen.whilePosting = {
            push.cancel()
            runCurrent()
        }

        push.join()

        assertEquals(listOf("A title"), screen.posted.map { it.title })
        assertEquals(emptyMap<Int, Posted>(), screen.notifications)
    }

    @Test
    fun `a finished pull shows only that it is complete, for three seconds`() = runTest {
        val screen = recordScreen(foreground = true)
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        val job = launch { runJob(queuedRequest.captured.workSpec.input) }
        advanceTimeBy(2.9.seconds)

        assertEquals(
            mapOf(Notifications.Id.Status.Progress to complete("Syncing follows complete")),
            screen.notifications,
        )
        // WorkManager removes the notification when the job ends
        assertTrue(job.isActive)
    }

    @Test
    fun `the library update a pull starts does not bring its progress notification back`() =
        runTest {
            val screen = recordScreen(foreground = true)
            StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

            launch { runJob(queuedRequest.captured.workSpec.input) }
            advanceTimeBy(1.seconds)
            screen.startAnotherForegroundJob()

            assertEquals(
                mapOf(Notifications.Id.Status.Progress to complete("Syncing follows complete")),
                screen.notifications,
            )
        }

    @Test
    fun `a finished push shows only that it is complete, for three seconds`() = runTest {
        val screen = recordScreen(foreground = true)
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        val job = launch { runJob(queuedRequest.captured.workSpec.input) }
        advanceTimeBy(2.9.seconds)

        assertEquals(
            mapOf(
                Notifications.Id.Status.Progress to
                    complete("Syncing Manga to Follows List complete"),
            ),
            screen.notifications,
        )
        assertTrue(job.isActive)
    }

    @Test
    fun `a failed pull ends at once, and its progress notification with it`() = runTest {
        coEvery { mangaDex.fetchAllFollows() } returns Err(ResultError.Generic("timeout"))
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        runJob(queuedRequest.captured.workSpec.input)

        assertEquals(0L, currentTime)
    }

    @Test
    fun `a stopped sync removes its progress notification at once`() = runTest {
        val screen = recordScreen()
        val adding = CompletableDeferred<Unit>()
        coEvery { mangaDex.fetchAllFollows() } returns Ok(listOf(follow("A title")))
        coEvery { mangaRepository.insertManga(any()) } coAnswers
            {
                adding.complete(Unit)
                awaitCancellation()
            }
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        val stopped = launch { runJob(queuedRequest.captured.workSpec.input) }
        adding.await()
        assertEquals(
            mapOf(Notifications.Id.Status.Progress to progress("A title", "0/1")),
            screen.notifications,
        )
        stopped.cancelAndJoin()

        assertEquals(emptyMap<Int, Posted>(), screen.notifications)
        assertEquals(0L, currentTime)
    }

    @Test
    fun `a sync while logged out says so until a tap or the next sync`() = runTest {
        val screen = recordScreen()
        every { loginHelper.isLoggedIn() } returnsMany listOf(false, true)
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)
        val pull = queuedRequest.captured.workSpec.input

        runJob(pull)
        assertEquals(
            mapOf(
                Notifications.Id.Status.LoggedOut to
                    Posted(
                        "Not logged into MangaDex cannot sync",
                        opens = mangaDexSettings,
                        autoCancel = true,
                    ),
            ),
            screen.notifications,
        )
        // The only sign when the user has turned the notifications off
        assertEquals(listOf("Not logged into MangaDex cannot sync"), screen.toasts)
        runJob(pull)

        assertEquals(emptyMap<Int, Posted>(), screen.notifications)
    }

    @Test
    fun `a pull stopped while it fetches the follows shows no error`() = runTest {
        val screen = recordScreen()
        val fetching = CompletableDeferred<Unit>()
        val service =
            mockk<MangaDexAuthorizedUserService> {
                coEvery { readingStatusAllManga(any()) } coAnswers { awaitCancellation() }
                coEvery { userFollowList(any()) } coAnswers
                    {
                        fetching.complete(Unit)
                        awaitCancellation()
                    }
            }
        Injekt.addSingleton(mockk<NetworkServices> { every { authService } returns service })
        Injekt.addSingleton(StatusHandler())
        // The real handler, because it must not turn a cancelled request into an error
        coEvery { mangaDex.fetchAllFollows() } coAnswers { FollowsHandler().fetchAllFollows() }
        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        val stopped = launch { runJob(queuedRequest.captured.workSpec.input) }
        fetching.await()
        stopped.cancelAndJoin()

        assertEquals(emptyList<Posted>(), screen.posted)
        assertEquals(emptyList<String>(), screen.toasts)
    }

    @Test
    fun `a push that fails drops the stored ids`() = runTest {
        coEvery { mangaRepository.getMangaByIds(any()) } throws IllegalStateException("closed")
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals(Result.failure(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals("", storedPushIds)
    }

    @Test
    fun `a selection made before a failed push ends is dropped with it`() = runTest {
        coEvery { mangaRepository.getMangaByIds(any()) } throws IllegalStateException("closed")
        val notificationManager: NotificationManager = mockk(relaxed = true)
        every { any<Context>().notificationManager } returns notificationManager
        // The job's last call, made while WorkManager still has it running, so the push this
        // selection queues waits behind the failed one
        every { notificationManager.cancel(Notifications.Id.Status.LoggedOut) } answers
            {
                StatusSyncJob.startSelectedNow(workManager, listOf(9L))
            }
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals(Result.failure(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals("", storedPushIds)
    }

    @Test
    fun `a push that throws CancellationException without being stopped drops the stored ids`() =
        runTest {
            coEvery { mangaRepository.getMangaByIds(any()) } throws CancellationException("timeout")
            StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

            assertEquals(Result.failure(), runJob(queuedRequest.captured.workSpec.input))
            assertEquals("", storedPushIds)
        }

    @Test
    fun `a push that throws CancellationException without being stopped shows an error`() =
        runTest {
            val screen = recordScreen()
            coEvery { mangaRepository.getMangaByIds(any()) } throws CancellationException("timeout")
            StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

            runJob(queuedRequest.captured.workSpec.input)

            assertEquals(listOf(failedSync("timeout")), screen.notifications.values.toList())
        }

    @Test
    fun `a push that fails after WorkManager stopped it keeps its ids`() = runTest {
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))
        val job = newJob(queuedRequest.captured.workSpec.input)
        coEvery { mangaRepository.getMangaByIds(any()) } answers
            {
                job.stop(WorkInfo.STOP_REASON_PREEMPT)
                throw IOException("Canceled")
            }

        job.doWork()

        assertEquals("5,7", storedPushIds)
    }

    @Test
    fun `a push while logged out drops the stored ids`() = runTest {
        every { loginHelper.isLoggedIn() } returns false
        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals(Result.failure(), runJob(queuedRequest.captured.workSpec.input))
        assertEquals("", storedPushIds)
    }

    @Test
    fun `cancelling the sync from its notification drops the stored ids`() {
        every { workManager.cancelUniqueWork(any()) } returns mockk()
        storedPushIds = "5,7"

        StatusSyncJob.stop(context)

        verify(exactly = 1) { workManager.cancelUniqueWork(StatusSyncJob.TAG) }
        assertEquals("", storedPushIds)
    }

    @Test
    fun `given the repair runs when doWork then it returns retry`() = runTest {
        gate.tryAcquire()
        val input = Data.Builder().putString("sync_type", StatusSyncJob.followsFromDex).build()

        val result = runCatching { runJob(input) }.getOrNull()

        assertEquals(Result.retry(), result)
        coVerify(exactly = 0) { mangaDex.fetchAllFollows() }
    }

    @Test
    fun `given the repair runs when startNow then nothing is enqueued`() {
        gate.tryAcquire()

        StatusSyncJob.startNow(context, StatusSyncJob.followsFromDex)

        verify(exactly = 0) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    @Test
    fun `given the repair runs when startSelectedNow then it stores no ids and enqueues nothing`() {
        gate.tryAcquire()

        StatusSyncJob.startSelectedNow(workManager, listOf(5L, 7L))

        assertEquals("", storedPushIds)
        verify(exactly = 0) {
            workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>())
        }
    }

    private fun follow(title: String) =
        SourceManga(
            currentThumbnail = "",
            url = "/title/6b1eb93e-473a-4ab3-9922-1a66d2a29a4a",
            title = title,
            displayTextRes = FollowStatus.READING.stringRes,
        )

    /** Queues a push of these titles. MangaDex takes the given time to refuse each of them. */
    private fun selectForPush(titles: List<Pair<String, Duration>>) {
        val manga = titles.mapIndexed { index, (title, _) ->
            Manga.create("/title/$index", title, 1L).apply { id = index.toLong() }
        }
        coEvery { mangaRepository.getMangaByIds(any()) } returns manga
        Injekt.addSingleton(
            mockk<TrackRepository> {
                coEvery { getTracksForMangaByIds(any()) } returns emptyList()
                coEvery { insertTrack(any()) } returns 1L
            },
        )
        val mdListService =
            mockk<MdList> { every { createInitialTracker(any()) } answers { callOriginal() } }
        Injekt.addSingleton(mockk<TrackManager> { every { mdList } returns mdListService })
        Injekt.addSingleton(
            mockk<FollowsHandler> {
                coEvery { updateFollowStatus(any(), any()) } coAnswers
                    {
                        delay(titles[firstArg<String>().toInt()].second)
                        false
                    }
            },
        )
        StatusSyncJob.startSelectedNow(workManager, manga.mapNotNull { it.id })
    }

    private suspend fun runJob(input: Data): Result = newJob(input).doWork()

    private fun newJob(input: Data): StatusSyncJob {
        val params = mockk<WorkerParameters>(relaxed = true) { every { inputData } returns input }
        return StatusSyncJob(context, params)
    }

    private data class Posted(
        val title: String = "",
        val text: String = "",
        val hasAction: Boolean = false,
        val progress: String = "",
        val opens: PendingIntent? = null,
        val autoCancel: Boolean = false,
    )

    private fun progress(title: String, progress: String = "") =
        Posted(title, hasAction = true, progress = progress, autoCancel = true)

    /**
     * Has no Cancel action, which would stop the pushes queued behind the sync. The full bar gets
     * it past the limit that Android has for quick updates.
     */
    private fun complete(title: String) = Posted(title, progress = "1/1")

    /** Has no Cancel action, which would stop a later sync. A sync starts in the settings. */
    private fun failedSync(reason: String) =
        Posted(
            title = "Syncing follows failed",
            text = reason,
            hasAction = false,
            opens = mangaDexSettings,
            autoCancel = true,
        )

    /** What the user sees. [notifications] holds the ones that are still up, by id. */
    private class Screen {
        /** Every notification the job posted, with its virtual time */
        val timeline = mutableListOf<Pair<Long, Posted>>()
        val posted
            get() = timeline.map { it.second }

        val notifications = mutableMapOf<Int, Posted>()
        val toasts = mutableListOf<String>()

        /** Runs once, while the job posts its next notification */
        var whilePosting: (() -> Unit)? = null

        /** The one WorkManager keeps for the job while it runs in the foreground */
        var foreground: Posted? = null

        /** WorkManager then posts the notification it keeps for the first job again */
        fun startAnotherForegroundJob() {
            foreground?.let { notifications[Notifications.Id.Status.Progress] = it }
        }
    }

    /**
     * With [foreground] the job runs in the foreground, and Android does not let the app remove its
     * progress notification.
     */
    private fun TestScope.recordScreen(foreground: Boolean = false): Screen {
        val screen = Screen()
        val built = IdentityHashMap<Notification, Posted>()
        every { any<Context>().notificationBuilder(any(), any()) } answers
            {
                val builder = recordingBuilder(built)
                lastArg<(NotificationCompat.Builder.() -> Unit)?>()?.invoke(builder)
                builder
            }
        val notificationManager =
            mockk<NotificationManager> {
                every { notify(any<Int>(), any()) } answers
                    {
                        screen.whilePosting.also { screen.whilePosting = null }?.invoke()
                        val posted = built.getValue(secondArg())
                        screen.timeline += currentTime to posted
                        screen.notifications[firstArg()] = posted
                    }
                every { cancel(any<Int>()) } answers
                    {
                        val id = firstArg<Int>()
                        if (!foreground || id != Notifications.Id.Status.Progress) {
                            screen.notifications -= id
                        }
                    }
            }
        every { any<Context>().notificationManager } returns notificationManager
        if (foreground) {
            coEvery { any<CoroutineWorker>().tryToSetForeground() } coAnswers
                {
                    val info = firstArg<CoroutineWorker>().getForegroundInfo()
                    val posted = built.getValue(info.notification)
                    screen.foreground = posted
                    screen.notifications[info.notificationId] = posted
                }
        }
        every { any<Context>().toast(any<String>(), any()) } answers
            {
                screen.toasts += secondArg<String>()
            }
        every { context.getString(R.string.syncing_follows) } returns "Begin syncing follows"
        every { context.getString(R.string.sync_follows_failed) } returns "Syncing follows failed"
        every { context.getString(R.string.sync_follows_complete) } returns
            "Syncing follows complete"
        every { context.getString(R.string.sync_to_follows_complete) } returns
            "Syncing Manga to Follows List complete"
        every { context.getString(R.string.not_logged_into_mangadex_cannot_sync) } returns
            "Not logged into MangaDex cannot sync"
        every { context.getString(R.string.pull_follows_to_library_toast, 0) } returns
            "Pulled 0 new manga from MangaDex"
        return screen
    }

    /**
     * `NotificationCompat.Builder.build()` needs the Android framework, so this builder returns
     * itself from the setters the job calls and records its content in [built] at each build.
     */
    private fun recordingBuilder(
        built: MutableMap<Notification, Posted>,
    ): NotificationCompat.Builder {
        var content = Posted()
        val builder = mockk<NotificationCompat.Builder>()
        every { builder.setSmallIcon(any<Int>()) } returns builder
        every { builder.setStyle(any()) } returns builder
        every { builder.setContentTitle(any()) } answers
            {
                content = content.copy(title = firstArg())
                builder
            }
        every { builder.setContentText(any()) } answers
            {
                content = content.copy(text = firstArg())
                builder
            }
        every { builder.setContentIntent(any()) } answers
            {
                content = content.copy(opens = firstArg())
                builder
            }
        every { builder.setAutoCancel(any()) } answers
            {
                content = content.copy(autoCancel = firstArg())
                builder
            }
        every { builder.setProgress(any(), any(), any()) } answers
            {
                content = content.copy(progress = "${secondArg<Int>()}/${firstArg<Int>()}")
                builder
            }
        every { builder.addAction(any<Int>(), any<CharSequence>(), any<PendingIntent>()) } answers
            {
                content = content.copy(hasAction = true)
                builder
            }
        every { builder.build() } answers { mockk<Notification>().also { built[it] = content } }
        return builder
    }
}
