package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.text.TextUtils
import android.webkit.MimeTypeMap
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.system.ImageUtil
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.spyk
import io.mockk.unmockkAll
import java.io.File
import java.io.InputStream
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.nekomanga.constants.Constants.TMP_DIR_SUFFIX
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/** Downloads with the setting "Split tall images while downloading". */
@ExtendWith(InjektResetExtension::class)
class DownloaderSplitTallImagesTest {

    @TempDir lateinit var folder: File

    private lateinit var downloader: Downloader
    private val downloaderThreads = DownloaderThreads()

    private lateinit var chapterDir: File
    private lateinit var tmpDir: File

    private val manga = Manga.create("/title/1", "Manga").apply { id = 1L }

    private var splitTallImages = true
    private var pages = emptyList<Page>()

    @BeforeEach
    fun setup() {
        val mangaDir = folder.resolve("manga").apply { mkdirs() }
        chapterDir = File(mangaDir, CHAPTER_DIR)
        tmpDir = File(mangaDir, CHAPTER_DIR + TMP_DIR_SUFFIX).apply { mkdir() }

        registerInjektSingletons()
        stubJobsAndNotifier()
        stubAndroidAndImageStatics()
        downloader = createDownloader()
    }

    private fun registerInjektSingletons() {
        Injekt.addSingleton(LibraryRepairGate(mockk(relaxed = true), showToast = {}))
        Injekt.addSingleton<Json>(Json)
        Injekt.addSingleton(mockk<ChapterItemFilter>())
        Injekt.addSingleton(
            mockk<PreferencesHelper> { every { saveChaptersAsCBZ().get() } returns false },
        )
        Injekt.addSingleton(
            mockk<ReaderPreferences> {
                every { splitTallImagesDownload().get() } answers { splitTallImages }
            },
        )
        Injekt.addSingleton(mockk<ChapterCache> { every { isImageInCache(any()) } returns false })
        Injekt.addSingleton(mockk<MangaRepository> { coEvery { getMangaById(1L) } returns manga })
        Injekt.addSingleton(
            mockk<ChapterRepository> { coEvery { getChapterById(1L) } returns chapter },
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
        every { anyConstructed<DownloadNotifier>().onProgressChange(any()) } just runs
        every { anyConstructed<DownloadNotifier>().onPaused() } just runs
        every { anyConstructed<DownloadNotifier>().onComplete() } just runs
        every { anyConstructed<DownloadNotifier>().onError(any(), any(), any()) } just runs
    }

    private fun stubAndroidAndImageStatics() {
        // UniFile's RawFile checks names with TextUtils and builds its uri with Uri.fromFile, and
        // the android.jar stubs run neither.
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }
        mockkStatic(Uri::class)
        every { Uri.fromFile(any()) } returns mockk(relaxed = true)
        mockkStatic(MimeTypeMap::class)
        every { MimeTypeMap.getSingleton() } returns
            mockk { every { getExtensionFromMimeType(any()) } returns "png" }

        // The image decoder and the bitmaps are native, so each page is a tall image with 2 parts.
        mockkObject(ImageUtil)
        every { ImageUtil.findImageType(any<InputStream>()) } returns ImageUtil.ImageType.PNG
        every { ImageUtil.splitTallImage(any(), any(), any()) } answers
            {
                val dir = firstArg<UniFile>()
                val image = secondArg<UniFile>()
                val name = thirdArg<String>()
                val content = image.openInputStream().use { it.readBytes() }
                for (part in 1..2) {
                    dir.createFile("${name}__00$part.jpg")!!.openOutputStream().use {
                        it.write(content + "-$part".toByteArray())
                    }
                }
                image.delete()
            }
    }

