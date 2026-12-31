package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.SharedPreferences
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.util.concurrent.ListenableFuture
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.SourceManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/**
 * The download queue's Resume button calls [DownloadManager.startDownloads] on the main thread. A
 * downloader started outside DownloadJob runs with no worker holding the foreground service.
 */
@ExtendWith(InjektResetExtension::class)
class DownloadManagerStartDownloadsTest {

    private val workManager = mockk<WorkManager>()
    private val workInfoReleased = CountDownLatch(1)

    private lateinit var context: Context
    private lateinit var downloadManager: DownloadManager
    private val gate = LibraryRepairGate(mockk(relaxed = true), showToast = {})

    @BeforeEach
    fun setup() {
        Injekt.addSingleton(gate)
        Injekt.addSingleton(mockk<SourceManager> { every { mangaDex } returns mockk() })
        Injekt.addSingleton(
            mockk<StorageManager> { every { baseDirChanges } returns MutableSharedFlow() },
        )
        Injekt.addSingleton(
            mockk<MangaRepository> { coEvery { getMangaList() } returns emptyList() },
        )

        val preferences =
            mockk<SharedPreferences>(relaxed = true) {
                every { all } returns emptyMap<String, Any>()
            }
        context =
            mockk<Context>(relaxed = true) {
                every { getSharedPreferences(any(), any()) } returns preferences
            }

        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        mockkObject(DownloadJob.Companion)
        every { DownloadJob.start(any()) } just runs
        mockkConstructor(Downloader::class)
        every { anyConstructed<Downloader>().isRunning } returns false
        every { anyConstructed<Downloader>().start() } returns true
        // mockkConstructor still runs the real constructor, which starts a coroutine that calls
        // the Downloader. MockK throws if that call comes before it has a stub for the new
        // object, and the exception fails the next test that uses runTest. This dispatcher
        // never runs the coroutine.
        downloadManager = DownloadManager(context, StandardTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        workInfoReleased.countDown()
        unmockkAll()
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    fun `startDownloads does not wait for WorkManager to report the worker state`() {
        // WorkManager answers state queries on its task executor, which can be busy
        every { workManager.getWorkInfosForUniqueWork(any()) } returns
            workInfos {
                workInfoReleased.await()
                emptyList()
            }

        downloadManager.startDownloads()

        verify(exactly = 1) { DownloadJob.start(context) }
    }

    @Test
    fun `startDownloads starts DownloadJob while the last worker still reads as running`() {
        // A worker reads as running until WorkManager records its result, a moment after the
        // downloader stops
        val running = mockk<WorkInfo> { every { state } returns WorkInfo.State.RUNNING }
        every { workManager.getWorkInfosForUniqueWork(any()) } returns workInfos { listOf(running) }

        downloadManager.startDownloads()

        verify(exactly = 1) { DownloadJob.start(context) }
        verify(exactly = 0) { anyConstructed<Downloader>().start() }
    }

    @Test
    fun `startDownloads does nothing when downloader is already running`() {
        every { anyConstructed<Downloader>().isRunning } returns true

        downloadManager.startDownloads()

        verify(exactly = 0) { DownloadJob.start(any()) }
    }

    @Test
    fun `given the repair runs when addDownloadsToStartOfQueue then nothing moves or starts`() {
        gate.tryAcquire()
        every { anyConstructed<Downloader>().updateQueue(any()) } just runs

        downloadManager.addDownloadsToStartOfQueue(listOf(mockk<Download>()))

        verify(exactly = 0) { anyConstructed<Downloader>().updateQueue(any()) }
        verify(exactly = 0) { DownloadJob.start(any()) }
    }

    private fun workInfos(result: () -> List<WorkInfo>) =
        mockk<ListenableFuture<List<WorkInfo>>> { every { get() } answers { result() } }
}
