package eu.kanade.tachiyomi.data.library

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.google.common.util.concurrent.ListenableFuture
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.MangaDetailChapterInformation
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.merged.projectsuki.ProjectSuki
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.chapter.syncChaptersWithSource
import eu.kanade.tachiyomi.util.system.tryToSetForeground
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.library.ShouldUpdateMangaUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/**
 * A library grouped by anything but category refreshes one section at a time. When an update is
 * already running, the job adds that section to its queue and later writes each queued row back
 * whole, so those rows must carry everything the database holds.
 */
@ExtendWith(InjektResetExtension::class)
class LibraryUpdateJobQueueTest {

    @JvmField
    @RegisterExtension
    val mainDispatcherExtension = MainDispatcherExtension(UnconfinedTestDispatcher())

    private val context = mockk<Context>(relaxed = true)
    private val workManager = mockk<WorkManager>(relaxed = true)
    private val workerParams =
        mockk<WorkerParameters>(relaxed = true) {
            every { inputData } returns Data.EMPTY
            every { tags } returns emptySet()
        }

    private val mangaRepository = mockk<MangaRepository>(relaxed = true)
    private val trackRepository = mockk<TrackRepository>(relaxed = true)
    private val mergeMangaRepository = mockk<MergeMangaRepository>()
    private val mangaDex = mockk<MangaDex>()
    private val sourceManager = mockk<SourceManager>()
    private val trackManager = mockk<TrackManager>(relaxed = true)
    private val loginHelper = mockk<MangaDexLoginHelper>(relaxed = true)
    private val libraryPreferences = mockk<LibraryPreferences>(relaxed = true)
    private val gate = LibraryRepairGate(context, showToast = {})

    private val jobRunning = CompletableDeferred<Unit>()
    private val finishJob = CompletableDeferred<Unit>()
    private val libraryReads = AtomicInteger(0)

    private var libraryRows = emptyList<LibraryManga>()
    private var restrictions = emptySet<String>()

    @BeforeEach
    fun setup() {
        stubWorkManagerAndNotifications()
        stubPreferences()
        stubRepositoriesAndSource()
        registerInjektSingletons()
    }

    private fun stubWorkManagerAndNotifications() {
        mockkObject(WorkManager.Companion)
        every { WorkManager.getInstance(any<Context>()) } returns workManager
        val running = mockk<WorkInfo> { every { state } returns WorkInfo.State.RUNNING }
        every { workManager.getWorkInfosByTag(LibraryUpdateJob.TAG) } returns
            mockk<ListenableFuture<List<WorkInfo>>> { every { get() } returns listOf(running) }

        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        coEvery { any<CoroutineWorker>().tryToSetForeground() } just runs
        mockkConstructor(LibraryUpdateNotifier::class)
        every {
            anyConstructed<LibraryUpdateNotifier>().showProgressNotification(any(), any(), any())
        } just runs
        every { anyConstructed<LibraryUpdateNotifier>().cancelProgressNotification() } just runs
        mockkObject(Notifications)
        every { Notifications.isNotificationChannelEnabled(any(), any()) } returns false
    }

    private fun stubPreferences() {
        every { libraryPreferences.autoUpdateMangaRestrictions().get() } answers { restrictions }
        every { libraryPreferences.whichCategoriesToUpdate().get() } returns emptySet()
        every { libraryPreferences.whichCategoriesToExclude().get() } returns emptySet()
        every { libraryPreferences.skipMangaMetadataDuringUpdate().get() } returns false
        every { libraryPreferences.updateCovers().get() } returns false
        every { libraryPreferences.prioritizeLibraryUpdates().get() } returns false
    }

