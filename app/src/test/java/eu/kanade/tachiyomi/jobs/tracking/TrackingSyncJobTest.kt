package eu.kanade.tachiyomi.jobs.tracking

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notificationManager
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
import io.mockk.verifySequence
import java.io.IOException
import java.util.IdentityHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class TrackingSyncJobTest {

    private val context = mockk<Context>(relaxed = true)
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val trackSyncProcessor = mockk<TrackSyncProcessor>(relaxed = true)
    private val gate = LibraryRepairGate(context, showToast = {})

    @BeforeEach
    fun setup() {
        Injekt.addSingleton(gate)
        Injekt.addSingleton(trackSyncProcessor)

        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        mockkObject(NotificationReceiver.Companion)
        every { NotificationReceiver.cancelTrackingSyncPendingIntent(any()) } returns mockk()
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        coEvery { any<CoroutineWorker>().tryToSetForeground() } just runs
        every { any<Context>().notificationBuilder(any(), any()) } returns mockk(relaxed = true)
        every { any<Context>().notificationManager } returns mockk(relaxed = true)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given the repair runs when doWork then it returns retry`() = runTest {
        gate.tryAcquire()

        val result = runCatching { TrackingSyncJob(context, mockk(relaxed = true)).doWork() }

        assertEquals(Result.retry(), result.getOrNull())
        coVerify(exactly = 0) { trackSyncProcessor.process(any(), any()) }
    }

    @Test
    fun `progress updates go to the job's own foreground notification`() = runTest {
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        every { any<Context>().notificationManager } returns notificationManager
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                firstArg<(String, Int, Int) -> Unit>().invoke("title", 0, 1)
                // The job posts the update from another coroutine
                yield()
                secondArg<() -> Unit>().invoke()
            }
        val job = TrackingSyncJob(context, mockk(relaxed = true))

        job.doWork()

        val foregroundId = job.getForegroundInfo().notificationId
        assertEquals(Notifications.Id.Tracking.Progress, foregroundId)
        // The restore job's foreground notification
        assertNotEquals(Notifications.ID_RESTORE_PROGRESS, foregroundId)
        verify(exactly = 1) {
            notificationManager.notify(Notifications.Id.Tracking.Progress, any())
        }
        verify(exactly = 1) {
            notificationManager.notify(Notifications.Id.Tracking.Complete, any())
        }
        verify(exactly = 1) { notificationManager.cancel(Notifications.Id.Tracking.Progress) }
    }

    @Test
    fun `the progress notification is ongoing and alerts only once`() = runTest {
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        every { any<Context>().notificationManager } returns notificationManager
        val builtWith = IdentityHashMap<Notification, BuilderFlags>()
        every { any<Context>().notificationBuilder(any(), any()) } answers
            {
                recordingBuilder(builtWith)
            }
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                firstArg<(String, Int, Int) -> Unit>().invoke("title", 0, 1)
                // The job posts the update from another coroutine
                yield()
            }
        val job = TrackingSyncJob(context, mockk(relaxed = true))

        job.doWork()

        val expected = BuilderFlags(ongoing = true, onlyAlertOnce = true, autoCancel = false)
        val update = slot<Notification>()
        verify { notificationManager.notify(Notifications.Id.Tracking.Progress, capture(update)) }
        assertEquals(expected, builtWith[update.captured])
        assertEquals(expected, builtWith[job.getForegroundInfo().notification])
    }

    @Test
    fun `quick titles give two progress updates a second with the newest title`() = runTest {
        val updates = recordProgressUpdates()
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                repeat(20) { index ->
                    firstArg<(String, Int, Int) -> Unit>().invoke("title $index", index, 20)
                    delay(70)
                }
            }

        TrackingSyncJob(context, mockk(relaxed = true)).doWork()

        assertEquals(
            listOf(
                ProgressUpdate(at = 0, title = "title 0", done = 0, total = 20),
                ProgressUpdate(at = 500, title = "title 7", done = 7, total = 20),
                ProgressUpdate(at = 1000, title = "title 14", done = 14, total = 20),
            ),
            updates,
        )
    }

    @Test
    fun `a slow title shows within half a second when quick titles came before it`() = runTest {
        val updates = recordProgressUpdates()
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                val update = firstArg<(String, Int, Int) -> Unit>()
                update("quick", 0, 3)
                delay(10)
                update("quick too", 1, 3)
                delay(10)
                update("slow", 2, 3)
                delay(8000)
            }

        TrackingSyncJob(context, mockk(relaxed = true)).doWork()

        assertEquals(listOf("quick" to 0L, "slow" to 500L), updates.map { it.title to it.at })
    }

    @Test
    fun `the job ends with the refresh and posts no progress after it`() = runTest {
        val updates = recordProgressUpdates()
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                val update = firstArg<(String, Int, Int) -> Unit>()
                update("first", 0, 2)
                delay(10)
                update("last", 1, 2)
            }

        val result = TrackingSyncJob(context, mockk(relaxed = true)).doWork()

        assertEquals(Result.success(), result)
        assertEquals(10L, currentTime)
        advanceUntilIdle()
        assertEquals(listOf("first"), updates.map { it.title })
    }

    @Test
    fun `no progress update follows the complete notification`() = runTest {
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        every { any<Context>().notificationManager } returns notificationManager
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                val update = firstArg<(String, Int, Int) -> Unit>()
                update("first", 0, 2)
                delay(10)
                // Still waits for its turn when the refresh completes
                update("last", 1, 2)
                secondArg<() -> Unit>().invoke()
            }

        TrackingSyncJob(context, mockk(relaxed = true)).doWork()
        advanceUntilIdle()

        verifySequence {
            notificationManager.notify(Notifications.Id.Tracking.Progress, any())
            notificationManager.notify(Notifications.Id.Tracking.Complete, any())
            notificationManager.cancel(Notifications.Id.Tracking.Progress)
        }
    }

    @Test
    fun `a failed refresh returns failure and posts no progress after it`() = runTest {
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        val updates = recordProgressUpdates(notificationManager)
        coEvery { trackSyncProcessor.process(any(), any()) } coAnswers
            {
                val update = firstArg<(String, Int, Int) -> Unit>()
                update("first", 0, 2)
                delay(10)
                update("last", 1, 2)
                throw IOException("the library cannot be read")
            }

        val result = TrackingSyncJob(context, mockk(relaxed = true)).doWork()

        assertEquals(Result.failure(), result)
        verify(exactly = 1) { notificationManager.cancel(Notifications.Id.Tracking.Progress) }
        advanceUntilIdle()
        assertEquals(listOf("first"), updates.map { it.title })
    }

    @Test
    fun `given the repair runs when doWorkNow then nothing is enqueued`() {
        gate.tryAcquire()

        TrackingSyncJob.doWorkNow(context)

        verify(exactly = 0) {
            workManager.enqueueUniqueWork(any<String>(), any(), any<OneTimeWorkRequest>())
        }
    }

    private data class ProgressUpdate(
        val at: Long,
        val title: String,
        val done: Int,
        val total: Int,
    )

    /** Records each progress update [notificationManager] gets and its virtual time. */
    private fun TestScope.recordProgressUpdates(
        notificationManager: NotificationManager = mockk(relaxed = true),
    ): List<ProgressUpdate> {
        val updates = mutableListOf<ProgressUpdate>()
        var title = ""
        var done = 0
        var total = 0
        val builder = recordingBuilder(IdentityHashMap())
        every { builder.setContentText(any()) } answers
            {
                title = firstArg<CharSequence>().toString()
                builder
            }
        every { builder.setProgress(any(), any(), any()) } answers
            {
                total = firstArg()
                done = secondArg()
                builder
            }
        every { any<Context>().notificationBuilder(any(), any()) } returns builder
        every { notificationManager.notify(Notifications.Id.Tracking.Progress, any()) } answers
            {
                updates += ProgressUpdate(currentTime, title, done, total)
            }
        every { any<Context>().notificationManager } returns notificationManager
        return updates
    }

    /** The flags a builder had when it built a notification. */
    private data class BuilderFlags(
        val ongoing: Boolean,
        val onlyAlertOnce: Boolean,
        val autoCancel: Boolean,
    )

    /**
     * `NotificationCompat.Builder.build()` needs the Android framework, so this builder returns
     * itself from the setters the job calls and records its flags in [builtWith] at each build.
     */
    private fun recordingBuilder(
        builtWith: MutableMap<Notification, BuilderFlags>,
    ): NotificationCompat.Builder {
        var flags = BuilderFlags(ongoing = false, onlyAlertOnce = false, autoCancel = false)
        val builder = mockk<NotificationCompat.Builder>()
        every { builder.setContentTitle(any()) } returns builder
        every { builder.setSmallIcon(any<Int>()) } returns builder
        every { builder.setContentText(any()) } returns builder
        every { builder.setProgress(any(), any(), any()) } returns builder
        every { builder.addAction(any<Int>(), any<CharSequence>(), any<PendingIntent>()) } returns
            builder
        every { builder.setOngoing(any()) } answers
            {
                flags = flags.copy(ongoing = firstArg())
                builder
            }
        every { builder.setOnlyAlertOnce(any()) } answers
            {
                flags = flags.copy(onlyAlertOnce = firstArg())
                builder
            }
        every { builder.setAutoCancel(any()) } answers
            {
                flags = flags.copy(autoCancel = firstArg())
                builder
            }
        every { builder.build() } answers { mockk<Notification>().also { builtWith[it] = flags } }
        return builder
    }
}
