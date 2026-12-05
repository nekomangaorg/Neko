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
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.toast
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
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

        mockkStatic(PreferenceManager::class)
        every { PreferenceManager.getDefaultSharedPreferences(any()) } returns
            mockk<SharedPreferences>(relaxed = true)
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        every { any<Context>().toast(any<Int>(), any()) } just runs
        mockkStatic(Uri::class)
        every { Uri.parse(any()) } returns mockk()

        mockkConstructor(AppUpdateNotifier::class)
        every { anyConstructed<AppUpdateNotifier>().cancelInstallNotification() } just runs
        every { anyConstructed<AppUpdateNotifier>().onDownloadFinished(any()) } just runs
        every { anyConstructed<AppUpdateNotifier>().onInstallError(any()) } just runs
        every { anyConstructed<AppUpdateNotifier>().onInstalling() } just runs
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

    private fun job() = AppDownloadInstallJob(context, mockk<WorkerParameters>(relaxed = true))

    private fun statusIntent(status: Int, sessionId: Int): Intent {
        val bundle =
            mockk<Bundle> {
                every { getInt(PackageInstaller.EXTRA_STATUS) } returns status
                every { getInt(PackageInstaller.EXTRA_SESSION_ID, any()) } returns sessionId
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