    private fun stubRepositoriesAndSource() {
        coEvery { trackRepository.getAllTracks() } returns emptyList()
        coEvery { trackRepository.getTracksForManga(any()) } returns emptyList()
        coEvery { mergeMangaRepository.getMergeMangaList(any<Long>()) } returns emptyList()
        every { sourceManager.mangaDex } returns mangaDex
        coEvery { mangaDex.fetchMangaAndChapterDetails(any(), any()) } returns
            Ok(
                MangaDetailChapterInformation(
                    // A new title from the site would rename the manga's folders
                    SManga.create().apply { title = "" },
                    sChapters = emptyList(),
                ),
            )

        // The job's own read at the start of doWork waits here, with the job already running. The
        // read for the refreshed section comes after it.
        coEvery { mangaRepository.getLibraryList() } coAnswers
            {
                if (libraryReads.getAndIncrement() == 0) {
                    jobRunning.complete(Unit)
                    finishJob.await()
                    emptyList()
                } else {
                    libraryRows
                }
            }
    }

    private fun registerInjektSingletons() {
        val mangaDexPreferences =
            mockk<MangaDexPreferences>(relaxed = true) {
                every { blockedGroups().get() } returns emptySet()
                every { blockedUploaders().get() } returns emptySet()
                every { readingSync().get() } returns false
            }
        val preferences =
            mockk<PreferencesHelper>(relaxed = true) {
                every { downloadNewChapters().get() } returns false
                every { deleteRemovedChapters().get() } returns 0
            }

        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(trackRepository)
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(mangaDexPreferences)
        Injekt.addSingleton(preferences)
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(mockk<CategoryRepository>(relaxed = true))
        Injekt.addSingleton(mockk<ChapterRepository>())
        Injekt.addSingleton(mockk<MangaUseCases>(relaxed = true))
        Injekt.addSingleton(loginHelper)
        Injekt.addSingleton(ShouldUpdateMangaUseCase(trackManager))
        Injekt.addSingleton(gate)
    }

    @AfterEach
    fun tearDown() {
        finishJob.complete(Unit)
        unmockkAll()
    }

    @Test
    fun `refreshing a section during an update writes its rows back with their stored fields`() =
        duringRunningUpdate {
            val row =
                libraryRow(2).apply {
                    source = MANGADEX_SOURCE
                    date_added = 1_790_013_813_030L
                    viewer_flags = 1
                    chapter_flags = 4353
                    follow_status = FollowStatus.COMPLETED
                    filtered_scanlators = "Group A"
                    filtered_language = "fr"
                    dynamic_cover = "https://example.org/cover.png"
                    user_title = "My title"
                }
            libraryRows = listOf(row)

            refreshSection(row)

            val written = slot<Manga>()
            coVerify(timeout = WAIT_MILLIS) { mangaRepository.updateManga(capture(written)) }
            assertEquals(MANGADEX_SOURCE, written.captured.source)
            assertEquals(1_790_013_813_030L, written.captured.date_added)
            assertEquals(1, written.captured.viewer_flags)
            assertEquals(4353, written.captured.chapter_flags)
            assertEquals(FollowStatus.COMPLETED, written.captured.follow_status)
            assertEquals("Group A", written.captured.filtered_scanlators)
            assertEquals("fr", written.captured.filtered_language)
            assertEquals("https://example.org/cover.png", written.captured.dynamic_cover)
            assertEquals("My title", written.captured.user_title)
        }

    @Test
    fun `refreshing a section during an update leaves the rest of the library alone`() =
        duringRunningUpdate {
            val outside = libraryRow(1)
            val inSection = libraryRow(2)
            libraryRows = listOf(outside, inSection)

            refreshSection(inSection)

            coVerify(timeout = WAIT_MILLIS) { mangaRepository.updateManga(match { it.id == 2L }) }
            coVerify(exactly = 0) {
                mangaDex.fetchMangaAndChapterDetails(match { it.url == outside.url }, any())
            }
        }

    @Test
    fun `refreshing a section during an update skips what the restrictions exclude`() =
        duringRunningUpdate {
            restrictions = setOf(LibraryPreferences.MANGA_NOT_COMPLETED)
            val completed = libraryRow(1).apply { status = SManga.COMPLETED }
            val ongoing = libraryRow(2).apply { status = SManga.ONGOING }
            libraryRows = listOf(completed, ongoing)

            refreshSection(completed, ongoing)

            coVerify(timeout = WAIT_MILLIS) { mangaRepository.updateManga(match { it.id == 2L }) }
            coVerify(exactly = 0) {
                mangaDex.fetchMangaAndChapterDetails(match { it.url == completed.url }, any())
            }
        }

