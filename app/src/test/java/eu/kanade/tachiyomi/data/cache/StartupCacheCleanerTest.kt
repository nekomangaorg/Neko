package eu.kanade.tachiyomi.data.cache

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class StartupCacheCleanerTest {

    @TempDir lateinit var tempFolder: File

    private val startedAt = 1_800_000_000_000L

    private fun File.withTimestamp(time: Long): File = apply { setLastModified(time) }

    @Test
    fun `deletes tmp files that an earlier run left in the cache folder`() = runTest {
        val cacheDir = tempFolder.resolve("cache").apply { mkdirs() }
        val leftover =
            File(cacheDir, "Ch.1 - A Useless Guy123.tmp").apply {
                writeText("zip")
                withTimestamp(startedAt - 60_000)
            }

        StartupCacheCleaner(cacheDir, mockk(relaxed = true)).clean(startedAt)

        assertFalse(leftover.exists())
    }

    @Test
    fun `keeps tmp files created after the app started`() = runTest {
        val cacheDir = tempFolder.resolve("cache").apply { mkdirs() }
        val inUse =
            File(cacheDir, "Ch.2456.tmp").apply {
                writeText("zip")
                withTimestamp(startedAt + 60_000)
            }

        StartupCacheCleaner(cacheDir, mockk(relaxed = true)).clean(startedAt)

        assertTrue(inUse.exists())
    }

    @Test
    fun `keeps other files and anything inside folders`() = runTest {
        val cacheDir = tempFolder.resolve("cache").apply { mkdirs() }
        val otherFile =
            File(cacheDir, "cover.jpg").apply {
                writeText("jpg")
                withTimestamp(startedAt - 60_000)
            }
        val folderNamedTmp = File(cacheDir, "folder.tmp").apply { mkdirs() }
        val nestedTmp =
            File(File(cacheDir, "chapter_disk_cache").apply { mkdirs() }, "page.tmp").apply {
                writeText("page")
                withTimestamp(startedAt - 60_000)
            }
        folderNamedTmp.withTimestamp(startedAt - 60_000)

        StartupCacheCleaner(cacheDir, mockk(relaxed = true)).clean(startedAt)

        assertTrue(otherFile.exists())
        assertTrue(folderNamedTmp.exists())
        assertTrue(nestedTmp.exists())
    }

    @Test
    fun `trims online covers to the size limit, oldest first`() = runTest {
        val cacheDir = tempFolder.resolve("cache").apply { mkdirs() }
        val filesDir = tempFolder.resolve("files").apply { mkdirs() }
        val context =
            mockk<Context> {
                every { getCacheDir() } returns cacheDir
                every { getFilesDir() } returns filesDir
                every { getExternalFilesDir(any()) } returns null
            }
        val coverCache = CoverCache(context, maxOnlineCacheSize = 100L)
        val covers =
            (0 until 4).map { index ->
                File(coverCache.onlineCoverDirectory, "cover$index").apply {
                    writeBytes(ByteArray(40))
                    withTimestamp(startedAt - 60_000 + index * 1_000L)
                }
            }

        StartupCacheCleaner(cacheDir, coverCache).clean(startedAt)

        assertFalse(covers[0].exists())
        assertFalse(covers[1].exists())
        assertTrue(covers[2].exists())
        assertTrue(covers[3].exists())
    }
}
