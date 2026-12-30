package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.SharedPreferences
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/**
 * Deleting a chapter or manga takes its download out of the queue and cancels it, but blocking work
 * such as zipping the pages keeps going and then fails on the deleted files.
 */
@ExtendWith(InjektResetExtension::class)
class DownloaderRemovedDownloadTest {

    private lateinit var downloader: Downloader
    private val downloaderThreads = DownloaderThreads()

    private val manga = Manga.create("/title/1", "Manga").apply { id = 1L }
    private val otherManga = Manga.create("/title/2", "Other manga").apply { id = 2L }

    private val blockingWorkStarted = CountDownLatch(1)
    private val blockingWorkFailed = CountDownLatch(1)
    private val errorReported = CountDownLatch(1)

    private val mangaDir =
        mockk<UniFile> {
            every { filePath } returns null
            every { createDirectory(any()) } returns mockk()
        }
    private var openMangaDir: () -> UniFile = { mangaDir }

    @BeforeEach
    fun setup() {
        registerInjektSingletons()
        stubJobsAndNotifier()
        downloader = createDownloader()
    }

    private fun registerInjektSingletons() {
        Injekt.addSingleton(LibraryRepairGate(mockk(relaxed = true), showToast = {}))
        Injekt.addSingleton<Json>(Json)
        Injekt.addSingleton(mockk<ChapterItemFilter>())
        Injekt.addSingleton(mockk<PreferencesHelper>())
        Injekt.addSingleton(
            mockk<MangaRepository> {
                coEvery { getMangaById(1L) } returns manga
                coEvery { getMangaById(2L) } returns otherManga
            },
        )
        Injekt.addSingleton(
            mockk<ChapterRepository> {
                coEvery { getChapterById(1L) } returns chapter(1)
                coEvery { getChapterById(2L) } returns chapter(2, otherManga)
            },
        )
        Injekt.addSingleton(
            mockk<MangaDetailsPreferences> {
                every { sortChapterOrder().get() } returns Manga.CHAPTER_SORTING_SOURCE
            },
        )
    }

    private fun stubJobsAndNotifier() {
        mockkObject(DownloadJob.Companion)
        every { DownloadJob.start(any()) } just runs
        every { DownloadJob.stop(any()) } just runs
        mockkObject(LibraryUpdateJob.Companion)
        every { LibraryUpdateJob.isRunning(any()) } returns false
        mockkConstructor(DownloadNotifier::class)
        every { anyConstructed<DownloadNotifier>().onPaused() } just runs
        every { anyConstructed<DownloadNotifier>().onComplete() } just runs
        every { anyConstructed<DownloadNotifier>().onError(any(), any(), any()) } answers
            {
                errorReported.countDown()
            }
    }

    private fun createDownloader(): Downloader {
        val activeDownloads =
            mockk<SharedPreferences>(relaxed = true) {
                every { all } returns emptyMap<String, Any>()
            }
        val context =
            mockk<Context>(relaxed = true) {
                every { getSharedPreferences(any(), any()) } returns activeDownloads
            }
        val provider =
            mockk<DownloadProvider> {
                every { findMangaDir(any()) } returns null
                every { chapterDirDoesNotExist(any(), any()) } returns true
                every { getMangaDir(manga) } answers { openMangaDir() }
                every { getMangaDir(otherManga) } returns mangaDir
                every { getChapterDirName(any()) } returns "Ch.1"
            }
        val source =
            mockk<MangaDex> {
                coEvery { getPageList(any()) } coAnswers
                    {
                        blockingWorkStarted.countDown()
                        try {
                            awaitCancellation()
                        } finally {
                            // Like the zip, the work fails with its own error after the cancel.
                            blockingWorkFailed.countDown()
                            throw IllegalArgumentException("invalid entry size")
                        }
                    }
            }
        val sourceManager = mockk<SourceManager> { every { mangaDex } returns source }
        return Downloader(context, provider, mockk(), sourceManager, downloaderThreads.dispatcher)
    }

    @AfterEach
    fun tearDown() {
        downloader.pause()
        downloaderThreads.awaitEnd()
        unmockkAll()
    }

    @Test
    fun `a removed download that fails afterwards reports no error`() {
        downloader.queueChapters(manga, listOf(chapter(1)), autoStart = true)
        val download = downloader.queueState.value.single()
        downloader.start()
        check(blockingWorkStarted.await(10, TimeUnit.SECONDS)) { "the download did not start" }

        downloader.removeFromQueueAndRestart(listOf(chapter(1)))

        check(blockingWorkFailed.await(10, TimeUnit.SECONDS)) { "the blocking work did not end" }
        // An error is reported on the download's thread right after the failure.
        assertFalse(errorReported.await(1, TimeUnit.SECONDS))
        assertEquals(Download.State.NOT_DOWNLOADED, download.status)
    }

    @Test
    fun `a removed download that finds no folder afterwards keeps the other downloads running`() {
        removeWhileFolderOpens { throw Exception("invalid download location") }

        assertFalse(errorReported.await(1, TimeUnit.SECONDS))
        assertTrue(downloader.isRunning)
    }

    @Test
    fun `a removed download that cannot create its folder afterwards reports no error`() {
        val deletedMangaDir =
            mockk<UniFile> {
                every { filePath } returns null
                every { createDirectory(any()) } returns null
            }

        removeWhileFolderOpens { deletedMangaDir }

        assertFalse(errorReported.await(1, TimeUnit.SECONDS))
        assertTrue(downloader.isRunning)
    }

    /**
     * Removes the download of [manga] while its folder opens, then [result] is the folder. A
     * download of [otherManga] is in the queue too.
     */
    private fun removeWhileFolderOpens(result: () -> UniFile) {
        val folderOpens = CountDownLatch(1)
        val removed = CountDownLatch(1)
        openMangaDir = {
            folderOpens.countDown()
            check(removed.await(10, TimeUnit.SECONDS)) { "the download was not removed" }
            result()
        }
        downloader.queueChapters(manga, listOf(chapter(1)), autoStart = true)
        downloader.queueChapters(otherManga, listOf(chapter(2, otherManga)), autoStart = true)
        downloader.start()
        check(folderOpens.await(10, TimeUnit.SECONDS)) { "the download did not start" }

        downloader.removeFromQueueAndRestart(manga)
        removed.countDown()
    }

    private fun chapter(id: Long, manga: Manga = this.manga): Chapter =
        Chapter.create().apply {
            this.id = id
            manga_id = manga.id
            url = "/chapter/$id"
            name = "Ch.$id"
        }
}