    @Test
    fun `refreshing a section with no update running starts a job for just its rows`() =
        runBlocking<Unit> {
            every { workManager.getWorkInfosByTag(LibraryUpdateJob.TAG) } returns
                mockk<ListenableFuture<List<WorkInfo>>> { every { get() } returns emptyList() }

            refreshSection(libraryRow(2), libraryRow(3))

            verify { libraryPreferences.libraryUpdateIds().set("2||3") }
            val request = slot<OneTimeWorkRequest>()
            verify { workManager.enqueueUniqueWork(any<String>(), any(), capture(request)) }
            val input = request.captured.workSpec.input
            assertTrue(input.getBoolean(LibraryUpdateJob.KEY_MANGA_LIST, false))
            // doWork filters by this category when it is set, and a section is not a category
            assertEquals(-1, input.getInt(LibraryUpdateJob.KEY_CATEGORY, -1))
        }

    @Test
    fun `ids with no category join a running update`() = duringRunningUpdate {
        libraryRows = listOf(libraryRow(2))

        LibraryUpdateJob.startNow(context, mangaIdsToUse = listOf(2L))

        coVerify(timeout = WAIT_MILLIS) { mangaRepository.updateManga(match { it.id == 2L }) }
    }

    @Test
    fun `refreshing a section with no manga starts no job`() =
        runBlocking<Unit> {
            every { workManager.getWorkInfosByTag(LibraryUpdateJob.TAG) } returns
                mockk<ListenableFuture<List<WorkInfo>>> { every { get() } returns emptyList() }

            val started = LibraryUpdateJob.startNow(context, section, mangaIdsToUse = emptyList())

            assertFalse(started)
            verify(exactly = 0) { libraryPreferences.libraryUpdateIds().set(any()) }
            verify(exactly = 0) {
                workManager.enqueueUniqueWork(any<String>(), any(), any<OneTimeWorkRequest>())
            }
        }

    @Test
    fun `a job started with no saved ids updates nothing and succeeds`() =
        runBlocking<Unit> {
            every { workerParams.inputData } returns
                Data.Builder().putBoolean(LibraryUpdateJob.KEY_MANGA_LIST, true).build()
            every { libraryPreferences.libraryUpdateIds().get() } returns ""
            finishJob.complete(Unit)

            val result = LibraryUpdateJob(context, workerParams).doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            coVerify(exactly = 0) { mangaRepository.updateManga(any()) }
        }

    @Test
    fun `a cancelled update does not report the title it was loading as failed`() =
        runBlocking<Unit> {
            // Given
            val row = libraryRow(2)
            coEvery { mangaRepository.getLibraryList() } returns listOf(row)
            coEvery { mergeMangaRepository.getMergeMangaList(any<Long>()) } returns
                listOf(MergeMangaImpl(mangaId = 2, url = "/1", mergeType = MergeType.ProjectSuki))
            val projectSuki = mockk<ProjectSuki>()
            every { sourceManager.projectSuki } returns projectSuki
            val loading = CompletableDeferred<Unit>()
            coEvery { projectSuki.fetchChapters(any()) } coAnswers
                {
                    // Project Suki reports its own cancellation as an error
                    try {
                        loading.complete(Unit)
                        awaitCancellation()
                    } catch (e: CancellationException) {
                        Err(ResultError.Generic(e.message.orEmpty()))
                    }
                }
            every { Notifications.isNotificationChannelEnabled(any(), any()) } returns true
            every {
                anyConstructed<LibraryUpdateNotifier>().showUpdateErrorNotification(any(), any())
            } just runs

            // When
            val update = launch(Dispatchers.IO) { LibraryUpdateJob(context, workerParams).doWork() }
            withTimeout(WAIT_MILLIS) { loading.await() }
            withTimeout(WAIT_MILLIS) { update.cancelAndJoin() }

            // Then
            verify(exactly = 0) {
                anyConstructed<LibraryUpdateNotifier>().showUpdateErrorNotification(any(), any())
            }
        }

