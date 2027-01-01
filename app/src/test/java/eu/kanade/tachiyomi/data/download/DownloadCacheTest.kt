package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.source.SourceManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.constants.Constants.TMP_DIR_SUFFIX
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class DownloadCacheTest {

    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherExtension = MainDispatcherExtension(testDispatcher)

    private lateinit var provider: DownloadProvider
    private lateinit var sourceManager: SourceManager
    private lateinit var storageManager: StorageManager
    private lateinit var mangaRepository: MangaRepository

    /** The row after a change gave it the name of its download folder as its title. */
    private val renamedManga = Manga.create("/manga/123", "Sample Manga").apply { id = 123L }

    @BeforeEach
    fun setup() {
        provider = mockk(relaxed = true)
        sourceManager = mockk(relaxed = true)
        storageManager = mockk(relaxed = true)
        mangaRepository = mockk(relaxed = true)

        every { storageManager.baseDirChanges } returns MutableSharedFlow()
        every { storageManager.getDownloadsDirectory() } returns null

        Injekt.addSingleton(storageManager)
        Injekt.addSingleton(mangaRepository)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `isReindexing prevents renew from executing`() =
        runTest(testDispatcher) {
            val cache = DownloadCache(provider, sourceManager, storageManager)
            cache.isReindexing.set(true)

            cache.forceRenewCache()

            assertTrue(cache.isReindexing.get())
            cache.scope.cancel()
        }

    @Test
    fun `cancelRenewJob completes non-cancellably even when caller coroutine is cancelled`() =
        runTest(testDispatcher) {
            val cache = DownloadCache(provider, sourceManager, storageManager)

            val started = CompletableDeferred<Unit>()
            val jobCancelled = CompletableDeferred<Boolean>()
            val callerJob =
                launch(Dispatchers.Default) {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        try {
                            cache.cancelRenewJob()
                            jobCancelled.complete(true)
                        } catch (e: Exception) {
                            jobCancelled.complete(false)
                        }
                    }
                }

            started.await()
            callerJob.cancelAndJoin()

            val completed = jobCancelled.await()
            assertTrue(completed)
            cache.scope.cancel()
        }

    @Test
    fun `cancelRenewJob when no renewJob exists completes cleanly`() =
        runTest(testDispatcher) {
            val cache = DownloadCache(provider, sourceManager, storageManager)

            cache.cancelRenewJob()

            cache.scope.cancel()
        }

    @Test
    fun `renewCache without downloads directory invokes progress callback with zeros`() =
        runTest(testDispatcher) {
            val cache = DownloadCache(provider, sourceManager, storageManager)
            every { storageManager.getDownloadsDirectory() } returns null

            var progressCalled = false
            cache.renewCache { progress, total, title ->
                assertEquals(0, progress)
                assertEquals(0, total)
                assertNull(title)
                progressCalled = true
            }

            assertTrue(progressCalled)
            cache.scope.cancel()
        }

    @Test
    fun `renewCache without source directory invokes progress callback with zeros`() =
        runTest(testDispatcher) {
            val cache = DownloadCache(provider, sourceManager, storageManager)
            val downloadsDir: UniFile = mockk(relaxed = true)
            every { downloadsDir.listFiles() } returns emptyArray()
            every { storageManager.getDownloadsDirectory() } returns downloadsDir
            every { provider.getSourceDirName() } returns "MangaDex"

            var progressCalled = false
            cache.renewCache { progress, total, title ->
                assertEquals(0, progress)
                assertEquals(0, total)
                assertNull(title)
                progressCalled = true
            }

            assertTrue(progressCalled)
            cache.scope.cancel()
        }

    @Test
    fun `renewCache populates cache and emits changes flow`() =
        runTest(testDispatcher) {
            val mangaId = 123L
            val manga = Manga.create("/manga/123", "Sample Manga").apply { id = mangaId }
            coEvery { mangaRepository.getMangaList() } returns listOf(manga)

            val rootDownloadsDir = mockk<UniFile>(relaxed = true)
            val sourceDir = mockk<UniFile>(relaxed = true)
            val mangaDir = mockk<UniFile>(relaxed = true)
            val chapterFile1 = mockk<UniFile>(relaxed = true)
            val chapterFile2 = mockk<UniFile>(relaxed = true)

            every { provider.getSourceDirName() } returns "MangaDex"
            every { rootDownloadsDir.listFiles() } returns arrayOf(sourceDir)
            every { sourceDir.name } returns "MangaDex"
            every { sourceDir.listFiles() } returns arrayOf(mangaDir)
            every { mangaDir.name } returns "Sample Manga"
            every { mangaDir.isDirectory } returns true
            every { chapterFile1.name } returns "Ch. 1 - 01234567-89ab-cdef-0123-456789abcdef.cbz"
            every { chapterFile2.name } returns "Ch. 2.cbz"
            every { mangaDir.listFiles() } returns arrayOf(chapterFile1, chapterFile2)
            every { storageManager.getDownloadsDirectory() } returns rootDownloadsDir

            val cache = DownloadCache(provider, sourceManager, storageManager)
            cache.cancelRenewJob()

            val changesEmitted = CompletableDeferred<Unit>()
            val changesJob =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    cache.changes.collect { changesEmitted.complete(Unit) }
                }

            val progressUpdates = mutableListOf<Int>()
            cache.renewCache { progress, total, _ -> progressUpdates.add(progress) }
            testScheduler.advanceUntilIdle()

            assertEquals(2, cache.getDownloadCount(manga))
            assertTrue(progressUpdates.isNotEmpty())
            assertTrue(changesEmitted.isCompleted)

            changesJob.cancel()
            cache.scope.cancel()
        }

    @Test
    fun `isChapterDownloaded with skipCache delegates directly to provider findChapterDir`() {
        val cache = DownloadCache(provider, sourceManager, storageManager)
        val chapter: Chapter = mockk(relaxed = true)
        val manga: Manga = mockk(relaxed = true)
        val mockChapterDir = mockk<UniFile>()

        every { provider.findChapterDir(chapter, manga) } returns mockChapterDir

        val result = cache.isChapterDownloaded(chapter, manga, skipCache = true)

        assertTrue(result)
        verify(exactly = 1) { provider.findChapterDir(chapter, manga) }
        cache.scope.cancel()
    }

    @Test
    fun `isChapterDownloaded with skipCache returns false when chapter directory not found`() {
        val cache = DownloadCache(provider, sourceManager, storageManager)
        val chapter: Chapter = mockk(relaxed = true)
        val manga: Manga = mockk(relaxed = true)

        every { provider.findChapterDir(chapter, manga) } returns null

        val result = cache.isChapterDownloaded(chapter, manga, skipCache = true)

        assertFalse(result)
        verify(exactly = 1) { provider.findChapterDir(chapter, manga) }
        cache.scope.cancel()
    }

    @Test
    fun `renewCache skips the temp files of an unfinished download`() =
        runTest(testDispatcher) {
            val manga = Manga.create("/manga/123", "Sample Manga").apply { id = 123L }
            coEvery { mangaRepository.getMangaList() } returns listOf(manga)

            val rootDownloadsDir = mockk<UniFile>(relaxed = true)
            val sourceDir = mockk<UniFile>(relaxed = true)
            val mangaDir = mangaDirWithUnfinishedDownload()

            every { provider.getSourceDirName() } returns "MangaDex"
            every { rootDownloadsDir.listFiles() } returns arrayOf(sourceDir)
            every { sourceDir.name } returns "MangaDex"
            every { sourceDir.listFiles() } returns arrayOf(mangaDir)
            every { storageManager.getDownloadsDirectory() } returns rootDownloadsDir

            val cache = DownloadCache(provider, sourceManager, storageManager)
            cache.cancelRenewJob()
            cache.renewCache()

            assertEquals(1, cache.getDownloadCount(manga))
            assertTrue(cache.isChapterDownloaded(chapter(FINISHED_UUID), manga, skipCache = false))
            assertFalse(
                cache.isChapterDownloaded(chapter(UNFINISHED_UUID), manga, skipCache = false),
            )
            cache.scope.cancel()
        }

    @Test
    fun `renewCache populates cache for every manga when multiple manga share the same title`() =
        runTest(testDispatcher) {
            val manga = Manga.create("/manga/123", "Sample Manga").apply { id = 123L }
            val sameTitleManga = Manga.create("/manga/456", "Sample Manga").apply { id = 456L }
            coEvery { mangaRepository.getMangaList() } returns listOf(manga, sameTitleManga)

            val rootDownloadsDir = mockk<UniFile>(relaxed = true)
            val sourceDir = mockk<UniFile>(relaxed = true)
            val mangaDir =
                mangaDirWithFiles(
                    "Ch. 1 - $FINISHED_UUID.cbz",
                    "Ch. 1 - $SAME_TITLE_MANGA_UUID.cbz",
                )

            every { provider.getSourceDirName() } returns "MangaDex"
            every { rootDownloadsDir.listFiles() } returns arrayOf(sourceDir)
            every { sourceDir.name } returns "MangaDex"
            every { sourceDir.listFiles() } returns arrayOf(mangaDir)
            every { storageManager.getDownloadsDirectory() } returns rootDownloadsDir

            val cache = DownloadCache(provider, sourceManager, storageManager)
            cache.cancelRenewJob()
            cache.renewCache()

            assertTrue(cache.isChapterDownloaded(chapter(FINISHED_UUID), manga, skipCache = false))
            assertTrue(
                cache.isChapterDownloaded(
                    chapter(SAME_TITLE_MANGA_UUID),
                    sameTitleManga,
                    skipCache = false,
                ),
            )
            cache.scope.cancel()
        }

    @Test
    fun `updateManga skips the temp files of an unfinished download`() {
        val manga = Manga.create("/manga/123", "Sample Manga").apply { id = 123L }
        val mangaDir = mangaDirWithUnfinishedDownload()
        every { provider.findMangaDir(manga) } returns mangaDir

        val cache = DownloadCache(provider, sourceManager, storageManager)
        cache.updateManga(manga)

        assertEquals(1, cache.getDownloadCount(manga))
        assertTrue(cache.isChapterDownloaded(chapter(FINISHED_UUID), manga, skipCache = false))
        assertFalse(cache.isChapterDownloaded(chapter(UNFINISHED_UUID), manga, skipCache = false))
        cache.scope.cancel()
    }

    @Test
    fun `forceRenewCache during a renew renews again when that renew ends`() =
        runTest(testDispatcher) {
            val firstReadStarted = CompletableDeferred<Unit>()
            val releaseFirstRead = CompletableDeferred<Unit>()
            val rowReads = titleChangesAfterFirstRead(releaseFirstRead, firstReadStarted)
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = DownloadCache(provider, sourceManager, storageManager)
            val renewsDone = Channel<Unit>(Channel.UNLIMITED)
            val changesJob =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    cache.changes.collect { renewsDone.trySend(Unit) }
                }
            awaitReal { firstReadStarted.await() }

            // The renew in progress read the rows before the change that asks for this renew
            cache.forceRenewCache()
            releaseFirstRead.complete(Unit)

            assertNotNull(
                awaitReal { repeat(2) { renewsDone.receive() } },
                "No renew ran after the forced one",
            )
            assertEquals(1, cache.getDownloadCount(renamedManga))
            assertEquals(2, rowReads.get())

            changesJob.cancel()
            cache.scope.cancel()
        }

    @Test
    fun `forceRenewCache during a reindex renews at the first lookup after it`() =
        runTest(testDispatcher) {
            val releaseFirstRead = CompletableDeferred<Unit>()
            val rowReads = titleChangesAfterFirstRead(releaseFirstRead)
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = DownloadCache(provider, sourceManager, storageManager)
            val renewsDone = Channel<Unit>(Channel.UNLIMITED)
            val changesJob =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    cache.changes.collect { renewsDone.trySend(Unit) }
                }
            releaseFirstRead.complete(Unit)
            assertNotNull(awaitReal { renewsDone.receive() })

            // DownloadManager.reindexDownloads sets the flag around its own scan
            cache.isReindexing.set(true)
            cache.forceRenewCache()
            cache.isReindexing.set(false)
            cache.getDownloadCount(renamedManga)

            assertNotNull(awaitReal { renewsDone.receive() }, "No renew ran after the reindex")
            assertEquals(1, cache.getDownloadCount(renamedManga))
            assertEquals(2, rowReads.get())

            changesJob.cancel()
            cache.scope.cancel()
        }

    @Test
    fun `forceRenewCache before a cancelled renew renews at the next lookup`() =
        runTest(testDispatcher) {
            val releaseFirstRead = CompletableDeferred<Unit>()
            val secondReadStarted = CompletableDeferred<Unit>()
            val rowReads = AtomicInteger(0)
            // The second read stops only at a cancel
            coEvery { mangaRepository.getMangaList() } coAnswers
                {
                    when (rowReads.incrementAndGet()) {
                        1 -> releaseFirstRead.await()
                        2 -> {
                            secondReadStarted.complete(Unit)
                            awaitCancellation()
                        }
                    }
                    listOf(renamedManga)
                }
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = DownloadCache(provider, sourceManager, storageManager)
            val renewsDone = Channel<Unit>(Channel.UNLIMITED)
            val changesJob =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    cache.changes.collect { renewsDone.trySend(Unit) }
                }
            releaseFirstRead.complete(Unit)
            // After this renew, the hourly check does not start a renew at the lookup below
            assertNotNull(awaitReal { renewsDone.receive() })

            cache.forceRenewCache()
            awaitReal { secondReadStarted.await() }
            cache.forceRenewCache()
            // A cancel outside a reindex, so the reindex flag does not stop a new renew
            cache.cancelRenewJob()

            assertNull(
                awaitReal(timeoutMillis = 500) { renewsDone.receive() },
                "A renew started when the renew was cancelled",
            )
            assertEquals(2, rowReads.get())

            cache.getDownloadCount(renamedManga)

            assertNotNull(awaitReal { renewsDone.receive() }, "No renew ran at the lookup")
            assertEquals(3, rowReads.get())

            changesJob.cancel()
            cache.scope.cancel()
        }

    @Test
    fun `a download that finishes during a scan stays in the cache`() =
        runTest(testDispatcher) {
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = scanWithChange { addChapter("Ch. 2 - $UNFINISHED_UUID", renamedManga) }

            assertEquals(2, cache.getDownloadCount(renamedManga))
            cache.scope.cancel()
        }

    @Test
    fun `a chapter deleted during a scan does not come back`() =
        runTest(testDispatcher) {
            val deleted = chapter(FINISHED_UUID)
            mockDownloadsDir(
                mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz", "Ch. 2 - $UNFINISHED_UUID.cbz"),
            )

            val cache = scanWithChange { removeChapters(listOf(deleted), renamedManga) }

            assertFalse(cache.isChapterDownloaded(deleted, renamedManga, skipCache = false))
            assertEquals(1, cache.getDownloadCount(renamedManga))
            cache.scope.cancel()
        }

    @Test
    fun `a chapter deleted and downloaded again during a scan stays downloaded`() =
        runTest(testDispatcher) {
            val chapter = chapter(UNFINISHED_UUID)
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = scanWithChange {
                removeChapters(listOf(chapter), renamedManga)
                addChapter("Ch. 2 - $UNFINISHED_UUID", renamedManga)
            }

            assertTrue(cache.isChapterDownloaded(chapter, renamedManga, skipCache = false))
            cache.scope.cancel()
        }

    @Test
    fun `a merged chapter renamed during a scan stays downloaded`() =
        runTest(testDispatcher) {
            every { provider.getValidChapterDirNames(any()) } answers
                {
                    listOf("Toonily_${firstArg<Chapter>().name}")
                }
            val chapter =
                Chapter.create().apply {
                    name = "Ch. 1"
                    scanlator = "Toonily"
                    url = "/chapter-1"
                }
            mockDownloadsDir(mangaDirWithFiles("Toonily_Ch. 1.cbz"))

            val cache = scanWithChange {
                // DownloadManager.renameChapter, and then the sync gives the row its new name
                removeChapters(listOf(chapter), renamedManga)
                addChapter("Toonily_Ch. 1 - Coffee.cbz", renamedManga)
                chapter.name = "Ch. 1 - Coffee"
            }

            assertTrue(cache.isChapterDownloaded(chapter, renamedManga, skipCache = false))
            assertEquals(1, cache.getDownloadCount(renamedManga))
            cache.scope.cancel()
        }

    @Test
    fun `a manga deleted during a scan does not come back`() =
        runTest(testDispatcher) {
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = scanWithChange { removeManga(renamedManga) }

            assertEquals(0, cache.getDownloadCount(renamedManga))
            cache.scope.cancel()
        }

    @Test
    fun `a folder read again during a scan keeps its new files`() =
        runTest(testDispatcher) {
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))
            every { provider.findMangaDir(renamedManga) } returns
                mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz", "Ch. 2 - $UNFINISHED_UUID.cbz")

            val cache = scanWithChange { updateManga(renamedManga) }

            assertEquals(2, cache.getDownloadCount(renamedManga))
            cache.scope.cancel()
        }

    @Test
    fun `a scan removes the files of a manga whose folder is gone`() =
        runTest(testDispatcher) {
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))
            val cache = scanWithChange {}
            assertEquals(1, cache.getDownloadCount(renamedManga))
            mockDownloadsDir(mockk(relaxed = true))

            cache.renewCache()

            assertEquals(0, cache.getDownloadCount(renamedManga))
            cache.scope.cancel()
        }

    @Test
    fun `a download that finishes during a reindex stays when a renew ran at its start`() =
        runTest(testDispatcher) {
            val renewStarted = CompletableDeferred<Unit>()
            val releaseRenew = CompletableDeferred<Unit>()
            titleChangesAfterFirstRead(releaseRenew, renewStarted)
            mockDownloadsDir(mangaDirWithFiles("Ch. 1 - $FINISHED_UUID.cbz"))

            val cache = DownloadCache(provider, sourceManager, storageManager)
            val scansDone = Channel<Unit>(Channel.UNLIMITED)
            val changesJob =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    cache.changes.collect { scansDone.trySend(Unit) }
                }
            awaitReal { renewStarted.await() }

            launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.renewCache { progress, _, _ ->
                    if (progress == 1) cache.addChapter("Ch. 2 - $UNFINISHED_UUID", renamedManga)
                }
            }
            releaseRenew.complete(Unit)

            assertNotNull(awaitReal { repeat(2) { scansDone.receive() } }, "A scan did not end")
            assertEquals(2, cache.getDownloadCount(renamedManga))

            changesJob.cancel()
            cache.scope.cancel()
        }

    @Test
    fun `removeChapters removes the file of a chapter renamed after the download`() {
        every { provider.findMangaDir(renamedManga) } returns
            mangaDirWithFiles("Old name - $FINISHED_UUID.cbz")
        val cache = DownloadCache(provider, sourceManager, storageManager)
        cache.updateManga(renamedManga)

        cache.removeChapters(listOf(chapter(FINISHED_UUID)), renamedManga)

        assertEquals(0, cache.getDownloadCount(renamedManga))
        cache.scope.cancel()
    }

    /**
     * Returns a cache after a scan. The [change] comes when the scan has read the folder of the
     * manga and has not ended.
     */
    private suspend fun scanWithChange(change: DownloadCache.() -> Unit): DownloadCache {
        coEvery { mangaRepository.getMangaList() } returns listOf(renamedManga)
        val cache = DownloadCache(provider, sourceManager, storageManager)
        cache.cancelRenewJob()
        cache.renewCache { progress, _, _ -> if (progress == 1) cache.change() }
        return cache
    }

    /**
     * Makes the first read of the manga rows signal [started], wait for [release] and return the
     * row with its old title. Later reads return [renamedManga], whose title matches the folder of
     * [mockDownloadsDir]. Returns the count of reads.
     */
    private fun titleChangesAfterFirstRead(
        release: CompletableDeferred<Unit>,
        started: CompletableDeferred<Unit> = CompletableDeferred(),
    ): AtomicInteger {
        val reads = AtomicInteger(0)
        coEvery { mangaRepository.getMangaList() } coAnswers
            {
                if (reads.incrementAndGet() == 1) {
                    started.complete(Unit)
                    release.await()
                    listOf(Manga.create("/manga/123", "Old Title").apply { id = 123L })
                } else {
                    listOf(renamedManga)
                }
            }
        return reads
    }

    /** Puts [mangaDir] in the MangaDex folder of the downloads directory. */
    private fun mockDownloadsDir(mangaDir: UniFile) {
        val rootDownloadsDir = mockk<UniFile>(relaxed = true)
        val sourceDir = mockk<UniFile>(relaxed = true)
        every { provider.getSourceDirName() } returns "MangaDex"
        every { rootDownloadsDir.listFiles() } returns arrayOf(sourceDir)
        every { sourceDir.name } returns "MangaDex"
        every { sourceDir.listFiles() } returns arrayOf(mangaDir)
        every { storageManager.getDownloadsDirectory() } returns rootDownloadsDir
    }

    /**
     * Waits up to [timeoutMillis] of real time for [block] and returns null at the timeout. The
     * cache renews on Dispatchers.IO, so the virtual time of runTest does not wait for it.
     */
    private suspend fun <T> awaitReal(timeoutMillis: Long = 5_000, block: suspend () -> T): T? =
        withContext(Dispatchers.Default) { withTimeoutOrNull(timeoutMillis) { block() } }

    /**
     * A manga folder with one finished cbz and the leftovers of a download whose zip step did not
     * finish: the page folder and the partial cbz.
     */
    private fun mangaDirWithUnfinishedDownload(): UniFile =
        mangaDirWithFiles(
            "Ch. 1 - $FINISHED_UUID.cbz",
            "Ch. 2 - $UNFINISHED_UUID$TMP_DIR_SUFFIX",
            "Ch. 2 - $UNFINISHED_UUID.cbz$TMP_DIR_SUFFIX",
        )

    /** A manga folder named "Sample Manga" that holds files with the given names. */
    private fun mangaDirWithFiles(vararg fileNames: String): UniFile {
        val mangaDir = mockk<UniFile>(relaxed = true)
        val files = fileNames.map { name ->
            mockk<UniFile>(relaxed = true) { every { this@mockk.name } returns name }
        }
        every { mangaDir.name } returns "Sample Manga"
        every { mangaDir.isDirectory } returns true
        every { mangaDir.listFiles() } returns files.toTypedArray()
        return mangaDir
    }

    private fun chapter(uuid: String): Chapter =
        Chapter.create().apply {
            name = "Ch. x"
            mangadex_chapter_id = uuid
            url = "/chapter/$uuid"
        }

    companion object {
        private const val FINISHED_UUID = "01234567-89ab-cdef-0123-456789abcdef"
        private const val UNFINISHED_UUID = "fedcba98-7654-3210-fedc-ba9876543210"
        private const val SAME_TITLE_MANGA_UUID = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
    }
}
