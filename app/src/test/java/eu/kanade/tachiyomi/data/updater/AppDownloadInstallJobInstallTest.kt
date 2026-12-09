package eu.kanade.tachiyomi.data.updater

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.preference.PreferenceManager
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.toast
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/**
 * The install commit in [AppDownloadInstallJob] and the wait after it, against the result that
 * [AppUpdateBroadcast] receives for a PackageInstaller session. A failed session is kept in the
 * job's companion, so each test uses session ids of its own.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppDownloadInstallJobInstallTest {

    private val context = mockk<Context>(relaxed = true)
    // The ints the job and the receiver keep in preferences, which outlive Neko's process
    private val storedInts = mutableMapOf<String, Int>()
    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val confirm = mockk<Intent>(relaxed = true)

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(mockk<PreferencesHelper>(relaxed = true))

        // The update did not install, so the app still has the version it had at the commit
        val packageInfo = mockk<PackageInfo>().apply { versionName = VERSION }
        val packageManager =
            mockk<PackageManager> {
                every { getPackageInfo(any<String>(), any<Int>()) } returns packageInfo
            }
        every { context.packageManager } returns packageManager

        every { editor.putInt(any(), any()) } answers
            {
                storedInts[firstArg()] = secondArg()
                editor
            }
        every { editor.remove(any()) } answers
            {
                storedInts.remove(firstArg<String>())
                editor
            }
        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns
            mockk<SharedPreferences>(relaxed = true) {
                every { edit() } returns editor
                every { getInt(any(), any()) } answers { storedInts[firstArg()] ?: secondArg() }
            }
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        every { any<Context>().toast(any<Int>(), any()) } just runs
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk()

        mockkConstructor(AppUpdateNotifier::class)
        every { anyConstructed<AppUpdateNotifier>().cancelInstallNotification() } just runs
        every { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) } just runs
        every { anyConstructed<AppUpdateNotifier>().onInstallError(any()) } just runs
        every { anyConstructed<AppUpdateNotifier>().onInstalling() } just runs
        every { anyConstructed<AppUpdateNotifier>().onInstallNeedsConfirm(any(), any()) } just runs
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given the install failed when the wait ends then only the install error is shown`() =
        runTest {
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_CONFLICT, 101))

            job().waitForInstall(101, VERSION, mockk())

            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onInstallError(any()) }
            verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
            // Only the receiver's cancel, before it posts the error on the same id
            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().cancelInstallNotification() }
        }

    @Test
    fun `given no result came when the wait ends then download complete is shown`() = runTest {
        job().waitForInstall(102, VERSION, mockk())

        verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
    }

    @Test
    fun `given another session failed when the wait ends then download complete is shown`() =
        runTest {
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_CONFLICT, 103))

            job().waitForInstall(104, VERSION, mockk())

            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given the user declined the install when the wait ends then download complete is shown`() =
        runTest {
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_ABORTED, 105))

            job().waitForInstall(105, VERSION, mockk())

            verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onInstallError(any()) }
            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given a result without a session id when the wait ends then the install error stays`() =
        runTest {
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_CONFLICT, 107))
            // The receiver reads -1 when a result carries no EXTRA_SESSION_ID
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_CONFLICT, -1))

            job().waitForInstall(107, VERSION, mockk())

            verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given the install fails during the commit then the install error replaces installing`() {
        val session =
            mockk<PackageInstaller.Session> {
                // A fast failure can reach AppUpdateBroadcast before the line after the commit runs
                every { commit(any()) } answers
                    {
                        AppUpdateBroadcast()
                            .onReceive(
                                context,
                                statusIntent(PackageInstaller.STATUS_FAILURE_INVALID, 108),
                            )
                    }
            }

        job().commitSession(session, mockk())

        verifyOrder {
            anyConstructed<AppUpdateNotifier>().onInstalling()
            anyConstructed<AppUpdateNotifier>().onInstallError(any())
        }
    }

    @Test
    fun `given Android asks the user to confirm when the wait ends then download complete is not shown`() =
        runTest {
            AppUpdateBroadcast().onReceive(context, confirmRequest(111))

            job().waitForInstall(111, VERSION, mockk())

            verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given Android asks the user to confirm then installing turns into the tap to install prompt`() {
        AppUpdateBroadcast().onReceive(context, confirmRequest(112))

        verify(exactly = 1) {
            anyConstructed<AppUpdateNotifier>().onInstallNeedsConfirm(confirm, 112)
        }
        verify(exactly = 1) { context.startActivity(confirm) }
    }

    @Test
    fun `given Android asks the user to confirm then the confirm screen keeps the flags Android set`() {
        AppUpdateBroadcast().onReceive(context, confirmRequest(123))

        verify(exactly = 1) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        verify(exactly = 0) { confirm.setFlags(any()) }
    }

    @Test
    fun `given Android asks the user to confirm when the wait ends then the update completed flag is kept`() =
        runTest {
            AppUpdateBroadcast().onReceive(context, confirmRequest(113))

            job().waitForInstall(113, VERSION, mockk())

            verify(exactly = 0) { editor.remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY) }
        }

    @Test
    fun `given the user declines the confirm screen then download complete is shown again`() {
        AppUpdateBroadcast().onReceive(context, confirmRequest(114))
        AppUpdateBroadcast()
            .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_ABORTED, 114))

        verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        verify(exactly = 1) { editor.remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY) }
        verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onInstallError(any()) }
    }

    @Test
    fun `given Neko restarted while the confirm screen was open when the user declines then download complete is shown again`() {
        // The confirm request reached a process that is gone, so only the preferences have it
        storedInts[AppDownloadInstallJob.USER_ACTION_SESSION_KEY] = 118

        AppUpdateBroadcast()
            .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_ABORTED, 118))

        verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
    }

    @Test
    fun `given another session waits for the user when the wait ends then download complete is shown`() =
        runTest {
            AppUpdateBroadcast().onReceive(context, confirmRequest(115))

            job().waitForInstall(116, VERSION, mockk())

            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given Android asks without a confirm screen when the wait ends then download complete is shown`() =
        runTest {
            AppUpdateBroadcast()
                .onReceive(
                    context,
                    statusIntent(PackageInstaller.STATUS_PENDING_USER_ACTION, 117, confirm = null),
                )

            job().waitForInstall(117, VERSION, mockk())

            verify(exactly = 0) {
                anyConstructed<AppUpdateNotifier>().onInstallNeedsConfirm(any(), any())
            }
            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given the user confirms and the install fails before the wait ends then the update completed flag is cleared`() =
        runTest {
            AppUpdateBroadcast().onReceive(context, confirmRequest(119))
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_CONFLICT, 119))

            job().waitForInstall(119, VERSION, mockk())

            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onInstallError(any()) }
            verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
            verify { editor.remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY) }
            assertFalse(AppDownloadInstallJob.USER_ACTION_SESSION_KEY in storedInts)
        }

    @Test
    fun `given the user confirms and the install fails after the wait ends then the update completed flag is cleared`() =
        runTest {
            AppUpdateBroadcast().onReceive(context, confirmRequest(125))
            job().waitForInstall(125, VERSION, mockk())

            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_CONFLICT, 125))

            verify { editor.remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY) }
            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onInstallError(any()) }
            verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given the user declines before the wait ends then download complete is shown once`() =
        runTest {
            AppUpdateBroadcast().onReceive(context, confirmRequest(120))
            AppUpdateBroadcast()
                .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_ABORTED, 120))

            job().waitForInstall(120, VERSION, mockk())

            verify(exactly = 1) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
        }

    @Test
    fun `given the install succeeds then the waiting session is forgotten`() {
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns mockk(relaxed = true)
        storedInts[AppDownloadInstallJob.USER_ACTION_SESSION_KEY] = 121

        AppUpdateBroadcast().onReceive(context, statusIntent(PackageInstaller.STATUS_SUCCESS, 121))

        assertFalse(AppDownloadInstallJob.USER_ACTION_SESSION_KEY in storedInts)
    }

    @Test
    fun `given Neko was updated while a session waited when that session is aborted then nothing is shown`() {
        // A session left waiting when Neko was updated another way, then dropped by Android later
        storedInts[AppDownloadInstallJob.USER_ACTION_SESSION_KEY] = 122

        AppUpdateBroadcast().onReceive(context, packageReplaced())
        AppUpdateBroadcast()
            .onReceive(context, statusIntent(PackageInstaller.STATUS_FAILURE_ABORTED, 122))

        verify(exactly = 0) { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) }
    }

    private fun job() = AppDownloadInstallJob(context, mockk<WorkerParameters>(relaxed = true))

    private fun packageReplaced() =
        mockk<Intent> { every { action } returns Intent.ACTION_MY_PACKAGE_REPLACED }

    /** The result a session sends when Android wants the user to confirm the install. */
    private fun confirmRequest(sessionId: Int) =
        statusIntent(PackageInstaller.STATUS_PENDING_USER_ACTION, sessionId, confirm)

    private fun statusIntent(status: Int, sessionId: Int, confirm: Intent? = null): Intent {
        val bundle =
            mockk<Bundle> {
                every { getInt(PackageInstaller.EXTRA_STATUS) } returns status
                every { getInt(PackageInstaller.EXTRA_SESSION_ID, any()) } returns sessionId
                every { this@mockk.get(Intent.EXTRA_INTENT) } returns confirm
                every { getBoolean(AppDownloadInstallJob.EXTRA_NOTIFY_ON_INSTALL, any()) } returns
                    false
            }
        return mockk {
            every { action } returns AppDownloadInstallJob.PACKAGE_INSTALLED_ACTION
            every { extras } returns bundle
            every { getStringExtra(AppDownloadInstallJob.EXTRA_FILE_URI) } returns
                "content://neko/update.apk"
        }
    }

    private companion object {
        const val VERSION = "3.8.7"
    }
}
