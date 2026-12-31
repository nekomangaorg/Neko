package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.text.TextUtils
import android.webkit.MimeTypeMap
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.util.system.ImageUtil
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import org.nekomanga.R
import org.nekomanga.constants.Constants.TMP_FILE_SUFFIX
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.testing.InjektResetExtension
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class DownloaderCopyImageFromCacheTest {

    // ChapterCache keeps its journal open, and Windows does not delete an open file. A folder that
    // JUnit cannot delete fails the test, so tearDown deletes what it can.
    @TempDir(cleanup = CleanupMode.NEVER) lateinit var folder: File

    private val context =
        mockk<Context> {
            every { getString(R.string.download_notifier_cannot_create_file) } returns
                CANNOT_CREATE_FILE
        }
    private lateinit var chapterCache: ChapterCache
    private lateinit var tmpDir: File

    @BeforeEach
    fun setup() {
        val preloadPageAmount =
            mockk<Preference<Int>> {
                every { get() } returns 4
                every { changes() } returns emptyFlow()
            }
        Injekt.addSingleton(
            mockk<ReaderPreferences> { every { preloadPageAmount() } returns preloadPageAmount },
        )
        val cacheRoot = folder.resolve("cache").apply { mkdirs() }
        chapterCache = ChapterCache(mockk<Context> { every { cacheDir } returns cacheRoot })
        tmpDir = folder.resolve("chapter_tmp").apply { mkdirs() }

        // UniFile's RawFile checks names with TextUtils, which the android.jar stub does not run.
        mockkStatic(TextUtils::class)
        every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }

        // ImageDecoder.findType is native, so stand in for it with a PNG signature check.
        mockkObject(ImageUtil)
        every { ImageUtil.findImageType(any<InputStream>()) } answers
            {
                val head = ByteArray(PNG_SIGNATURE.size)
                val read = firstArg<InputStream>().read(head)
                if (read == head.size && head.contentEquals(PNG_SIGNATURE)) {
                    ImageUtil.ImageType.PNG
                } else {
                    null
                }
            }
        // BitmapFactory is an android.jar stub too, so read the BMP signature instead.
        every { ImageUtil.findPlatformImageMime(any()) } answers
            {
                val head = ByteArray(BMP_SIGNATURE.size)
                val read = firstArg<() -> InputStream>()().use { it.read(head) }
                if (read == head.size && head.contentEquals(BMP_SIGNATURE)) "image/bmp" else null
            }

        mockkStatic(MimeTypeMap::class)
        every { MimeTypeMap.getSingleton() } returns
            mockk {
                every { getExtensionFromMimeType(any()) } answers
                    {
                        when (firstArg<String?>()) {
                            "image/bmp" -> "bmp"
                            else -> null
                        }
                    }
            }
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        folder.deleteRecursively()
    }

    @Test
    fun `copies a cached image under its detected extension`() {
        val png = PNG_SIGNATURE + byteArrayOf(1, 2, 3, 4)
        cache(png)

        val file = copy()

        assertEquals("001.png", file?.name)
        assertEquals(listOf("001.png"), tmpDir.list()!!.toList())
        assertArrayEquals(png, File(tmpDir, "001.png").readBytes())
    }

    @Test
    fun `copies a cached bmp page`() {
        val bmp = BMP_SIGNATURE + byteArrayOf(1, 2, 3, 4)
        cache(bmp)

        val file = copy()

        assertEquals("001.bmp", file?.name)
        assertArrayEquals(bmp, File(tmpDir, "001.bmp").readBytes())
    }

    @Test
    fun `drops a cached html page with an inline svg`() {
        cache(
            ("<!DOCTYPE html>\n<html><body>" +
                    "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"10\" height=\"10\"></svg>" +
                    "</body></html>")
                .toByteArray(),
        )

        val file = copy()

        assertNull(file)
        assertEquals(emptyList<String>(), tmpDir.list()!!.toList())
        assertFalse(chapterCache.isImageInCache(IMAGE_URL))
    }

    @Test
    fun `fails with a message and keeps the cached page when the copy cannot be renamed`() {
        cache(PNG_SIGNATURE)
        // A non-empty directory under the final name makes the rename fail.
        File(tmpDir, "001.png").mkdir()
        File(tmpDir, "001.png/x").writeBytes(byteArrayOf(0))

        val error = assertThrows(Exception::class.java) { copy() }

        assertEquals(CANNOT_CREATE_FILE, error.message)
        assertEquals(listOf("001.png"), tmpDir.list()!!.toList())
        assertTrue(chapterCache.isImageInCache(IMAGE_URL))
    }

    @Test
    fun `drops a cached entry that is not an image so the page is downloaded again`() {
        cache("<html><body>Too many requests</body></html>".toByteArray())

        val file = copy()

        assertNull(file)
        assertEquals(emptyList<String>(), tmpDir.list()!!.toList())
        assertFalse(chapterCache.isImageInCache(IMAGE_URL))
    }

    @Test
    fun `returns null when the image is not cached`() {
        assertNull(copy())
        assertEquals(emptyList<String>(), tmpDir.list()!!.toList())
    }

    @Test
    fun `fails with a message when the temp file cannot be created`() {
        cache(PNG_SIGNATURE)
        // A directory in the way makes createFile return null.
        File(tmpDir, "001$TMP_FILE_SUFFIX").mkdir()

        val error = assertThrows(Exception::class.java) { copy() }

        assertEquals(CANNOT_CREATE_FILE, error.message)
    }

    private fun copy(): UniFile? =
        Downloader.copyImageFromCache(
            context,
            chapterCache,
            IMAGE_URL,
            UniFile.fromFile(tmpDir)!!,
            "001",
        )

    private fun cache(bytes: ByteArray) {
        val response =
            Response.Builder()
                .request(Request.Builder().url(IMAGE_URL).build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bytes.toResponseBody("image/png".toMediaType()))
                .build()
        chapterCache.putImageToCache(IMAGE_URL, response)
    }

    companion object {
        private const val IMAGE_URL = "https://example.org/data/page1.png"
        private const val CANNOT_CREATE_FILE = "Couldn't create a file in the download folder"
        private val PNG_SIGNATURE =
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        private val BMP_SIGNATURE = "BM".toByteArray()
    }
}
