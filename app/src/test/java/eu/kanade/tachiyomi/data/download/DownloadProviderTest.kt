package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.text.TextUtils
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.source.SourceManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.nekomanga.constants.Constants.TMP_DIR_SUFFIX
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class DownloadProviderTest {

    @TempDir lateinit var folder: File

    private lateinit var provider: DownloadProvider
    private lateinit var mangaDir: File

    private val manga = Manga.create("/manga/1", "Sample Manga").apply { id = 1L }
    private val chapter =
        Chapter.create().apply {
            name = "Ch.3 - Sisters"
            mangadex_chapter_id = CHAPTER_UUID
            url = "/chapter/$CHAPTER_UUID"
        }
    // A merged chapter has no MangaDex id, so only its folder or cbz name can match.
    private val mergedChapter =
        Chapter.create().apply {
            name = "Ch.5 - Coffee"
            scanlator = "Toonily"
            url = "/manga/coffee/chapter-5"
        }

    private val numberTitleChapter =
        Chapter.create().apply {
            name = "Ch.5 - 12"
            scanlator = "Toonily"
            url = "/manga/coffee/chapter-12"
        }

    @BeforeEach
    fun setup() {
        // UniFile's RawFile checks names with TextUtils, which the android.jar stub does not run.
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }

        Injekt.addSingleton(mockk<SourceManager>(relaxed = true))

        val downloadsDir = folder.resolve("downloads").apply { mkdirs() }
        val storageManager =
            mockk<StorageManager> {
                every { getDownloadsDirectory() } returns UniFile.fromFile(downloadsDir)
            }
        provider = DownloadProvider(mockk<Context>(relaxed = true), storageManager)

        mangaDir =
            File(File(downloadsDir, provider.getSourceDirName()), provider.getMangaDirName(manga))
        mangaDir.mkdirs()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `findChapterDir finds a finished cbz`() {
        File(mangaDir, "$CHAPTER_DIR.cbz").writeBytes(byteArrayOf(0))

        assertEquals("$CHAPTER_DIR.cbz", provider.findChapterDir(chapter, manga)?.name)
    }

    @Test
    fun `findChapterDir finds a renamed chapter by its id`() {
        File(mangaDir, "Old name - $CHAPTER_UUID").mkdir()

        assertEquals("Old name - $CHAPTER_UUID", provider.findChapterDir(chapter, manga)?.name)
    }

    @Test
    fun `findChapterDir finds no other chapter for a Project Suki chapter`() {
        File(mangaDir, "Project Suki_Ch.11.cbz").writeBytes(byteArrayOf(0))
        val projectSukiChapter =
            Chapter.create().apply {
                name = "Ch.5"
                scanlator = "Project Suki"
                // The last part is the page to start at.
                url = "/read/12/34/1"
            }

        assertNull(provider.findChapterDir(projectSukiChapter, manga))
    }

    @Test
    fun `findChapterDir ignores the temp folder of a download in progress`() {
        File(mangaDir, "$CHAPTER_DIR$TMP_DIR_SUFFIX").mkdir()

        assertNull(provider.findChapterDir(chapter, manga))
    }

    @Test
    fun `findChapterDir ignores a partial cbz`() {
        File(mangaDir, "$CHAPTER_DIR.cbz$TMP_DIR_SUFFIX").writeBytes(byteArrayOf(0))

        assertNull(provider.findChapterDir(chapter, manga))
    }

    @Test
    fun `chapterDirDoesNotExist is false for a finished cbz`() {
        File(mangaDir, "$CHAPTER_DIR.cbz").writeBytes(byteArrayOf(0))

        assertFalse(provider.chapterDirDoesNotExist(chapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is false for a finished folder`() {
        File(mangaDir, CHAPTER_DIR).mkdir()

        assertFalse(provider.chapterDirDoesNotExist(chapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is false for the folder of a renamed chapter`() {
        File(mangaDir, "Ch.3 - Old title - $CHAPTER_UUID").mkdir()

        assertFalse(provider.chapterDirDoesNotExist(chapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is false for a finished folder of a merged chapter`() {
        File(mangaDir, provider.getChapterDirName(mergedChapter)).mkdir()

        assertFalse(provider.chapterDirDoesNotExist(mergedChapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is false for a finished cbz of a merged chapter`() {
        File(mangaDir, "${provider.getChapterDirName(mergedChapter)}.cbz")
            .writeBytes(byteArrayOf(0))

        assertFalse(provider.chapterDirDoesNotExist(mergedChapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is true when only temp files of the chapter exist`() {
        File(mangaDir, "$CHAPTER_DIR$TMP_DIR_SUFFIX").mkdir()
        File(mangaDir, "$CHAPTER_DIR.cbz$TMP_DIR_SUFFIX").writeBytes(byteArrayOf(0))

        assertTrue(provider.chapterDirDoesNotExist(chapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is true when only another chapter is downloaded`() {
        File(mangaDir, OTHER_CHAPTER_DIR).mkdir()

        assertTrue(provider.chapterDirDoesNotExist(chapter, mangaDirFiles()))
    }

    @Test
    fun `chapterDirDoesNotExist is true for a chapter whose url has no id`() {
        // The id fallback must not match every name when the url ends in a slash.
        val noUrlId =
            Chapter.create().apply {
                name = "Ch.3 - Sisters"
                mangadex_chapter_id = CHAPTER_UUID
                url = "/chapter/"
            }
        File(mangaDir, OTHER_CHAPTER_DIR).mkdir()

        assertTrue(provider.chapterDirDoesNotExist(noUrlId, mangaDirFiles()))
    }

    @Test
    fun `findTempChapterDirs returns the temp folder and the partial cbz`() {
        File(mangaDir, "$CHAPTER_DIR$TMP_DIR_SUFFIX").mkdir()
        File(mangaDir, "$CHAPTER_DIR.cbz$TMP_DIR_SUFFIX").writeBytes(byteArrayOf(0))

        assertEquals(
            listOf("$CHAPTER_DIR.cbz$TMP_DIR_SUFFIX", "$CHAPTER_DIR$TMP_DIR_SUFFIX"),
            provider.findTempChapterDirs(listOf(chapter), manga).mapNotNull { it.name }.sorted(),
        )
    }

    @Test
    fun `findUnmatchedChapterDirs keeps the temp files of a queued chapter`() {
        val otherChapter =
            Chapter.create().apply {
                name = "Ch.4 - Rivals"
                mangadex_chapter_id = OTHER_CHAPTER_UUID
                url = "/chapter/$OTHER_CHAPTER_UUID"
            }
        File(mangaDir, "$CHAPTER_DIR$TMP_DIR_SUFFIX").mkdir()
        File(mangaDir, "$CHAPTER_DIR.cbz$TMP_DIR_SUFFIX").writeBytes(byteArrayOf(0))
        File(mangaDir, "$OTHER_CHAPTER_DIR$TMP_DIR_SUFFIX").mkdir()
        File(mangaDir, "$OTHER_CHAPTER_DIR.cbz$TMP_DIR_SUFFIX").writeBytes(byteArrayOf(0))

        val unmatched =
            provider.findUnmatchedChapterDirs(listOf(chapter, otherChapter), manga) {
                listOf(chapter)
            }

        assertEquals(
            listOf("$OTHER_CHAPTER_DIR.cbz$TMP_DIR_SUFFIX", "$OTHER_CHAPTER_DIR$TMP_DIR_SUFFIX"),
            unmatched.mapNotNull { it.name }.sorted(),
        )
    }

    @Test
    fun `findUnmatchedChapterDirs reads the queue after listing the folder`() {
        // The chapter gets queued right after the queue read and its download creates the temp
        // folder. A listing taken after that read would hold the new folder as unmatched.
        val unmatched =
            provider.findUnmatchedChapterDirs(listOf(chapter), manga) {
                File(mangaDir, "$CHAPTER_DIR$TMP_DIR_SUFFIX").mkdir()
                emptyList()
            }

        assertEquals(emptyList<String>(), unmatched.mapNotNull { it.name })
    }

    @Test
    fun `findUnmatchedChapterDirs returns nothing when the manga folder cannot be listed`() {
        // listFiles() returns null for a file that is not a folder, as it does on a read error.
        mangaDir.deleteRecursively()
        mangaDir.writeBytes(byteArrayOf(0))

        val unmatched = provider.findUnmatchedChapterDirs(listOf(chapter), manga) { emptyList() }

        assertEquals(emptyList<String>(), unmatched.mapNotNull { it.name })
    }

    @Test
    fun `findChapterDirs returns nothing when the manga folder cannot be listed`() {
        mangaDir.deleteRecursively()
        mangaDir.writeBytes(byteArrayOf(0))

        assertEquals(
            emptyList<String>(),
            provider.findChapterDirs(listOf(chapter), manga).mapNotNull { it.name },
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings =
            [
                CHAPTER_DIR,
                "$CHAPTER_DIR.cbz",
                // The chapter got a new name after the download
                "Old name - $CHAPTER_UUID",
                "Old name - $CHAPTER_UUID.cbz",
                // The names that J2K gives its downloads
                "Ch.3 - Sisters",
                "Group_Ch.3 - Sisters",
                "Group_Ch.3 - Sisters.cbz",
                // The group got a new name after the download
                "Old group_Ch.3 - Sisters",
                // The number is the title of the chapter, not an id
                "Toonily_Ch.5 - 12",
                "Toonily_Ch.5 - 12.cbz",
            ],
    )
    fun `a download of a chapter is found by its deletion and kept by a cleanup`(name: String) {
        val chapters = listOf(chapter.apply { scanlator = "Group" }, numberTitleChapter)
        File(mangaDir, name).run { if (extension == "cbz") writeBytes(PAGE) else mkdir() }

        val found = provider.findChapterDirs(chapters, manga)
        val unmatched = provider.findUnmatchedChapterDirs(chapters, manga) { emptyList() }

        assertAll(
            { assertEquals(listOf(name), found.map { it.name }, "found for a deletion") },
            {
                assertEquals(emptyList<String>(), unmatched.map { it.name }, "deleted by a cleanup")
            },
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings =
            [
                OTHER_CHAPTER_DIR,
                "$OTHER_CHAPTER_DIR.cbz",
                "Group_Ch.4 - Rivals.cbz",
                "Toonily_Ch.6 - 12",
                "Toonily_Ch.6 - 12.cbz",
                // A merged chapter has no id, and this name has no text after the dash
                "Toonily_Ch.6 - .cbz",
            ],
    )
    fun `a download of no chapter is deleted by a cleanup only`(name: String) {
        val chapters = listOf(chapter.apply { scanlator = "Group" }, numberTitleChapter)
        File(mangaDir, name).run { if (extension == "cbz") writeBytes(PAGE) else mkdir() }

        val found = provider.findChapterDirs(chapters, manga)
        val unmatched = provider.findUnmatchedChapterDirs(chapters, manga) { emptyList() }

        assertAll(
            { assertEquals(emptyList<String>(), found.map { it.name }, "found for a deletion") },
            { assertEquals(listOf(name), unmatched.map { it.name }, "deleted by a cleanup") },
        )
    }

    @Test
    fun `a download with a legacy id is deleted with its chapter and by a cleanup`() {
        val chapters = listOf(chapter.apply { old_mangadex_id = "123456" })
        File(mangaDir, "Ch.3 - Sisters - 123456").mkdir()

        val found = provider.findChapterDirs(chapters, manga)
        val unmatched = provider.findUnmatchedChapterDirs(chapters, manga) { emptyList() }

        assertEquals(listOf("Ch.3 - Sisters - 123456"), found.map { it.name })
        assertEquals(listOf("Ch.3 - Sisters - 123456"), unmatched.map { it.name })
    }

    private fun mangaDirFiles(): List<UniFile> = UniFile.fromFile(mangaDir)!!.listFiles()!!.toList()

    companion object {
        private const val CHAPTER_UUID = "08e4952c-9141-4650-9236-83f6f2b22e01"
        private const val CHAPTER_DIR = "Ch.3 - Sisters - $CHAPTER_UUID"
        private const val OTHER_CHAPTER_UUID = "5b1c2f1e-7d0a-4c55-9f43-2a8e6d3b9c10"
        private const val OTHER_CHAPTER_DIR = "Ch.4 - Rivals - $OTHER_CHAPTER_UUID"
        private val PAGE = byteArrayOf(0)
    }
}
