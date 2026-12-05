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
import java.util.IdentityHashMap
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class TrackingSyncJobTest {

    private val context = mockk<Context>(relaxed = true)
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val trackSyncProcessor = mockk<TrackSyncProcessor>(relaxed = true)
    private val gate = LibraryRepairGate(context, showToast = {})

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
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

    @After
    fun tearDown() {
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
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
    fun `given the repair runs when doWorkNow then nothing is enqueued`() {
        gate.tryAcquire()

        TrackingSyncJob.doWorkNow(context)

        verify(exactly = 0) {
            workManager.enqueueUniqueWork(any<String>(), any(), any<OneTimeWorkRequest>())
        }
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
