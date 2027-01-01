package eu.kanade.tachiyomi.ui.manga

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.github.michaelbull.result.Ok
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.util.chapter.syncChaptersWithSource
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.mapper.toEntity
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MangaRepositoryImpl
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.manga.ModifyMangaUseCase
import org.nekomanga.usecases.manga.UpdateMangaStatusAndMissingChapterCount
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/**
 * A refresh waits for the site and then counts the missing chapters. These tests change the title
 * in the meantime. They use a real database, because what counts is the row that is left at the
 * end.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class MangaRefreshTest {

    @get:Rule val folder = TemporaryFolder()

    private val mangaDex: MangaDex = mockk()
    private val chapterRepository: ChapterRepository = mockk()
    private val downloadManager: DownloadManager = mockk(relaxed = true)

    private lateinit var db: AppDatabase
    private lateinit var mangaRepository: MangaRepository
    private lateinit var modifyManga: ModifyMangaUseCase
    private lateinit var downloads: File

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        mangaRepository =
            spyk(MangaRepositoryImpl(db.libraryDao(), db.mangaDao(), mockk(), mockk()))
        downloads = folder.newFolder("MangaDex (EN)")

        every { mangaDex.toString() } returns "MangaDex"
        coEvery { mangaDex.checkIfUp() } returns true
        coEvery { mangaDex.fetchChapterList(any()) } returns Ok(emptyList())
        mockkStatic(::syncChaptersWithSource)
        coEvery {
            syncChaptersWithSource(any(), any(), any(), any(), any(), any(), any())
        } returns (emptyList<Chapter>() to emptyList())

        registerInjektSingletons(context)
    }

    private fun registerInjektSingletons(context: Application) {
        val storageManager: StorageManager = mockk(relaxed = true)
        every { storageManager.getDownloadsDirectory() } returns UniFile.fromFile(folder.root)
        val preferences: PreferencesHelper = mockk()
        every { preferences.context } returns context
        modifyManga =
            ModifyMangaUseCase(mangaRepository, preferences, downloadManager, storageManager)
        val mangaUseCases: MangaUseCases = mockk()
        every { mangaUseCases.modifyManga } returns modifyManga
        every { mangaUseCases.updateMangaAggregate } returns mockk(relaxed = true)
        val mergeMangaRepository: MergeMangaRepository = mockk()
        coEvery { mergeMangaRepository.getMergeMangaList(MANGA_ID) } returns emptyList()

        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(
            mockk<SourceManager> { every { mangaDex } returns this@MangaRefreshTest.mangaDex },
        )
        Injekt.addSingleton(storageManager)
        Injekt.addSingleton(mangaUseCases)
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(db)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(mockk<CoverCache>(relaxed = true))
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
    }

    @After
    fun tearDown() {
        db.close()
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `a title added to the library while its details load stays there`() = runTest {
        store()

        refresh { mangaRepository.updateFavorite(MANGA_ID, true) }

        stored().favorite shouldBe true
        stored().description shouldBe NEW_DESCRIPTION
    }

    @Test
    fun `a title picked while the details load stays and so do its downloads`() = runTest {
        store()
        File(downloads, TITLE).mkdir()

        refresh { modifyManga.setAltTitle(MANGA_ID, ALT_TITLE) }

        stored().user_title shouldBe ALT_TITLE
        downloads.list()?.toList() shouldBe listOf(ALT_TITLE)
    }

    @Test
    fun `when MangaDex drops the picked title the downloads move to the original one`() = runTest {
        store { user_title = ALT_TITLE }
        File(downloads, ALT_TITLE).mkdir()

        refresh(altTitles = listOf("Another title"))

        stored().user_title shouldBe null
        downloads.list()?.toList() shouldBe listOf(TITLE)
    }

    @Test
    fun `the downloads move too when the page closes while the title is reset`() = runTest {
        store { user_title = ALT_TITLE }
        File(downloads, ALT_TITLE).mkdir()
        val page = launch { refresh(altTitles = listOf("Another title")) }
        coEvery { mangaRepository.updateManga(any()) } coAnswers
            {
                db.mangaDao().updateManga(firstArg<Manga>().toEntity())
                page.cancel()
                yield()
            }

        page.join()

        stored().user_title shouldBe null
        downloads.list()?.toList() shouldBe listOf(TITLE)
    }

    @Test
    fun `a title added to the library while its chapters are counted stays there`() = runTest {
        store()

        count(1, 4) { mangaRepository.updateFavorite(MANGA_ID, true) }

        stored().favorite shouldBe true
        stored().missing_chapters shouldBe "2"
    }

    @Test
    fun `a filter set while the chapters of a title without gaps are counted stays set`() =
        runTest {
            store()

            count(1, 2) {
                mangaRepository.updateChapterFlags(
                    stored().apply { chapter_flags = Manga.CHAPTER_SHOW_UNREAD },
                )
            }

            stored().chapter_flags shouldBe Manga.CHAPTER_SHOW_UNREAD
        }

    @Test
    fun `counting the chapters of a title without gaps saves nothing`() = runTest {
        store()

        count(1, 2)

        coVerify(exactly = 0) { mangaRepository.updateMissingChapters(any(), any()) }
    }

    @Test
    fun `a title that becomes completed while it is added to the library stays there`() = runTest {
        store {
            status = SManga.PUBLICATION_COMPLETE
            last_chapter_number = 2
        }

        count(1, 2) { mangaRepository.updateFavorite(MANGA_ID, true) }

        stored().status shouldBe SManga.COMPLETED
        stored().favorite shouldBe true
    }

    /** Refreshes the title as its page does. [meanwhile] runs before the details arrive. */
    private suspend fun refresh(
        altTitles: List<String> = listOf(ALT_TITLE),
        meanwhile: suspend () -> Unit = {},
    ) {
        val fromSite =
            SManga.create().apply {
                title = TITLE
                description = NEW_DESCRIPTION
                setAltTitles(altTitles)
            }
        coEvery { mangaDex.getMangaDetails(any(), any()) } coAnswers
            {
                meanwhile()
                Ok(fromSite to emptyList())
            }
        MangaUpdateCoordinator().update(stored().toMangaItem(), isMerging = false).toList()
    }

    /** Counts the missing chapters. [meanwhile] runs before the chapters are read. */
    private suspend fun count(vararg chapters: Int, meanwhile: suspend () -> Unit = {}) {
        val title = stored()
        coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } coAnswers
            {
                meanwhile()
                chapters.map { chapter(it) }
            }
        UpdateMangaStatusAndMissingChapterCount(
            mangaRepository,
            chapterRepository,
            downloadManager,
        )(
            title,
        )
    }

    private suspend fun store(changes: Manga.() -> Unit = {}) {
        val title = Manga.create("/title/$MANGA_UUID", TITLE).apply { id = MANGA_ID }
        mangaRepository.insertManga(title.apply(changes))
    }

    private suspend fun stored(): Manga = mangaRepository.getMangaById(MANGA_ID)!!

    private fun chapter(number: Int) =
        Chapter.create().apply {
            id = number.toLong()
            manga_id = MANGA_ID
            url = "/chapter/$number"
            name = "Ch.$number"
            chapter_txt = "Ch.$number"
            chapter_number = number.toFloat()
        }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val TITLE = "Title"
        const val ALT_TITLE = "Alternative title"
        const val NEW_DESCRIPTION = "New description"
    }
}
