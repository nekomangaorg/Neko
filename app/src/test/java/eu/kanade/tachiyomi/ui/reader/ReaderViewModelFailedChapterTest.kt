package eu.kanade.tachiyomi.ui.reader

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.ui.reader.loader.ChapterLoader
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkAll
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.constants.Constants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class ReaderViewModelFailedChapterTest {

    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private var openedChapterScanlator: String? = null

    private lateinit var viewModel: ReaderViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
        Injekt = InjektScope(DefaultRegistrar())

        val manga =
            Manga.create("/title/$MANGA_UUID", "Title").apply {
                id = MANGA_ID
                viewer_flags = 0
            }
        coEvery { mangaRepository.getMangaById(MANGA_ID) } returns manga
        val chapterRepository: ChapterRepository = mockk(relaxed = true)
        coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } answers
            {
                (1L..4L).map { chapterId ->
                    Chapter.create().apply {
                        id = chapterId
                        manga_id = MANGA_ID
                        url = "/chapter/$chapterId"
                        name = "Ch.$chapterId"
                        chapter_txt = "Ch.$chapterId"
                        if (chapterId == OPENED_CHAPTER_ID) scanlator = openedChapterScanlator
                    }
                }
            }

        val chapterItemFilter: ChapterItemFilter = mockk()
        every { chapterItemFilter.filterChaptersForReader(any(), any(), any(), any()) } answers
            {
                firstArg()
            }

        val libraryPreferences: LibraryPreferences = mockk()
        every { libraryPreferences.enableLocalChapters() } returns preference(false)
        val mangaDexPreferences: MangaDexPreferences = mockk()
        every { mangaDexPreferences.readingSync() } returns preference(false)
        val preferences: PreferencesHelper = mockk(relaxed = true)
        val mangaDetailsPreferences: MangaDetailsPreferences = mockk(relaxed = true)
        every { mangaDetailsPreferences.sortChapterOrder() } returns preference(0)
        val sourceManager: SourceManager = mockk(relaxed = true)
        val downloadManager: DownloadManager = mockk(relaxed = true)
        val storageManager: StorageManager = mockk(relaxed = true)
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(mangaDexPreferences)
        Injekt.addSingleton(storageManager)
        Injekt.addSingleton(preferences)
        Injekt.addSingleton(mangaDetailsPreferences)
        Injekt.addSingleton(chapterItemFilter)
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
        Injekt.addSingleton<Application>(mockk(relaxed = true))

        val readerPreferences: ReaderPreferences = mockk(relaxed = true)
        every { readerPreferences.defaultReadingMode() } returns preference(0)
        val securityPreferences: SecurityPreferences = mockk(relaxed = true)
        every { securityPreferences.incognitoMode() } returns preference(true)

        mockkObject(NotificationReceiver.Companion)
        every { NotificationReceiver.dismissNotification(any(), any(), any()) } just runs
        mockkConstructor(ChapterLoader::class)
        coEvery { anyConstructed<ChapterLoader>().loadChapter(any()) } throws
            SocketTimeoutException("timeout")

        viewModel =
            ReaderViewModel(
                savedState = SavedStateHandle(),
                appDatabase = mockk(relaxed = true),
                chapterRepository = chapterRepository,
                historyRepository = mockk(relaxed = true),
                readingHistoryStatRepository = mockk<ReadingHistoryStatRepository>(relaxed = true),
                mangaRepository = mangaRepository,
                trackRepository = mockk(relaxed = true),
                sourceManager = sourceManager,
                downloadManager = downloadManager,
                coverCache = mockk(relaxed = true),
                preferences = preferences,
                mangaDexPreferences = mangaDexPreferences,
                readerPreferences = readerPreferences,
                securityPreferences = securityPreferences,
                chapterItemFilter = chapterItemFilter,
                storageManager = storageManager,
                mangaDetailsPreferences = mangaDetailsPreferences,
            )
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given a Komga chapter fails to load when init returns then the failed chapter is Komga`() =
        runTest {
            openedChapterScanlator = MergeType.Komga.scanlatorName

            assertTrue(viewModel.init(MANGA_ID, OPENED_CHAPTER_ID).isFailure)
            assertEquals(MergeType.Komga, viewModel.failedChapterMergeType())
        }

    @Test
    fun `given a Komga chapter with a group fails to load then the failed chapter is still Komga`() =
        runTest {
            openedChapterScanlator =
                MergeType.Komga.scanlatorName + Constants.SCANLATOR_SEPARATOR + "Group A"

            assertTrue(viewModel.init(MANGA_ID, OPENED_CHAPTER_ID).isFailure)
            assertEquals(MergeType.Komga, viewModel.failedChapterMergeType())
        }

    @Test
    fun `given a MangaDex chapter fails to load then no merge type is reported`() = runTest {
        openedChapterScanlator = "Group A"

        assertTrue(viewModel.init(MANGA_ID, OPENED_CHAPTER_ID).isFailure)
        assertNull(viewModel.failedChapterMergeType())
    }

    @Test
    fun `given the manga is missing when init returns then no merge type is reported`() = runTest {
        openedChapterScanlator = MergeType.Komga.scanlatorName
        coEvery { mangaRepository.getMangaById(MANGA_ID) } returns null

        assertFalse(viewModel.init(MANGA_ID, OPENED_CHAPTER_ID).getOrThrow())
        assertNull(viewModel.failedChapterMergeType())
    }

    private fun <T : Any> preference(value: T): Preference<T> = mockk {
        every { get() } returns value
    }

    private companion object {
        const val MANGA_ID = 1L
        const val OPENED_CHAPTER_ID = 3L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
    }
}
