package eu.kanade.tachiyomi.data.cache

import android.content.Context
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoverCacheTest {

    @get:Rule val tempFolder = TemporaryFolder()

    private lateinit var coverCache: CoverCache

    @Before
    fun setup() {
        val cacheDir = tempFolder.newFolder("cache")
        val filesDir = tempFolder.newFolder("files")
        val context =
            mockk<Context> {
                every { getCacheDir() } returns cacheDir
                every { getFilesDir() } returns filesDir
                every { getExternalFilesDir(any()) } returns null
            }
        coverCache = CoverCache(context)
    }

    @Test
    fun `moveCustomCover puts the custom cover in place of the other manga's cover`() {
        coverCache.getCustomCoverFile(2L).writeBytes(byteArrayOf(1, 2, 3))
        coverCache.getCustomCoverFile(1L).writeBytes(byteArrayOf(9))

        coverCache.moveCustomCover(fromId = 2L, toId = 1L) shouldBe true

        coverCache.getCustomCoverFile(1L).readBytes().toList() shouldBe listOf<Byte>(1, 2, 3)
        coverCache.getCustomCoverFile(2L).exists() shouldBe false
    }

    @Test
    fun `moveCustomCover without a custom cover keeps the other manga's cover`() {
        coverCache.getCustomCoverFile(1L).writeBytes(byteArrayOf(9))

        coverCache.moveCustomCover(fromId = 2L, toId = 1L) shouldBe false

        coverCache.getCustomCoverFile(1L).readBytes().toList() shouldBe listOf<Byte>(9)
    }

    @Test
    fun `deleteCustomCoverFile deletes only that manga's custom cover`() {
        coverCache.getCustomCoverFile(2L).writeBytes(byteArrayOf(1))
        coverCache.getCustomCoverFile(1L).writeBytes(byteArrayOf(9))

        coverCache.deleteCustomCoverFile(2L) shouldBe true

        coverCache.getCustomCoverFile(2L).exists() shouldBe false
        coverCache.getCustomCoverFile(1L).exists() shouldBe true
    }

    @Test
    fun `deleteCustomCoverFile without a custom cover returns false`() {
        coverCache.deleteCustomCoverFile(2L) shouldBe false
    }
}