    @Test
    fun `a title gets its new chapters although the request for its MDList status fails`() =
        runBlocking<Unit> {
            // Given
            coEvery { mangaRepository.getLibraryList() } returns listOf(libraryRow(2))
            val chapter =
                SChapter.create().apply {
                    url = "/chapter/1"
                    name = "Ch.1"
                }
            coEvery { mangaDex.fetchMangaAndChapterDetails(any(), any()) } returns
                Ok(
                    MangaDetailChapterInformation(
                        SManga.create().apply { title = "" },
                        sChapters = listOf(chapter),
                    ),
                )
            every { loginHelper.isLoggedIn() } returns true
            val track = Track.create(TrackManager.MDLIST)
            every { trackManager.mdList.createInitialTracker(any()) } returns track
            coEvery { trackManager.mdList.bind(track) } throws
                Exception("error trying to get tracking info")
            Injekt.addSingleton(mockk<AppDatabase>())
            Injekt.addSingleton(
                mockk<StatusHandler> {
                    coEvery { fetchReadingStatusForAllManga() } returns Ok(emptyMap())
                },
            )
            every { Notifications.isNotificationChannelEnabled(any(), any()) } returns true
            every {
                anyConstructed<LibraryUpdateNotifier>().showUpdateErrorNotification(any(), any())
            } just runs
            val synced = mutableListOf<List<SChapter>>()

            // When
            mockkStatic(::syncChaptersWithSource) {
                coEvery {
                    syncChaptersWithSource(
                        any(),
                        any(),
                        any(),
                        capture(synced),
                        any(),
                        any(),
                        any(),
                    )
                } returns (emptyList<Chapter>() to emptyList())
                LibraryUpdateJob(context, workerParams).doWork()
            }

            // Then
            assertEquals(listOf(listOf(chapter)), synced)
            coVerify { trackRepository.insertTrack(track) }
            verify(exactly = 0) {
                anyConstructed<LibraryUpdateNotifier>().showUpdateErrorNotification(any(), any())
            }
        }

    @Test
    fun `given the repair runs when doWork then it returns retry`() =
        runBlocking<Unit> {
            gate.tryAcquire()
            finishJob.complete(Unit)

            val result = runCatching { LibraryUpdateJob(context, workerParams).doWork() }

            assertEquals(ListenableWorker.Result.retry(), result.getOrNull())
            coVerify(exactly = 0) { mangaRepository.getLibraryList() }
        }

    @Test
    fun `given the repair runs when startNow then it returns false and enqueues nothing`() =
        runBlocking<Unit> {
            gate.tryAcquire()
            every { workManager.getWorkInfosByTag(LibraryUpdateJob.TAG) } returns
                mockk<ListenableFuture<List<WorkInfo>>> { every { get() } returns emptyList() }

            val started = LibraryUpdateJob.startNow(context)

            assertFalse(started)
            verify(exactly = 0) {
                workManager.enqueueUniqueWork(any<String>(), any(), any<OneTimeWorkRequest>())
            }
        }

    private fun duringRunningUpdate(block: suspend () -> Unit) = runBlocking {
        val job = LibraryUpdateJob(context, workerParams)
        val work = async(Dispatchers.IO) { job.doWork() }
        withTimeout(WAIT_MILLIS) { jobRunning.await() }
        try {
            block()
        } finally {
            finishJob.complete(Unit)
            withTimeout(WAIT_MILLIS) { work.await() }
        }
        Unit
    }

    private suspend fun refreshSection(vararg rows: LibraryManga) {
        LibraryUpdateJob.startNow(context, section, mangaIdsToUse = rows.mapNotNull { it.id })
    }

    private fun libraryRow(id: Long) =
        LibraryManga().apply {
            this.id = id
            url = "/title/00000000-0000-4000-8000-00000000000$id"
            title = "Title $id"
            favorite = true
            initialized = true
        }

    private companion object {
        const val WAIT_MILLIS = 20_000L
        const val MANGADEX_SOURCE = 2499283573021220255L
        val section = Category.create("Completed").apply { id = 3 }
    }
}
