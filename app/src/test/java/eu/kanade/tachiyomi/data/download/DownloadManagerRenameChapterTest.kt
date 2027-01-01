package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.content.SharedPreferences
import android.text.TextUtils
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/** The download of a merged chapter is found only by its name, so the file needs the new name. */
@ExtendWith(InjektResetExtension::class)
class DownloadManagerRenameChapterTest {

    @TempDir lateinit var folder: File

    private val manga = Manga.create("/title/1", "Manga").apply { id = 1L }

    private lateinit var mangaDir: File
    private lateinit var downloadManager: DownloadManager

    @BeforeEach
    fun setup() {
        // UniFile's RawFile calls TextUtils, which the android.jar stub does not run.
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }

        val downloadsDir = folder.resolve("downloads").apply { mkdirs() }
        // Without it, getMangaDir creates one and asks the media scanner, which the stub does not
        // run.
        File(downloadsDir, DiskUtil.NOMEDIA_FILE).writeBytes(byteArrayOf())
        mangaDir = File(downloadsDir, "MangaDex (EN)/Manga").apply { mkdirs() }

        val source = mockk<MangaDex> { every { this@mockk.toString() } returns "MangaDex" }
        Injekt.addSingleton(mockk<SourceManager> { every { mangaDex } returns source })
        Injekt.addSingleton(
            mockk<StorageManager> {
                every { getDownloadsDirectory() } returns UniFile.fromFile(downloadsDir)
                every { baseDirChanges } returns MutableSharedFlow()
            },
        )
        // The scan at the start never ends, so it does not clear what a test puts in the cache.
        Injekt.addSingleton(
            mockk<MangaRepository> { coEvery { getMangaList() } coAnswers { awaitCancellation() } },
        )

        val preferences =
            mockk<SharedPreferences>(relaxed = true) {
                every { all } returns emptyMap<String, Any>()
                every { getString(any(), any()) } returns null
            }
        val context =
            mockk<Context>(relaxed = true) {
                every { getSharedPreferences(any(), any()) } returns preferences
            }
        downloadManager = DownloadManager(context)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @ParameterizedTest
    @ValueSource(strings = ["", ".cbz"])
    fun `a merged chapter with a new name keeps its download`(extension: String) {
        download("Toonily_Ch.5$extension")

        rename(from = chapter("Ch.5"), to = chapter("Ch.5 - Coffee"))

        downloads() shouldBe listOf("Toonily_Ch.5 - Coffee$extension")
        downloadManager.isChapterDownloaded(chapter("Ch.5 - Coffee"), manga) shouldBe true
        downloadManager.isChapterDownloaded(chapter("Ch.5"), manga) shouldBe false
    }

    @Test
    fun `a merged chapter with a new scanlator keeps its download`() {
        download("Comix & Old_Ch.5.cbz")

        rename(from = chapter("Ch.5", "Comix & Old"), to = chapter("Ch.5", "Comix & New"))

        downloads() shouldBe listOf("Comix & New_Ch.5.cbz")
    }

    @Test
    fun `the file of a MangaDex chapter gets the new name`() {
        download("Ch.5 - $CHAPTER_ID.cbz")

        rename(from = mangaDexChapter("Ch.5"), to = mangaDexChapter("Ch.5 - Coffee"))

        downloads() shouldBe listOf("Ch.5 - Coffee - $CHAPTER_ID.cbz")
        downloadManager.isChapterDownloaded(mangaDexChapter("Ch.5 - Coffee"), manga) shouldBe true
    }

    @Test
    fun `a new name in other letter case is used`() {
        download("Toonily_Ch.5 - the end.cbz")

        rename(from = chapter("Ch.5 - the end"), to = chapter("Ch.5 - The End"))

        downloads() shouldBe listOf("Toonily_Ch.5 - The End.cbz")
    }

    @Test
    fun `the download of another chapter is not replaced`() {
        download("Toonily_Ch.5.cbz", content = "five")
        download("Toonily_Ch.6.cbz", content = "six")

        rename(from = chapter("Ch.6"), to = chapter("Ch.5"))

        File(mangaDir, "Toonily_Ch.5.cbz").readText() shouldBe "five"
        File(mangaDir, "Toonily_Ch.6.cbz").readText() shouldBe "six"
    }

    private fun rename(from: Chapter, to: Chapter) {
        downloadManager.updateDownloadCacheForManga(manga)
        downloadManager.renameChapter(manga, from, to)
    }

    /** Creates a cbz or a folder with one page. */
    private fun download(name: String, content: String = "page") {
        val file = File(mangaDir, name)
        if (name.endsWith(".cbz")) {
            file.writeText(content)
        } else {
            file.mkdir()
            File(file, "001.jpg").writeText(content)
        }
    }

    private fun downloads(): List<String> = mangaDir.list().orEmpty().sorted()

    private fun chapter(name: String, scanlator: String = "Toonily"): Chapter =
        Chapter.create().apply {
            url = "/chapter"
            this.name = name
            this.scanlator = scanlator
        }

    private fun mangaDexChapter(name: String): Chapter =
        Chapter.create().apply {
            url = "/chapter/$CHAPTER_ID"
            this.name = name
            scanlator = "Group"
            mangadex_chapter_id = CHAPTER_ID
        }

    private companion object {
        const val CHAPTER_ID = "11111111-1111-4111-8111-111111111111"
    }
}
