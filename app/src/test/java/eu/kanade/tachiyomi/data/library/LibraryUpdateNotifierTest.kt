package eu.kanade.tachiyomi.data.library

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.DeepLinks
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.IdentityHashMap
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.R
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class LibraryUpdateNotifierTest {

    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager
    private lateinit var hideContent: Preference<Boolean>
    private lateinit var logPendingIntent: PendingIntent
    private lateinit var fallbackPendingIntent: PendingIntent

    /** Posted notifications by (tag, id), the pair Android uses to tell them apart. */
    private val active = mutableMapOf<Pair<String?, Int>, Notification>()

    @BeforeEach
    fun setup() {
        active.clear()
        hideContent = mockk<Preference<Boolean>> { every { get() } returns false }
        Injekt.addSingleton(
            mockk<SecurityPreferences> { every { hideNotificationContent() } returns hideContent },
        )

        stubNotificationManager()
        stubNotificationBuilders()
        stubFrameworkStaticsAndIntents()
    }

    private fun stubNotificationManager() {
        // notify(id) is notify(null, id).
        notificationManager = mockk<NotificationManager>()
        every { notificationManager.notify(any(), any(), any()) } answers
            {
                active[firstArg<String?>() to secondArg<Int>()] = thirdArg()
            }
        every { notificationManager.notify(any(), any()) } answers
            {
                active[null to firstArg<Int>()] = secondArg()
            }

        context = mockk(relaxed = true)
        every { context.getSystemService(Context.NOTIFICATION_SERVICE) } returns notificationManager
    }

    private fun stubNotificationBuilders() {
        val autoCancelByBuilder = IdentityHashMap<Any, Boolean>()
        mockkConstructor(NotificationCompat.Builder::class)
        every { anyConstructed<NotificationCompat.Builder>().setAutoCancel(any()) } answers
            {
                autoCancelByBuilder[self] = firstArg()
                self as NotificationCompat.Builder
            }
        every { anyConstructed<NotificationCompat.Builder>().build() } answers
            {
                mockk<Notification>(relaxed = true).apply {
                    if (autoCancelByBuilder[self] == true) {
                        flags = flags or Notification.FLAG_AUTO_CANCEL
                    }
                }
            }
        mockkConstructor(NotificationCompat.BigTextStyle::class)
    }

    private fun stubFrameworkStaticsAndIntents() {
        mockkStatic(ContextCompat::class)
        every { ContextCompat.checkSelfPermission(any(), any()) } returns
            PackageManager.PERMISSION_GRANTED
        every { ContextCompat.getColor(any(), any()) } returns 0

        mockkStatic(BitmapFactory::class)
        every { BitmapFactory.decodeResource(any(), any()) } returns mockk(relaxed = true)

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setFlags(any()) } returns mockk(relaxed = true)
        every { anyConstructed<Intent>().setAction(any()) } returns mockk(relaxed = true)

        fallbackPendingIntent = mockk(relaxed = true)
        logPendingIntent = mockk(relaxed = true)

        mockkStatic(PendingIntent::class)
        every { PendingIntent.getActivity(any(), any(), any(), any()) } returns
            fallbackPendingIntent

        mockkObject(NotificationReceiver.Companion)
        every {
            NotificationReceiver.openChapterPendingActivity(any(), any(), any<Chapter>())
        } returns mockk(relaxed = true)
        every { NotificationReceiver.openChapterPendingActivity(any(), any(), any<Int>()) } returns
            mockk(relaxed = true)
        every {
            NotificationReceiver.markAsReadPendingBroadcast(any(), any(), any(), any())
        } returns mockk(relaxed = true)
        every {
            NotificationReceiver.downloadChaptersPendingBroadcast(any(), any(), any(), any())
        } returns mockk(relaxed = true)
        every {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(any(), any())
        } returns logPendingIntent
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `new chapter notifications leave app notifications with the same id alone`() = runTest {
        val appIds =
            listOf(
                Notifications.ID_UPDATER,
                Notifications.ID_DOWNLOAD_IMAGE,
                Notifications.ID_INSTALL,
                Notifications.Id.Authentication.SessionExpired,
            )
        for (appId in appIds) {
            active.clear()
            val appNotification = mockk<Notification>(relaxed = true)
            active[null to appId] = appNotification
            val mangaId = appId.toLong()

            LibraryUpdateNotifier(context)
                .showResultNotification(mapOf(libraryManga(mangaId) to arrayOf(chapter(mangaId))))

            withClue("app notification $appId") {
                active[null to appId] shouldBeSameInstanceAs appNotification
                // The summary and the manga's own notification are posted as well.
                active.size shouldBe 3
            }
        }
    }

    @Test
    fun `given non-null uri when showUpdateErrorNotification then posts auto-cancel notification with details chopped titles and open log action`() {
        // Given
        val logUri = mockk<Uri>()
        val longTitle = "A".repeat(50)
        val errors = listOf("Berserk", longTitle)
        every { context.getString(R.string.notification_update_error, 2) } returns
            "2 updates failed"
        every { context.getString(R.string.tap_to_see_details) } returns "Tap to see details"
        every { context.getString(R.string.open_log) } returns "Open log"

        // When
        LibraryUpdateNotifier(context).showUpdateErrorNotification(errors, logUri)

        // Then
        val posted = active[null to Notifications.Id.Library.Error]
        posted shouldNotBe null
        (posted!!.flags and Notification.FLAG_AUTO_CANCEL) shouldBe Notification.FLAG_AUTO_CANCEL
        verify { anyConstructed<NotificationCompat.Builder>().setAutoCancel(true) }
        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle("2 updates failed") }
        verify { anyConstructed<NotificationCompat.Builder>().setContentText("Tap to see details") }
        verify {
            anyConstructed<NotificationCompat.BigTextStyle>().bigText("Berserk\n${"A".repeat(44)}⋅")
        }
        verify {
            anyConstructed<NotificationCompat.Builder>()
                .setStyle(any<NotificationCompat.BigTextStyle>())
        }
        verify(exactly = 1) {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(context, logUri)
        }
        verify(exactly = 0) { PendingIntent.getActivity(any(), any(), any(), any()) }
        verify { anyConstructed<NotificationCompat.Builder>().setContentIntent(logPendingIntent) }
        verify {
            anyConstructed<NotificationCompat.Builder>()
                .addAction(R.drawable.ic_help_24dp, "Open log", logPendingIntent)
        }
        verify {
            anyConstructed<NotificationCompat.Builder>()
                .setSmallIcon(R.drawable.ic_neko_notification)
        }
    }

    @Test
    fun `given null uri when showUpdateErrorNotification then posts auto-cancel notification without details or open log action and uses MainActivity fallback`() {
        // Given
        val errors = listOf("Berserk")
        every { context.getString(R.string.notification_update_error, 1) } returns "1 update failed"

        // When
        LibraryUpdateNotifier(context).showUpdateErrorNotification(errors, null)

        // Then
        val posted = active[null to Notifications.Id.Library.Error]
        posted shouldNotBe null
        (posted!!.flags and Notification.FLAG_AUTO_CANCEL) shouldBe Notification.FLAG_AUTO_CANCEL
        verify { anyConstructed<NotificationCompat.Builder>().setAutoCancel(true) }
        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle("1 update failed") }
        verify(exactly = 0) { anyConstructed<NotificationCompat.Builder>().setContentText(any()) }
        verify(exactly = 0) { context.getString(R.string.tap_to_see_details) }
        verify(exactly = 0) {
            anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), any())
        }
        verify(exactly = 0) { context.getString(R.string.open_log) }
        verify(exactly = 0) {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(any(), any())
        }
        verify {
            anyConstructed<Intent>()
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        verify { anyConstructed<Intent>().setAction(DeepLinks.Actions.RecentlyUpdated) }
        verify(exactly = 1) {
            PendingIntent.getActivity(
                context,
                0,
                any(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        verify {
            anyConstructed<NotificationCompat.Builder>().setContentIntent(fallbackPendingIntent)
        }
    }

    @Test
    fun `given empty errors list when showUpdateErrorNotification then returns early without posting notification`() {
        // Given
        val logUri = mockk<Uri>()

        // When
        LibraryUpdateNotifier(context).showUpdateErrorNotification(emptyList(), logUri)

        // Then
        active.size shouldBe 0
        verify(exactly = 0) { notificationManager.notify(any(), any()) }
        verify(exactly = 0) { notificationManager.notify(any(), any(), any()) }
        verify(exactly = 0) {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(any(), any())
        }
    }

    @Test
    fun `given hideNotificationContent enabled when showUpdateErrorNotification then omits BigTextStyle so titles do not leak`() {
        // Given
        every { hideContent.get() } returns true
        val logUri = mockk<Uri>()
        val errors = listOf("Secret Manga Alpha", "Secret Manga Beta")
        every { context.getString(R.string.notification_update_error, 2) } returns
            "2 updates failed"
        every { context.getString(R.string.tap_to_see_details) } returns "Tap to see details"
        every { context.getString(R.string.open_log) } returns "Open log"

        // When
        LibraryUpdateNotifier(context).showUpdateErrorNotification(errors, logUri)

        // Then
        active[null to Notifications.Id.Library.Error] shouldNotBe null
        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle("2 updates failed") }
        verify(exactly = 0) { anyConstructed<NotificationCompat.Builder>().setStyle(any()) }
        verify(exactly = 0) { anyConstructed<NotificationCompat.BigTextStyle>().bigText(any()) }
    }

    @Test
    fun `given non-null uri when showUpdateSkippedNotification then posts auto-cancel notification with details chopped titles and open log action`() {
        // Given
        val logUri = mockk<Uri>()
        val longTitle = "B".repeat(60)
        val skips = listOf("Vagabond", longTitle)
        every { context.getString(R.string.notification_update_skipped, 2) } returns
            "2 updates skipped"
        every { context.getString(R.string.tap_to_see_details) } returns "Tap to see details"
        every { context.getString(R.string.open_log) } returns "Open log"

        // When
        LibraryUpdateNotifier(context).showUpdateSkippedNotification(skips, logUri)

        // Then
        val posted = active[null to Notifications.Id.Library.Skipped]
        posted shouldNotBe null
        (posted!!.flags and Notification.FLAG_AUTO_CANCEL) shouldBe Notification.FLAG_AUTO_CANCEL
        verify { anyConstructed<NotificationCompat.Builder>().setAutoCancel(true) }
        verify {
            anyConstructed<NotificationCompat.Builder>().setContentTitle("2 updates skipped")
        }
        verify { anyConstructed<NotificationCompat.Builder>().setContentText("Tap to see details") }
        verify {
            anyConstructed<NotificationCompat.BigTextStyle>()
                .bigText("Vagabond\n${"B".repeat(44)}⋅")
        }
        verify {
            anyConstructed<NotificationCompat.Builder>()
                .setStyle(any<NotificationCompat.BigTextStyle>())
        }
        verify(exactly = 1) {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(context, logUri)
        }
        verify(exactly = 0) { PendingIntent.getActivity(any(), any(), any(), any()) }
        verify { anyConstructed<NotificationCompat.Builder>().setContentIntent(logPendingIntent) }
        verify {
            anyConstructed<NotificationCompat.Builder>()
                .addAction(R.drawable.ic_help_24dp, "Open log", logPendingIntent)
        }
        verify {
            anyConstructed<NotificationCompat.Builder>()
                .setSmallIcon(R.drawable.ic_neko_notification)
        }
    }

    @Test
    fun `given null uri when showUpdateSkippedNotification then posts auto-cancel notification without details or open log action and uses MainActivity fallback`() {
        // Given
        val skips = listOf("Vagabond")
        every { context.getString(R.string.notification_update_skipped, 1) } returns
            "1 update skipped"

        // When
        LibraryUpdateNotifier(context).showUpdateSkippedNotification(skips, null)

        // Then
        val posted = active[null to Notifications.Id.Library.Skipped]
        posted shouldNotBe null
        (posted!!.flags and Notification.FLAG_AUTO_CANCEL) shouldBe Notification.FLAG_AUTO_CANCEL
        verify { anyConstructed<NotificationCompat.Builder>().setAutoCancel(true) }
        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle("1 update skipped") }
        verify(exactly = 0) { anyConstructed<NotificationCompat.Builder>().setContentText(any()) }
        verify(exactly = 0) { context.getString(R.string.tap_to_see_details) }
        verify(exactly = 0) {
            anyConstructed<NotificationCompat.Builder>().addAction(any<Int>(), any(), any())
        }
        verify(exactly = 0) { context.getString(R.string.open_log) }
        verify(exactly = 0) {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(any(), any())
        }
        verify {
            anyConstructed<Intent>()
                .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        verify { anyConstructed<Intent>().setAction(DeepLinks.Actions.RecentlyUpdated) }
        verify(exactly = 1) {
            PendingIntent.getActivity(
                context,
                0,
                any(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        verify {
            anyConstructed<NotificationCompat.Builder>().setContentIntent(fallbackPendingIntent)
        }
    }

    @Test
    fun `given empty skips list when showUpdateSkippedNotification then returns early without posting notification`() {
        // Given
        val logUri = mockk<Uri>()

        // When
        LibraryUpdateNotifier(context).showUpdateSkippedNotification(emptyList(), logUri)

        // Then
        active.size shouldBe 0
        verify(exactly = 0) { notificationManager.notify(any(), any()) }
        verify(exactly = 0) { notificationManager.notify(any(), any(), any()) }
        verify(exactly = 0) {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(any(), any())
        }
    }

    @Test
    fun `given hideNotificationContent enabled when showUpdateSkippedNotification then omits BigTextStyle so titles do not leak`() {
        // Given
        every { hideContent.get() } returns true
        val logUri = mockk<Uri>()
        val skips = listOf("Secret Manga Gamma")
        every { context.getString(R.string.notification_update_skipped, 1) } returns
            "1 update skipped"
        every { context.getString(R.string.tap_to_see_details) } returns "Tap to see details"
        every { context.getString(R.string.open_log) } returns "Open log"

        // When
        LibraryUpdateNotifier(context).showUpdateSkippedNotification(skips, logUri)

        // Then
        active[null to Notifications.Id.Library.Skipped] shouldNotBe null
        verify { anyConstructed<NotificationCompat.Builder>().setContentTitle("1 update skipped") }
        verify(exactly = 0) { anyConstructed<NotificationCompat.Builder>().setStyle(any()) }
        verify(exactly = 0) { anyConstructed<NotificationCompat.BigTextStyle>().bigText(any()) }
    }

    private fun libraryManga(mangaId: Long) =
        LibraryManga().apply {
            id = mangaId
            url = "/title/$mangaId"
            title = "Manga $mangaId"
        }

    private fun chapter(mangaId: Long) =
        Chapter.create().apply {
            id = mangaId * 10
            manga_id = mangaId
            url = "/chapter/$mangaId"
            name = "Chapter 1"
        }
}
