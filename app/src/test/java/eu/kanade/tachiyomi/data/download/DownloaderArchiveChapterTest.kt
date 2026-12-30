package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.text.TextUtils
import com.hippo.unifile.UniFile
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.Channels
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.nekomanga.R
import org.nekomanga.constants.Constants.TMP_DIR_SUFFIX

class DownloaderArchiveChapterTest {

    @TempDir lateinit var folder: File

    private val context =
        mockk<Context> {
            every { getString(R.string.download_notifier_cannot_create_file) } returns
                CANNOT_CREATE_FILE
        }
    private lateinit var mangaDir: File
    private lateinit var tmpDir: File

    @BeforeEach
    fun setup() {
        // UniFile's RawFile checks names with TextUtils, which the android.jar stub does not run.
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }

        mangaDir = folder.resolve("manga").apply { mkdirs() }
        tmpDir = File(mangaDir, "$CHAPTER$TMP_DIR_SUFFIX").apply { mkdir() }
        File(tmpDir, "001.png").writeBytes(PAGE_1)
        File(tmpDir, "002.png").writeBytes(PAGE_2)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `archives the pages as a cbz and deletes the temp directory`() {
        archive()

        assertEquals(listOf("$CHAPTER.cbz"), mangaDir.list()!!.toList())
        ZipFile(File(mangaDir, "$CHAPTER.cbz")).use { zip ->
            val entries = zip.entries().toList().sortedBy { it.name }
            assertEquals(listOf("001.png", "002.png"), entries.map { it.name })
            assertEquals(listOf(ZipEntry.STORED, ZipEntry.STORED), entries.map { it.method })
            assertArrayEquals(PAGE_1, zip.getInputStream(entries[0]).readBytes())
            assertArrayEquals(PAGE_2, zip.getInputStream(entries[1]).readBytes())
        }
    }

    @Test
    fun `fails with a message and keeps the pages when the cbz file cannot be created`() {
        // A directory in the way makes createFile return null.
        File(mangaDir, "$CHAPTER.cbz$TMP_DIR_SUFFIX").mkdir()

        val error = assertThrows(Exception::class.java) { archive() }

        assertEquals(CANNOT_CREATE_FILE, error.message)
        assertEquals(listOf("001.png", "002.png"), tmpDir.list()!!.sorted())
    }

    @Test
    fun `removes the partial cbz and keeps the pages when a page cannot be read`() {
        // A directory among the pages makes its openInputStream throw.
        File(tmpDir, "003").mkdir()

        assertThrows(Exception::class.java) { archive() }

        assertEquals(listOf(tmpDir.name), mangaDir.list()!!.toList())
        assertEquals(listOf("001.png", "002.png", "003"), tmpDir.list()!!.sorted())
    }

    @Test
    fun `fails with a message and keeps the pages when the cbz cannot be renamed`() {
        // A non-empty directory under the final name makes the rename fail.
        File(mangaDir, "$CHAPTER.cbz").mkdir()
        File(mangaDir, "$CHAPTER.cbz/x").writeBytes(byteArrayOf(0))

        val error = assertThrows(Exception::class.java) { archive() }

        assertEquals(CANNOT_CREATE_FILE, error.message)
        assertEquals(listOf("$CHAPTER.cbz", tmpDir.name), mangaDir.list()!!.sorted())
        assertEquals(listOf("001.png", "002.png"), tmpDir.list()!!.sorted())
    }

    @Test
    fun `replaces a partial cbz left by an earlier try instead of writing over it`() {
        // A process death during the zip step leaves a partial cbz behind. Make the output stream
        // keep old bytes past the end of the write, as SAF's "w" mode is allowed to.
        File(mangaDir, "$CHAPTER.cbz$TMP_DIR_SUFFIX").writeBytes(ByteArray(LEFTOVER_SIZE) { 7 })
        val dir = spyk(UniFile.fromFile(mangaDir)!!)
        every { dir.createFile(any()) } answers
            {
                val created = callOriginal()
                created?.let { file ->
                    val path = File(file.filePath!!)
                    spyk(file) {
                        every { openOutputStream() } answers
                            {
                                Channels.newOutputStream(RandomAccessFile(path, "rw").channel)
                            }
                    }
                }
            }

        archive(dir)

        val cbz = File(mangaDir, "$CHAPTER.cbz")
        assertTrue(cbz.length() < LEFTOVER_SIZE)
        ZipFile(cbz).use { zip ->
            assertEquals(
                listOf("001.png", "002.png"),
                zip.entries().toList().map { it.name }.sorted(),
            )
        }
    }

    private fun archive(dir: UniFile = UniFile.fromFile(mangaDir)!!) {
        Downloader.archiveChapter(context, dir, CHAPTER, UniFile.fromFile(tmpDir)!!)
    }

    companion object {
        private const val CHAPTER = "Group_Ch.1"
        private const val CANNOT_CREATE_FILE = "Couldn't create a file in the download folder"
        private val PAGE_1 = byteArrayOf(1, 2, 3)
        private val PAGE_2 = byteArrayOf(4, 5, 6, 7)
        private const val LEFTOVER_SIZE = 200_000
    }
}
