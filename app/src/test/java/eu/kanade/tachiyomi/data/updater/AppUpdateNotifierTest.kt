package eu.kanade.tachiyomi.data.updater

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.notificationManager
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.IdentityHashMap
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * `NotificationCompat.Builder.build()` needs the Android framework, so the test stubs it and
 * records whether the builder was set ongoing when each notification was posted.
 */
class AppUpdateNotifierTest {

    private val context = mockk<Context>(relaxed = true)
    private val ongoingWhenPosted = mutableMapOf<Int, Boolean>()

    @BeforeEach
    fun setup() {
        AppUpdateNotifier.releasePageUrl = null
        // Kept per builder, so a notification from a fresh builder starts out not ongoing
        val ongoing = IdentityHashMap<Any, Boolean>()
        var ongoingAtBuild = false
        mockkConstructor(NotificationCompat.Builder::class)
        every { anyConstructed<NotificationCompat.Builder>().setOngoing(any()) } answers
            {
                ongoing[self] = firstArg()
                self as NotificationCompat.Builder
            }
        every { anyConstructed<NotificationCompat.Builder>().build() } answers
            {
                ongoingAtBuild = ongoing[self] ?: false
                mockk<Notification>()
            }

        val notificationManager = mockk<NotificationManager>(relaxed = true)
        every { notificationManager.notify(any<Int>(), any()) } answers
            {
                ongoingWhenPosted[firstArg()] = ongoingAtBuild
            }
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        every { context.notificationManager } returns notificationManager

        mockkObject(NotificationReceiver, NotificationHandler)
        every { NotificationReceiver.cancelUpdateDownloadPendingBroadcast(any()) } returns mockk()
        every { NotificationReceiver.dismissNotificationPendingBroadcast(any(), any()) } returns
            mockk()
        every { NotificationReceiver.startAppUpdatePendingJob(any(), any(), any(), any()) } returns
            mockk()
        every { NotificationReceiver.dismissNotification(any(), any(), any()) } just runs
        every { NotificationHandler.installApkPendingActivity(any(), any()) } returns mockk()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `onDownloadFinished after onDownloadStarted posts a notification the user can dismiss`() {
        val notifier = AppUpdateNotifier(context)
        notifier.onDownloadStarted()

        notifier.onDownloadFinished(mockk())

        assertEquals(true, ongoingWhenPosted[Notifications.ID_UPDATER])
        assertEquals(false, ongoingWhenPosted[Notifications.ID_INSTALL])
    }

    @Test
    fun `onDownloadError after onDownloadStarted posts a notification the user can dismiss`() {
        val notifier = AppUpdateNotifier(context)
        notifier.onDownloadStarted()

        notifier.onDownloadError("http://127.0.0.1/neko.apk", "v9.9.9")

        assertEquals(true, ongoingWhenPosted[Notifications.ID_UPDATER])
        assertEquals(false, ongoingWhenPosted[Notifications.ID_INSTALL])
    }

    @Test
    fun `onInstallError after onDownloadStarted posts a notification the user can dismiss`() {
        val notifier = AppUpdateNotifier(context)
        notifier.onDownloadStarted()

        notifier.onInstallError(mockk())

        assertEquals(true, ongoingWhenPosted[Notifications.ID_UPDATER])
        assertEquals(false, ongoingWhenPosted[Notifications.ID_INSTALL])
    }

    @Test
    fun `onInstallError posts on an id the download job does not own`() {
        // AppUpdateBroadcast can post this while the download job still holds ID_UPDATER
        AppUpdateNotifier(context).onInstallError(mockk())

        assertEquals(setOf(Notifications.ID_INSTALL), ongoingWhenPosted.keys)
        verify {
            NotificationReceiver.dismissNotificationPendingBroadcast(
                context,
                Notifications.ID_INSTALL,
            )
        }
    }

    @Test
    fun `onInstallNeedsConfirm posts on the install id with the confirm screen as its tap and its Install action`() {
        val confirmIntent = mockk<Intent>()
        val confirm = mockk<PendingIntent>()
        mockkStatic(PendingIntent::class)
        every { PendingIntent.getActivity(any(), any(), any(), any()) } returns confirm

        AppUpdateNotifier(context).onInstallNeedsConfirm(confirmIntent, 111)

        verify {
            PendingIntent.getActivity(
                context,
                111,
                confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        verify { anyConstructed<NotificationCompat.Builder>().setContentIntent(confirm) }
        verify {
            anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), confirm)
        }
        verify { anyConstructed<NotificationCompat.Builder>().setOnlyAlertOnce(true) }
        assertEquals(mapOf(Notifications.ID_INSTALL to false), ongoingWhenPosted)
    }

    @Test
    fun `onInstallNeedsConfirm adds a Cancel action that dismisses the prompt`() {
        val dismiss = mockk<PendingIntent>()
        every {
            NotificationReceiver.dismissNotificationPendingBroadcast(
                context,
                Notifications.ID_INSTALL,
            )
        } returns dismiss
        mockkStatic(PendingIntent::class)
        every { PendingIntent.getActivity(any(), any(), any(), any()) } returns mockk()

        AppUpdateNotifier(context).onInstallNeedsConfirm(mockk(), 124)

        verify {
            anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), dismiss)
        }
    }

    @Test
    fun `onDownloadFinished from a fresh notifier sets a title`() {
        // AppUpdateBroadcast posts it after a declined install, without onDownloadStarted's title
        AppUpdateNotifier(context).onDownloadFinished(mockk())

        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle(any()) }
    }
}
