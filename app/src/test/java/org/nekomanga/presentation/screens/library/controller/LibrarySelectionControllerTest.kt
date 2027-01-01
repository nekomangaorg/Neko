package org.nekomanga.presentation.screens.library.controller

import androidx.work.WorkManager
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.ChapterImpl
import eu.kanade.tachiyomi.data.database.models.MangaImpl
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.follows.StatusSyncJob
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.screens.library.LibraryScreenEvent
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.category.GetCategoriesUseCase
import org.nekomanga.usecases.category.ModifyCategoryUseCase
import org.nekomanga.usecases.chapters.ChapterUseCases
import tachiyomi.core.preference.InMemoryPreferenceStore

@ExtendWith(InjektResetExtension::class)
class LibrarySelectionControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var mangadexPreferences: MangaDexPreferences
    private lateinit var mangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockCoverCache: CoverCache
    private lateinit var mockChapterRepository: ChapterRepository
    private lateinit var mockMangaRepository: MangaRepository
    private lateinit var mockDownloadManager: DownloadManager
    private lateinit var mockWorkManager: WorkManager
    private lateinit var mockChapterItemFilter: ChapterItemFilter
    private lateinit var mockChapterUseCases: ChapterUseCases
    private lateinit var mockGetCategories: GetCategoriesUseCase
    private lateinit var mockModifyCategory: ModifyCategoryUseCase
    private lateinit var categoryUseCases: CategoryUseCases

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        mockkStatic("eu.kanade.tachiyomi.util.system.CoroutinesExtensionsKt")
        every { any<CoroutineScope>().launchIO(any()) } answers
            {
                firstArg<CoroutineScope>()
                    .launch(UnconfinedTestDispatcher(testDispatcher.scheduler), block = secondArg())
            }
        every { any<CoroutineScope>().launchNonCancellable(any()) } answers
            {
                val block = secondArg<suspend CoroutineScope.() -> Unit>()
                firstArg<CoroutineScope>().launch(
                    UnconfinedTestDispatcher(testDispatcher.scheduler),
                ) {
                    withContext(NonCancellable, block)
                }
            }

        preferenceStore = InMemoryPreferenceStore()
        libraryPreferences = LibraryPreferences(preferenceStore)
        mangadexPreferences = MangaDexPreferences(preferenceStore)
        mangaDetailsPreferences = MangaDetailsPreferences(preferenceStore)

        mockPreferences = mockk(relaxed = true)
        mockCoverCache = mockk(relaxed = true)
        mockChapterRepository = mockk(relaxed = true)
        mockMangaRepository = mockk(relaxed = true)
        mockDownloadManager = mockk(relaxed = true)
        every { mockDownloadManager.queueState } returns MutableStateFlow(emptyList())
        mockWorkManager = mockk(relaxed = true)
        mockChapterItemFilter = mockk(relaxed = true)
        every {
            mockChapterItemFilter.filterChaptersByScanlatorsAndLanguage(any(), any(), any(), any())
        } answers { firstArg() }
        mockChapterUseCases = mockk(relaxed = true)
        mockGetCategories = mockk(relaxed = true)
        coEvery { mockGetCategories.getCategoriesForManga(any()) } returns emptyList()
        mockModifyCategory = mockk(relaxed = true)
        categoryUseCases = mockk()
        every { categoryUseCases.getCategories } returns mockGetCategories
        every { categoryUseCases.modifyCategory } returns mockModifyCategory
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): LibrarySelectionControllerImpl {
        return LibrarySelectionControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            libraryPreferences = libraryPreferences,
            mangadexPreferences = mangadexPreferences,
            mangaDetailsPreferences = mangaDetailsPreferences,
            preferences = mockPreferences,
            coverCache = mockCoverCache,
            chapterRepository = mockChapterRepository,
            mangaRepository = mockMangaRepository,
            downloadManager = mockDownloadManager,
            workManager = mockWorkManager,
            chapterItemFilter = mockChapterItemFilter,
            chapterUseCases = mockChapterUseCases,
            categoryUseCases = categoryUseCases,
        )
    }

    private fun createLibraryMangaItem(
        mangaId: Long,
        url: String = "https://mangadex.org/title/$mangaId",
    ): LibraryMangaItem {
        return LibraryMangaItem(
            displayManga =
                DisplayManga(
                    mangaId = mangaId,
                    inLibrary = true,
                    currentArtwork = Artwork(mangaId = mangaId),
                    url = url,
                    originalTitle = "Manga $mangaId",
                    userTitle = "",
                ),
            userCover = null,
            dynamicCover = null,
            url = url,
        )
    }

    private fun createDbManga(mangaId: Long): MangaImpl {
        return MangaImpl().apply {
            id = mangaId
            title = "Manga $mangaId"
            url = "/title/uuid-$mangaId"
            favorite = true
        }
    }

    private fun createDbChapter(id: Long, mangaId: Long, read: Boolean = false): ChapterImpl {
        return ChapterImpl().apply {
            this.id = id
            this.manga_id = mangaId
            this.read = read
            this.name = "Ch. $id"
            this.url = "/chapter/$id"
            this.mangadex_chapter_id = "ch-$id"
        }
    }

    @Nested
    inner class MultiSelectAndLongClick {

        @Test
        fun `given items in category when selectAllLibraryMangaItems toggles then selects and clears`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item1 = createLibraryMangaItem(1L)
                val item2 = createLibraryMangaItem(2L)
                val item3 = createLibraryMangaItem(3L)

                controller.libraryItemLongClick(item3)
                advanceUntilIdle()

                // When: select all in category [1, 2]
                controller.selectAllLibraryMangaItems(listOf(item1, item2))
                advanceUntilIdle()

                // Then
                controller.state.value.selectedItems.map {
                    it.displayManga.mangaId
                } shouldContainExactly listOf(3L, 1L, 2L)

                // When: called again when all in category are selected
                controller.selectAllLibraryMangaItems(listOf(item1, item2))
                advanceUntilIdle()

                // Then: only item3 remains
                controller.state.value.selectedItems.map {
                    it.displayManga.mangaId
                } shouldContainExactly listOf(3L)
            }

        @Test
        fun `given concurrent long-clicks when category lookup suspends then avoids stale selection`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item = createLibraryMangaItem(10L)
                val categoryGate = CompletableDeferred<List<CategoryItem>>()
                val expectedCategory =
                    CategoryItem(id = 1, name = "Action", sortOrder = LibrarySort.Title)
                coEvery { mockGetCategories.getCategoriesForManga(10L) } coAnswers
                    {
                        categoryGate.await()
                    }

                // When: two rapid long-clicks before first category lookup completes
                controller.libraryItemLongClick(item)
                controller.libraryItemLongClick(item)
                categoryGate.complete(listOf(expectedCategory))
                advanceUntilIdle()

                // Then: first adds, second removes cleanly without duplicate
                controller.state.value.selectedItems.shouldBeEmpty()
            }
    }

    @Nested
    inner class AtomicBulkActions {

        @Test
        fun `given selected items when deleteSelectedLibraryMangaItems double-tapped then deletes once`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item1 = createLibraryMangaItem(1L)
                val dbManga1 = createDbManga(1L)
                coEvery { mockMangaRepository.getMangaByIds(listOf(1L)) } returns listOf(dbManga1)

                controller.libraryItemLongClick(item1)
                advanceUntilIdle()

                // When: double-tap delete
                controller.deleteSelectedLibraryMangaItems()
                controller.deleteSelectedLibraryMangaItems()
                advanceUntilIdle()

                // Then
                controller.state.value.selectedItems.shouldBeEmpty()
                coVerify(exactly = 1) { mockMangaRepository.getMangaByIds(listOf(1L)) }
                coVerify(exactly = 1) { mockDownloadManager.deleteManga(dbManga1) }
                dbManga1.favorite shouldBe false
                coVerify(exactly = 1) { mockMangaRepository.updateMangaList(listOf(dbManga1)) }
            }

        @Test
        fun `given CancellationException during delete when deleting then rethrows and aborts`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item1 = createLibraryMangaItem(1L)
                val dbManga1 = createDbManga(1L)
                coEvery { mockMangaRepository.getMangaByIds(listOf(1L)) } returns listOf(dbManga1)
                coEvery { mockCoverCache.deleteFromCache(dbManga1) } throws
                    CancellationException("cancelled")

                controller.libraryItemLongClick(item1)
                advanceUntilIdle()

                // When
                controller.deleteSelectedLibraryMangaItems()
                advanceUntilIdle()

                // Then: CancellationException aborted the loop before deleteManga, favorite=false,
                // or updateMangaList
                dbManga1.favorite shouldBe true
                coVerify(exactly = 0) { mockDownloadManager.deleteManga(any()) }
                coVerify(exactly = 0) { mockMangaRepository.updateMangaList(any()) }
            }

        @Test
        fun `given selected items when markChapters is double-tapped then marks once and clears`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item1 = createLibraryMangaItem(1L)
                val dbManga1 = createDbManga(1L)
                val dbChapter = createDbChapter(100L, 1L)
                coEvery { mockMangaRepository.getMangaByIds(listOf(1L)) } returns listOf(dbManga1)
                coEvery { mockChapterRepository.getChaptersForMangaIds(listOf(1L)) } returns
                    listOf(dbChapter)

                controller.libraryItemLongClick(item1)
                advanceUntilIdle()

                // When
                val action = ChapterMarkActions.Read()
                controller.markChapters(action)
                controller.markChapters(action)
                advanceUntilIdle()

                // Then
                controller.state.value.selectedItems.shouldBeEmpty()
                coVerify(exactly = 1) { mockChapterUseCases.markChapters(action, any()) }
                coVerify(exactly = 1) {
                    mockChapterUseCases.markChaptersRemote(action, any(), any())
                }
            }

        @Test
        fun `given selected items when downloadChapters DownloadUnread double-tapped then downloads once`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item1 = createLibraryMangaItem(1L)
                val dbManga1 = createDbManga(1L)
                val unreadChapter = createDbChapter(10L, 1L, read = false)
                val readChapter = createDbChapter(11L, 1L, read = true)
                coEvery { mockMangaRepository.getMangaByIds(listOf(1L)) } returns listOf(dbManga1)
                coEvery { mockChapterRepository.getChaptersForMangaIds(listOf(1L)) } returns
                    listOf(unreadChapter, readChapter)

                controller.libraryItemLongClick(item1)
                advanceUntilIdle()

                // When
                controller.downloadChapters(DownloadAction.DownloadUnread)
                controller.downloadChapters(DownloadAction.DownloadUnread)
                advanceUntilIdle()

                // Then
                controller.state.value.selectedItems.shouldBeEmpty()
                verify(exactly = 1) {
                    mockDownloadManager.downloadChapters(
                        dbManga1,
                        match { chapters -> chapters.map { it.id } == listOf(10L) },
                    )
                }
            }

        @Test
        fun `given selected items when shareSelectedManga double-tapped then emits one event and clears`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val item1 = createLibraryMangaItem(1L, url = "https://mangadex.org/title/1")
                val item2 = createLibraryMangaItem(2L, url = "https://mangadex.org/title/2")

                controller.libraryItemLongClick(item1)
                controller.libraryItemLongClick(item2)
                advanceUntilIdle()

                // When
                controller.shareSelectedManga()
                controller.shareSelectedManga()

                // Then
                controller.state.value.selectedItems.shouldBeEmpty()
                val event = controller.events.first()
                event shouldBe
                    LibraryScreenEvent.ShareManga(
                        "https://mangadex.org/title/1\nhttps://mangadex.org/title/2",
                    )
            }

        @Test
        fun `given selected items when syncMangaToDex double-tapped then starts job once and clears`() =
            runTest(testDispatcher) {
                // Given
                mockkObject(StatusSyncJob)
                every { StatusSyncJob.startSelectedNow(any(), any()) } just runs

                val controller = createController()
                val item1 = createLibraryMangaItem(1L)
                val item2 = createLibraryMangaItem(2L)
                controller.libraryItemLongClick(item1)
                controller.libraryItemLongClick(item2)
                advanceUntilIdle()

                // When
                controller.syncMangaToDex()
                controller.syncMangaToDex()
                advanceUntilIdle()

                // Then
                controller.state.value.selectedItems.shouldBeEmpty()
                verify(exactly = 1) {
                    StatusSyncJob.startSelectedNow(mockWorkManager, listOf(1L, 2L))
                }
            }
    }
}
