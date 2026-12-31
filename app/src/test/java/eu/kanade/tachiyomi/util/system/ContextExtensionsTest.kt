package eu.kanade.tachiyomi.util.system

import android.content.Context
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.io.File
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ContextExtensionsTest {

    @TempDir lateinit var tempFolder: File

    private lateinit var context: Context

    @BeforeEach
    fun setup() {
        context = mockk(relaxed = true)
    }

    @Test
    fun `given externalCacheDir exists and is writable when createFileInCacheDir then creates file in externalCacheDir`() {
        // Given
        val externalDir = tempFolder.resolve("external_cache").apply { mkdirs() }
        val internalDir = tempFolder.resolve("internal_cache").apply { mkdirs() }
        every { context.externalCacheDir } returns externalDir
        every { context.cacheDir } returns internalDir

        // When
        val file = context.createFileInCacheDir("neko_update_errors.txt")

        // Then
        file shouldBe File(externalDir, "neko_update_errors.txt")
        file.exists() shouldBe true
        file.length() shouldBe 0L
        File(internalDir, "neko_update_errors.txt").exists() shouldBe false
    }

    @Test
    fun `given externalCacheDir does not exist yet and mkdirs succeeds when createFileInCacheDir then creates directory and file in externalCacheDir`() {
        // Given
        val uncreatedExternalDir = File(tempFolder, "nested/external_cache")
        val internalDir = tempFolder.resolve("internal_cache").apply { mkdirs() }
        uncreatedExternalDir.exists() shouldBe false
        every { context.externalCacheDir } returns uncreatedExternalDir
        every { context.cacheDir } returns internalDir

        // When
        val file = context.createFileInCacheDir("neko_update_errors.txt")

        // Then
        uncreatedExternalDir.exists() shouldBe true
        file shouldBe File(uncreatedExternalDir, "neko_update_errors.txt")
        file.exists() shouldBe true
        File(internalDir, "neko_update_errors.txt").exists() shouldBe false
    }

    @Test
    fun `given externalCacheDir is null and cacheDir does not exist when createFileInCacheDir then creates cacheDir via mkdirs and creates file`() {
        // Given
        val uncreatedInternalDir = File(tempFolder, "nested/internal_cache")
        uncreatedInternalDir.exists() shouldBe false
        every { context.externalCacheDir } returns null
        every { context.cacheDir } returns uncreatedInternalDir

        // When
        val file = context.createFileInCacheDir("neko_update_errors.txt")

        // Then
        uncreatedInternalDir.exists() shouldBe true
        file shouldBe File(uncreatedInternalDir, "neko_update_errors.txt")
        file.exists() shouldBe true
        file.length() shouldBe 0L
    }

    @Test
    fun `given externalCacheDir is not writable when createFileInCacheDir then falls back to cacheDir`() {
        // Given
        val rawExternalDir = tempFolder.resolve("readonly_external_cache").apply { mkdirs() }
        val nonWritableExternalDir =
            object : File(rawExternalDir.absolutePath) {
                override fun canWrite(): Boolean = false
            }
        val uncreatedInternalDir = File(tempFolder, "fallback/internal_cache")
        every { context.externalCacheDir } returns nonWritableExternalDir
        every { context.cacheDir } returns uncreatedInternalDir

        // When
        val file = context.createFileInCacheDir("neko_update_errors.txt")

        // Then
        uncreatedInternalDir.exists() shouldBe true
        file shouldBe File(uncreatedInternalDir, "neko_update_errors.txt")
        file.exists() shouldBe true
        File(rawExternalDir, "neko_update_errors.txt").exists() shouldBe false
    }

    @Test
    fun `given externalCacheDir does not exist and mkdirs fails when createFileInCacheDir then falls back to cacheDir`() {
        // Given
        val uncreatableExternalDir =
            object : File(tempFolder, "blocked_external_cache") {
                override fun exists(): Boolean = false

                override fun mkdirs(): Boolean = false
            }
        val internalDir = tempFolder.resolve("internal_cache").apply { mkdirs() }
        every { context.externalCacheDir } returns uncreatableExternalDir
        every { context.cacheDir } returns internalDir

        // When
        val file = context.createFileInCacheDir("neko_update_skipped.txt")

        // Then
        file shouldBe File(internalDir, "neko_update_skipped.txt")
        file.exists() shouldBe true
    }

    @Test
    fun `given target file already exists with stale content when createFileInCacheDir then overwrites existing file cleanly`() {
        // Given
        val externalDir = tempFolder.resolve("external_cache").apply { mkdirs() }
        val internalDir = tempFolder.resolve("internal_cache").apply { mkdirs() }
        val existingFile =
            File(externalDir, "neko_update_errors.txt").apply {
                writeText("stale previous error log content")
            }
        existingFile.readText() shouldBe "stale previous error log content"
        every { context.externalCacheDir } returns externalDir
        every { context.cacheDir } returns internalDir

        // When
        val file = context.createFileInCacheDir("neko_update_errors.txt")

        // Then
        file shouldBe existingFile
        file.exists() shouldBe true
        file.length() shouldBe 0L
        file.readText() shouldBe ""
    }
}
