package eu.kanade.tachiyomi.data.library

import android.content.Context
import android.net.Uri
import androidx.work.Data
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.File
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.nekomanga.R
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class LibraryUpdateJobErrorLogTest {

    @get:Rule val cacheDir = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var workerParams: WorkerParameters
    private lateinit var resolvedUri: Uri

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        Dispatchers.setMain(UnconfinedTestDispatcher())

        val downloadNewPref = mockk<Preference<Boolean>> { every { get() } returns false }
        val deleteRemovedPref = mockk<Preference<Int>> { every { get() } returns 0 }
        Injekt.addSingleton(
            mockk<PreferencesHelper> {
                every { downloadNewChapters() } returns downloadNewPref
                every { deleteRemovedChapters() } returns deleteRemovedPref
            },
        )

        context = mockk(relaxed = true)
        every { context.externalCacheDir } returns cacheDir.root
        every { context.cacheDir } returns cacheDir.root
        every { context.getString(R.string.unknown_error) } returns "Unknown error"

        workerParams =
            mockk(relaxed = true) {
                every { inputData } returns Data.EMPTY
                every { tags } returns emptySet()
            }

        resolvedUri = mockk()
        mockkStatic("eu.kanade.tachiyomi.util.storage.FileExtensionsKt")
        every { any<File>().getUriCompat(any()) } returns resolvedUri
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given empty errors map when writeErrorFileToUri then returns null without performing file IO`() {
        // Given
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        val errors = emptyMap<Manga, String?>()

        // When
        val result = job().writeErrorFileToUri(errors) { it.title }

        // Then
        result shouldBe null
        cacheDir.root.listFiles().orEmpty().size shouldBe 0
        verify(exactly = 0) { context.createFileInCacheDir(any()) }
        verify(exactly = 0) { any<File>().getUriCompat(any()) }
    }

    @Test
    fun `given multiple titles sharing error reasons when writeErrorFileToUri then groups titles under each error header`() {
        // Given
        val errors =
            linkedMapOf<Manga, String?>(
                manga(1L, "Berserk") to "HTTP 503",
                manga(2L, "Vagabond") to "Rate limited",
                manga(3L, "Vinland Saga") to "HTTP 503",
            )

        // When
        val result = job().writeErrorFileToUri(errors) { it.title }

        // Then
        result shouldBe resolvedUri
        val logFile = File(cacheDir.root, "neko_update_errors.txt")
        logFile.exists() shouldBe true
        logFile.readText() shouldBe
            """
            ! HTTP 503
                - Berserk
                - Vinland Saga
            ! Rate limited
                - Vagabond

            """
                .trimIndent()
        verify(exactly = 1) { logFile.getUriCompat(context) }
    }

    @Test
    fun `given custom fileName when writeErrorFileToUri then writes matching cache file name`() {
        // Given
        val skips =
            linkedMapOf(
                manga(1L, "One Piece") to "Has unread chapters",
                manga(2L, "Kingdom") to "Has unread chapters",
            )

        // When
        val result = job().writeErrorFileToUri(skips, fileName = "skipped") { it.title }

        // Then
        result shouldBe resolvedUri
        val logFile = File(cacheDir.root, "neko_update_skipped.txt")
        logFile.exists() shouldBe true
        logFile.readText() shouldBe
            """
            ! Has unread chapters
                - One Piece
                - Kingdom

            """
                .trimIndent()
    }

    @Test
    fun `given null error reason when writeErrorFileToUri then uses unknown_error string resource`() {
        // Given
        val errors =
            linkedMapOf<Manga, String?>(
                manga(1L, "Monster") to null,
                manga(2L, "Pluto") to null,
            )

        // When
        val result = job().writeErrorFileToUri(errors) { it.title }

        // Then
        result shouldBe resolvedUri
        verify(exactly = 1) { context.getString(R.string.unknown_error) }
        val logFile = File(cacheDir.root, "neko_update_errors.txt")
        logFile.exists() shouldBe true
        logFile.readText() shouldBe
            """
            ! Unknown error
                - Monster
                - Pluto

            """
                .trimIndent()
    }

    @Test
    fun `given IOException during file creation when writeErrorFileToUri then catches exception and returns null`() {
        // Given
        mockkStatic("eu.kanade.tachiyomi.util.system.ContextExtensionsKt")
        every { context.createFileInCacheDir(any()) } throws IOException("No space left on device")
        val errors = mapOf<Manga, String?>(manga(1L, "Berserk") to "Timeout")

        // When
        val result = job().writeErrorFileToUri(errors) { it.title }

        // Then
        result shouldBe null
        verify(exactly = 0) { any<File>().getUriCompat(any()) }
    }

    @Test
    fun `given IllegalArgumentException from getUriCompat when writeErrorFileToUri then catches exception and returns null`() {
        // Given
        every { any<File>().getUriCompat(context) } throws
            IllegalArgumentException("Failed to find configured root that contains file")
        val errors = mapOf<Manga, String?>(manga(1L, "Berserk") to "Timeout")

        // When
        val result = job().writeErrorFileToUri(errors) { it.title }

        // Then
        result shouldBe null
        File(cacheDir.root, "neko_update_errors.txt").exists() shouldBe true
    }

    @Test
    fun `given CancellationException when writeErrorFileToUri then rethrows CancellationException`() {
        // Given
        every { any<File>().getUriCompat(context) } throws
            CancellationException("Library update cancelled")
        val errors = mapOf<Manga, String?>(manga(1L, "Berserk") to "Timeout")

        // When / Then
        shouldThrow<CancellationException> { job().writeErrorFileToUri(errors) { it.title } }
    }

    private fun job() = LibraryUpdateJob(context, workerParams)

    private fun manga(id: Long, title: String) =
        LibraryManga().apply {
            this.id = id
            this.url = "/title/$id"
            this.title = title
        }
}