    private fun createDownloader(): Downloader {
        // Storage lists files in any order. Here the parts of a page come before its whole image.
        val chapterTmpDir = spyk(UniFile.fromFile(tmpDir)!!)
        every { chapterTmpDir.listFiles() } answers
            {
                callOriginal()!!.sortedByDescending { it.name }.toTypedArray()
            }
        val provider =
            mockk<DownloadProvider> {
                every { findMangaDir(any()) } returns null
                every { chapterDirDoesNotExist(any(), any()) } returns true
                every { getMangaDir(any()) } returns
                    mockk {
                        every { filePath } returns null
                        every { createDirectory(CHAPTER_DIR + TMP_DIR_SUFFIX) } returns
                            chapterTmpDir
                    }
                every { getChapterDirName(any()) } returns CHAPTER_DIR
            }
        val source =
            mockk<MangaDex> {
                coEvery { getPageList(any()) } answers { pages }
                coEvery { getImage(any()) } answers { response(firstArg<Page>().number) }
            }
        val context =
            mockk<Context>(relaxed = true) {
                every { getSharedPreferences(any(), any()) } returns
                    mockk<SharedPreferences>(relaxed = true) {
                        every { all } returns emptyMap<String, Any>()
                    }
            }
        return Downloader(
            context,
            provider,
            mockk { every { addChapter(any(), any()) } just runs },
            mockk<SourceManager> { every { mangaDex } returns source },
            downloaderThreads.dispatcher,
        )
    }

    @AfterEach
    fun tearDown() {
        downloader.pause()
        downloaderThreads.awaitEnd()
        unmockkAll()
    }

    @Test
    fun `given a chapter with 1000 pages when it downloads then each page is split`() {
        // A page without an image URL is not saved. Three pages are sufficient here, because it
        // takes more than 10 seconds to save all 1000.
        download(pageCount = 1000, pagesWithImage = setOf(1, 10, 998))

        assertEquals(
            listOf(
                "0001__001.jpg" to "1-1",
                "0001__002.jpg" to "1-2",
                "0010__001.jpg" to "10-1",
                "0010__002.jpg" to "10-2",
                "0998__001.jpg" to "998-1",
                "0998__002.jpg" to "998-2",
            ),
            filesIn(tmpDir),
        )
    }

    @Test
    fun `given a split that did not finish when the chapter downloads again then it is split again`() {
        File(tmpDir, "001.png").writeText("saved")
        File(tmpDir, "001__001.jpg").writeText("")

        val state = download(pageCount = 1)

        assertEquals(Download.State.DOWNLOADED, state)
        assertEquals(
            listOf("001__001.jpg" to "saved-1", "001__002.jpg" to "saved-2"),
            filesIn(chapterDir),
        )
    }

    @Test
    fun `given a split that did not finish when the setting is off then the whole image is used`() {
        File(tmpDir, "001.png").writeText("saved")
        File(tmpDir, "001__001.jpg").writeText("")
        splitTallImages = false

        val state = download(pageCount = 1)

        assertEquals(Download.State.DOWNLOADED, state)
        assertEquals(listOf("001.png" to "saved"), filesIn(chapterDir))
    }

    @Test
    fun `given a split page when the chapter downloads again then the page stays as it is`() {
        File(tmpDir, "001__001.jpg").writeText("saved-1")
        File(tmpDir, "001__002.jpg").writeText("saved-2")

        val state = download(pageCount = 2)

        assertEquals(Download.State.DOWNLOADED, state)
        assertEquals(
            listOf(
                "001__001.jpg" to "saved-1",
                "001__002.jpg" to "saved-2",
                "002__001.jpg" to "2-1",
                "002__002.jpg" to "2-2",
            ),
            filesIn(chapterDir),
        )
    }

    private fun download(
        pageCount: Int,
        pagesWithImage: Set<Int> = (1..pageCount).toSet(),
    ): Download.State {
        pages =
            List(pageCount) { index ->
                val imageUrl = "https://example.org/$index.png"
                Page(index, imageUrl = imageUrl.takeIf { index + 1 in pagesWithImage })
            }
        downloader.queueChapters(manga, listOf(chapter), autoStart = true)
        val download = downloader.queueState.value.single()
        downloader.start()
        return runBlocking {
            withTimeout(60.seconds) {
                download.statusFlow.first {
                    it == Download.State.DOWNLOADED || it == Download.State.ERROR
                }
            }
        }
    }

    /** The files in [dir] with the page and the part that they hold. */
    private fun filesIn(dir: File): List<Pair<String, String>> =
        dir.listFiles { file -> file.name != ".nomedia" }!!
            .sortedBy { it.name }
            .map { it.name to it.readText() }

    private fun response(page: Int): Response =
        Response.Builder()
            .request(Request.Builder().url("https://example.org/$page.png").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("$page".toResponseBody("image/png".toMediaType()))
            .build()

    private val chapter =
        Chapter.create().apply {
            id = 1L
            manga_id = 1L
            url = "/chapter/1"
            name = CHAPTER_DIR
        }

    private companion object {
        const val CHAPTER_DIR = "Ch.1"
    }
}
