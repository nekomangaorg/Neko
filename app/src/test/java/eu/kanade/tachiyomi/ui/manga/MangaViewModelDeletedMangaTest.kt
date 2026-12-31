package eu.kanade.tachiyomi.ui.manga

import android.util.Log
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.launchConfirmed
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.SimpleChapter
import org.nekomanga.domain.chapter.toChapterItem
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.snackbar.SnackbarState
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import org.nekomanga.usecases.tracking.TrackUseCases
import tachiyomi.core.preference.InMemoryPreferenceStore
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

/**
 * The manga page when the database has no row for its manga. An exception in an action fails the
 * test, because runTest reports what the view model's coroutines leave uncaught.
 */
@ExtendWith(InjektResetExtension::class)
class MangaViewModelDeletedMangaTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    /** The manga's row in the database. */
    private val row = MutableStateFlow<Manga?>(null)

    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val downloadManager: DownloadManager = mockk(relaxed = true)
    private val coverCache: CoverCache = mockk(relaxed = true)
    private val chapterUseCases: ChapterUseCases = mockk(relaxed = true)
    private val trackUseCases: TrackUseCases = mockk(relaxed = true)
    private val mangaUpdateCoordinator: MangaUpdateCoordinator = mockk(relaxed = true)
    private val loginHelper: MangaDexLoginHelper = mockk(relaxed = true)
    private val statusHandler: StatusHandler = mockk(relaxed = true)
    private val mangaDexPreferences = MangaDexPreferences(InMemoryPreferenceStore())
    private val snackbarManager = AppSnackbarManager()
    private val warnings = mutableListOf<String>()

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher
        mockkStatic(::launchConfirmed)
        every { launchConfirmed(any()) } answers
            {
                CoroutineScope(mainDispatcherExtension.testDispatcher).launch(block = firstArg())
            }

        coEvery { mangaRepository.getMangaById(MANGA_ID) } answers { row.value }
        every { mangaRepository.observeMangaById(MANGA_ID) } returns row
        val trackManager: TrackManager = mockk(relaxed = true)
        every { trackManager.services } returns hashMapOf()

        Injekt.addSingleton(mockk<PreferencesHelper>(relaxed = true))
        Injekt.addSingleton(mockk<GetDateFormatUseCase>(relaxed = true))
        Injekt.addSingleton(mangaDexPreferences)
        Injekt.addSingleton(LibraryPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(SecurityPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(MangaDetailsPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(coverCache)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(mockk<MangaAggregateRepository>(relaxed = true))
        Injekt.addSingleton(mockk<MergeMangaRepository>(relaxed = true))
        Injekt.addSingleton(mockk<ArtworkRepository>(relaxed = true))
        Injekt.addSingleton(mockk<ChapterRepository>(relaxed = true))
        Injekt.addSingleton(mockk<HistoryRepository>(relaxed = true))
        Injekt.addSingleton(mockk<TrackRepository>(relaxed = true))
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(snackbarManager)
        Injekt.addSingleton(mockk<ChapterItemFilter>(relaxed = true))
        Injekt.addSingleton(mockk<SourceManager>(relaxed = true))
        Injekt.addSingleton(loginHelper)
        Injekt.addSingleton(statusHandler)
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(mangaUpdateCoordinator)
        Injekt.addSingleton(mockk<StorageManager>(relaxed = true))
        Injekt.addSingleton(chapterUseCases)
        Injekt.addSingleton(trackUseCases)
        Injekt.addSingleton(mockk<CategoryUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<MangaUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))

        Timber.plant(
            object : Timber.Tree() {
                override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                    if (priority == Log.WARN) warnings += message
                }
            },
        )
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
        unmockkAll()
    }

    @Test
    fun `given the manga is missing when the page opens then it says so and does not refresh`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            setOnline()

            val viewModel = MangaViewModel(MANGA_ID)
            assertTrue(viewModel.saysNotFound(), "in the first state")

            advanceUntilIdle()
            assertTrue(viewModel.saysNotFound(), "once its work is done")
            verify(exactly = 0) { mangaUpdateCoordinator.update(any(), any()) }
        }

    @Test
    fun `given a manga with no details when the page opens then it refreshes`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            setOnline()

            val viewModel = openPage(manga(initialized = false))

            assertFalse(viewModel.saysNotFound())
            verify(exactly = 1) { mangaUpdateCoordinator.update(any(), any()) }
        }

    @Test
    fun `given an open page when its manga is deleted then the page says so`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val viewModel = openPage(manga())
            assertFalse(viewModel.saysNotFound())

            row.value = null
            advanceUntilIdle()

            assertTrue(viewModel.saysNotFound())
        }

    @Test
    fun `given a deleted manga when getManga then null`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            assertNull(openThenDelete().getManga())
            assertEquals(listOf(NOT_FOUND_LOG), warnings)
        }

    @Test
    fun `given a deleted manga when onRefresh then no update and no spinner`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            setOnline()
            val viewModel = openThenDelete()

            viewModel.onRefresh()
            advanceUntilIdle()

            verify(exactly = 0) { mangaUpdateCoordinator.update(any(), any()) }
            assertFalse(viewModel.mangaDetailScreenState.value.general.isRefreshing)
            assertEquals(listOf(NOT_FOUND_LOG), warnings)
        }

    @Test
    fun `given the manga is deleted during a refresh when it succeeds then no trackers, sync or error`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val snackbars = mutableListOf<SnackbarState>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                snackbarManager.events.toList(snackbars)
            }
            setOnline()
            mangaDexPreferences.readingSync().set(true)
            every { loginHelper.isLoggedIn() } returns true
            every { mangaUpdateCoordinator.update(any(), any()) } returns
                flow {
                    row.value = null
                    emit(MangaResult.Success)
                }
            val viewModel = openPage(manga())

            viewModel.onRefresh()
            advanceUntilIdle()

            coVerify(exactly = 0) { trackUseCases.autoAddTrackers(any(), any(), any(), any()) }
            coVerify(exactly = 0) { statusHandler.getReadChapterIds(any()) }
            assertEquals(emptyList<SnackbarState>(), snackbars)
            assertFalse(viewModel.mangaDetailScreenState.value.general.isRefreshing)
            // The trackers and the reading sync each look for the manga
            assertEquals(listOf(NOT_FOUND_LOG, NOT_FOUND_LOG), warnings)
        }

    @Test
    fun `given the manga is deleted before a new sort is saved then nothing is written`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val viewModel = openPage(manga())

            viewModel.changeSortOption(null)
            row.value = null
            advanceUntilIdle()

            coVerify(exactly = 0) { mangaRepository.updateManga(any()) }
            coVerify(exactly = 0) { mangaRepository.updateChapterFlags(any<Manga>()) }
            assertEquals(listOf(NOT_FOUND_LOG), warnings)
        }

    @Test
    fun `given a deleted manga when an action needs it then it writes nothing and logs one line`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            val viewModel = openThenDelete()
            val chapters = listOf(SimpleChapter.create().toChapterItem())
            val cover = Artwork(mangaId = MANGA_ID, cover = "https://example.org/cover.jpg")
            val actions =
                mapOf<String, MangaViewModel.() -> Unit>(
                    "changeScanlatorOption" to { changeScanlatorOption(null) },
                    "changeLanguageOption" to { changeLanguageOption(null) },
                    "setGlobalOption" to { setGlobalOption(MangaConstants.SetGlobal.Sort) },
                    "downloadChapters" to { downloadChapters(chapters, DownloadAction.Download) },
                    "deleteChapters" to { deleteChapters(chapters) },
                    "markChapters" to { markChapters(chapters, ChapterMarkActions.Read()) },
                    "createMangaFolder" to { createMangaFolder() },
                    "searchTracker" to { searchTracker("Title", mockk(relaxed = true)) },
                    "setCover" to { setCover(cover) },
                    "resetCover" to { resetCover() },
                )

            val logged = actions.mapValues { (_, action) ->
                warnings.clear()
                viewModel.action()
                advanceUntilIdle()
                warnings.toList()
            }

            assertEquals(actions.mapValues { listOf(NOT_FOUND_LOG) }, logged)
            coVerify(exactly = 0) {
                mangaRepository.updateManga(any())
                mangaRepository.updateScanlatorFilter(any())
                mangaRepository.updateLanguageFilter(any())
                mangaRepository.updateChapterFlags(any<Manga>())
                chapterUseCases.markChapters(any(), any())
                trackUseCases.searchTracker.awaitNonFlow(any(), any(), any(), any())
            }
            verify(exactly = 0) {
                downloadManager.downloadChapters(any(), any(), any())
                downloadManager.deleteChapters(any(), any())
                downloadManager.createMangaFolder(any())
                coverCache.setCustomCoverToCache(any(), any<String>())
                coverCache.deleteCustomCover(any())
            }
        }

    private fun TestScope.openPage(manga: Manga): MangaViewModel {
        row.value = manga
        return MangaViewModel(MANGA_ID).also { advanceUntilIdle() }
    }

    private fun TestScope.openThenDelete(): MangaViewModel =
        openPage(manga()).also {
            row.value = null
            advanceUntilIdle()
        }

    private fun MangaViewModel.saysNotFound(): Boolean =
        mangaDetailScreenState.value.general.mangaNotFound

    private fun setOnline() {
        every { downloadManager.networkStateFlow() } returns
            flowOf(NetworkState(isConnected = true, isValidated = true, isUnmetered = true))
    }

    private fun manga(initialized: Boolean = true): Manga =
        Manga.create("/title/$MANGA_UUID", "Title").apply {
            id = MANGA_ID
            this.initialized = initialized
        }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val NOT_FOUND_LOG = "Manga $MANGA_ID not found in database"
    }
}
