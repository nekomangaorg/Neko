package org.nekomanga.presentation.screens.library

import android.util.Log
import androidx.lifecycle.viewModelScope
import androidx.work.WorkManager
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.database.models.CategoryImpl
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import java.lang.reflect.Modifier
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.library.FilterLibraryMangaUseCase
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import tachiyomi.core.preference.InMemoryPreferenceStore
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class LibraryViewModelTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var securityPreferences: SecurityPreferences
    private lateinit var mangadexPreferences: MangaDexPreferences
    private lateinit var mangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockCoverCache: CoverCache
    private lateinit var mockChapterRepository: ChapterRepository
    private lateinit var mockMangaRepository: MangaRepository
    private lateinit var mockCategoryRepository: CategoryRepository
    private lateinit var mockTrackRepository: TrackRepository
    private lateinit var mockTrackManager: TrackManager
    private lateinit var mockTrackService: TrackService
    private lateinit var mockDownloadManager: DownloadManager
    private lateinit var mockWorkManager: WorkManager
    private lateinit var mockChapterItemFilter: ChapterItemFilter
    private lateinit var mockChapterUseCases: ChapterUseCases
    private lateinit var mockUpdateLibraryUseCase: UpdateLibraryUseCase

    private lateinit var libraryMangaFlow: MutableStateFlow<List<LibraryManga>>
    private lateinit var categoriesFlow: MutableStateFlow<List<Category>>

    private data class RecordedLog(
        val priority: Int,
        val message: String,
        val throwable: Throwable?,
    )

    private class RecordingTree : Timber.Tree() {
        val logs = mutableListOf<RecordedLog>()

        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            logs += RecordedLog(priority = priority, message = message, throwable = t)
        }
    }

    @BeforeEach
    fun setup() {
        Timber.uprootAll()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        every { Dispatchers.Default } returns testDispatcher
        LibraryViewModel.onLowMemory()

        stubPreferences()
        stubRepositories()
        stubManagersAndUseCases()
        registerInjektDependencies()
    }

    private fun stubPreferences() {
        preferenceStore = InMemoryPreferenceStore()
        libraryPreferences = LibraryPreferences(preferenceStore)
        securityPreferences = SecurityPreferences(preferenceStore)
        mangadexPreferences = MangaDexPreferences(preferenceStore)
        mangaDetailsPreferences = MangaDetailsPreferences(preferenceStore)

        mockPreferences = mockk()
        every { mockPreferences.useVividColorHeaders() } returns
            preferenceStore.getBoolean("vivid_color_headers", true)
    }

    private fun stubRepositories() {
        libraryMangaFlow = MutableStateFlow(emptyList())
        categoriesFlow = MutableStateFlow(emptyList())

        mockCoverCache = mockk(relaxed = true)
        mockChapterRepository = mockk(relaxed = true)
        mockMangaRepository = mockk(relaxed = true)
        every { mockMangaRepository.observeLibrary() } returns libraryMangaFlow
        every { mockMangaRepository.observeLastReadMangaIds() } returns flowOf(emptyList())
        every { mockMangaRepository.observeLastFetchedMangaIds() } returns flowOf(emptyList())

        mockCategoryRepository = mockk(relaxed = true)
        every { mockCategoryRepository.observeCategories() } returns categoriesFlow

        mockTrackRepository = mockk(relaxed = true)
        every { mockTrackRepository.observeAllTracks() } returns flowOf(emptyList())
    }

    private fun stubManagersAndUseCases() {
        mockTrackService = mockk()
        every { mockTrackService.id } returns TrackManager.MDLIST
        every { mockTrackService.isLoggedInFlow() } returns flowOf(false)
        every { mockTrackService.isMdList() } returns false

        mockTrackManager = mockk()
        every { mockTrackManager.services } returns
            hashMapOf(TrackManager.MDLIST to mockTrackService)

        mockDownloadManager = mockk(relaxed = true)
        every { mockDownloadManager.getDownloadCountsById(any()) } returns emptyMap()
        every { mockDownloadManager.statusFlow() } returns emptyFlow()
        every { mockDownloadManager.removedChaptersFlow } returns
            MutableSharedFlow<Long>().asSharedFlow()
        every { mockDownloadManager.downloadCacheUpdatedFlow } returns emptyFlow()

        mockWorkManager = mockk(relaxed = true)
        every { mockWorkManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        mockChapterItemFilter = mockk(relaxed = true)
        mockChapterUseCases = mockk(relaxed = true)

        mockUpdateLibraryUseCase = mockk()
        coEvery { mockUpdateLibraryUseCase() } returns true
        coEvery { mockUpdateLibraryUseCase(any(), any()) } returns true
    }

    private fun registerInjektDependencies() {
        val filterLibraryMangaUseCase = FilterLibraryMangaUseCase()
        val categoryUseCases =
            CategoryUseCases(mockMangaRepository, mockCategoryRepository, libraryPreferences)

        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(securityPreferences)
        Injekt.addSingleton(mangadexPreferences)
        Injekt.addSingleton(mangaDetailsPreferences)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockCoverCache)
        Injekt.addSingleton(mockChapterRepository)
        Injekt.addSingleton(mockMangaRepository)
        Injekt.addSingleton(mockCategoryRepository)
        Injekt.addSingleton(mockTrackRepository)
        Injekt.addSingleton(mockTrackManager)
        Injekt.addSingleton(mockDownloadManager)
        Injekt.addSingleton(mockWorkManager)
        Injekt.addSingleton(mockChapterItemFilter)
        Injekt.addSingleton(mockChapterUseCases)
        Injekt.addSingleton(filterLibraryMangaUseCase)
        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(mockUpdateLibraryUseCase)
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
        LibraryViewModel.onLowMemory()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.subscribeToLibraryState(viewModel: LibraryViewModel): Job {
        return backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.libraryScreenState.collect {}
        }
    }

    private fun createLibraryMangaItem(
        mangaId: Long,
        url: String,
        title: String = "Manga $mangaId",
    ): LibraryMangaItem {
        val artwork = Artwork(mangaId = mangaId)
        val displayManga =
            DisplayManga(
                mangaId = mangaId,
                inLibrary = true,
                currentArtwork = artwork,
                url = url,
                originalTitle = title,
                userTitle = "",
            )
        return LibraryMangaItem(
            displayManga = displayManga,
            userCover = null,
            dynamicCover = null,
            url = url,
        )
    }

    private fun createDbLibraryManga(
        mangaId: Long,
        title: String,
        author: String,
        categoryId: Int = 0,
    ): LibraryManga {
        return LibraryManga().apply {
            id = mangaId
            this.title = title
            url = "/title/uuid-$mangaId"
            this.author = author
            status = SManga.ONGOING
            favorite = true
            category = categoryId
        }
    }

    private fun createDbCategory(
        categoryId: Int,
        categoryName: String,
        sortOrder: Int = 0,
    ): Category {
        return CategoryImpl().apply {
            id = categoryId
            name = categoryName
            order = sortOrder
        }
    }

    @Test
    fun `given LibraryViewModel class when inspected via Java reflection then public no-arg constructor exists and instantiates cleanly`() =
        runTest {
            // Given
            val viewModelClass = LibraryViewModel::class.java

            // When
            val noArgConstructor = viewModelClass.getDeclaredConstructor()
            val instance = noArgConstructor.newInstance()
            advanceUntilIdle()

            // Then
            Modifier.isPublic(noArgConstructor.modifiers) shouldBe true
            instance.updateLibrary()
            advanceUntilIdle()
            coVerify(exactly = 1) { mockUpdateLibraryUseCase() }
        }

    @Test
    fun `given full library update requested when updateLibrary called then delegates to updateLibraryUseCase`() =
        runTest {
            // Given
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)

            // When
            viewModel.updateLibrary()
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { mockUpdateLibraryUseCase() }
        }

    @Test
    fun `given non-dynamic category when refreshCategory called then dispatches directly to updateLibraryUseCase with null mangaIds`() =
        runTest {
            // Given
            val regularCategory =
                CategoryItem(
                    id = 4,
                    name = "Sci-Fi",
                    order = 2,
                    sortOrder = LibrarySort.Title,
                    isDynamic = false,
                )
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)

            // When
            viewModel.refreshCategory(regularCategory)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { mockUpdateLibraryUseCase(regularCategory, null) }
        }

    @Test
    fun `given dynamic category matching id isDynamic and name in state when refreshCategory called then dispatches matched mangaIds`() =
        runTest {
            // Given
            libraryPreferences.groupBy().set(LibraryGroup.ByAuthor)
            libraryMangaFlow.value =
                listOf(
                    createDbLibraryManga(mangaId = 10L, title = "Alpha", author = "Oda"),
                    createDbLibraryManga(mangaId = 20L, title = "Beta", author = "Oda"),
                    createDbLibraryManga(mangaId = 30L, title = "Gamma", author = "Kishimoto"),
                )
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            subscribeToLibraryState(viewModel)
            advanceUntilIdle()

            val odaCategoryInState =
                viewModel.libraryScreenState.value.items
                    .first { it.categoryItem.name == "Oda" }
                    .categoryItem
            val requestedDynamicCategory =
                CategoryItem(
                    id = odaCategoryInState.id,
                    name = "Oda",
                    sortOrder = LibrarySort.Unread,
                    isDynamic = true,
                )

            // When
            viewModel.refreshCategory(requestedDynamicCategory)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) {
                mockUpdateLibraryUseCase(requestedDynamicCategory, listOf(10L, 20L))
            }
        }

    @Test
    fun `given dynamic category with mismatched id or name in state when refreshCategory called then no-ops without calling updateLibraryUseCase`() =
        runTest {
            // Given
            libraryPreferences.groupBy().set(LibraryGroup.ByAuthor)
            libraryMangaFlow.value =
                listOf(
                    createDbLibraryManga(mangaId = 10L, title = "Alpha", author = "Oda"),
                )
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            subscribeToLibraryState(viewModel)
            advanceUntilIdle()

            val odaCategoryInState = viewModel.libraryScreenState.value.items.single().categoryItem
            val mismatchedIdCategory = odaCategoryInState.copy(id = odaCategoryInState.id + 99)
            val mismatchedNameCategory = odaCategoryInState.copy(name = "NonExistentAuthor")

            // When
            viewModel.refreshCategory(mismatchedIdCategory)
            viewModel.refreshCategory(mismatchedNameCategory)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { mockUpdateLibraryUseCase(any(), any()) }
        }

    @Test
    fun `given dynamic category matching id and name of non-dynamic category in state when refreshCategory called then no-ops without calling updateLibraryUseCase`() =
        runTest {
            // Given
            libraryPreferences.groupBy().set(LibraryGroup.ByCategory)
            categoriesFlow.value = listOf(createDbCategory(categoryId = 5, categoryName = "Action"))
            libraryMangaFlow.value =
                listOf(
                    createDbLibraryManga(
                        mangaId = 10L,
                        title = "Alpha",
                        author = "Oda",
                        categoryId = 5,
                    ),
                )
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            subscribeToLibraryState(viewModel)
            advanceUntilIdle()

            val actionCategoryInState =
                viewModel.libraryScreenState.value.items
                    .first { it.categoryItem.id == 5 }
                    .categoryItem
            actionCategoryInState.isDynamic shouldBe false

            val dynamicLookalikeCategory =
                CategoryItem(
                    id = 5,
                    name = "Action",
                    sortOrder = LibrarySort.Title,
                    isDynamic = true,
                )

            // When
            viewModel.refreshCategory(dynamicLookalikeCategory)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { mockUpdateLibraryUseCase(any(), any()) }
        }

    @Test
    fun `given selected manga when shareSelectedManga called before collector subscribes then buffered ShareManga event is delivered exactly once on subscription`() =
        runTest {
            // Given
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            subscribeToLibraryState(viewModel)
            advanceUntilIdle()

            val item =
                createLibraryMangaItem(
                    mangaId = 1L,
                    url = "https://mangadex.org/title/uuid-1/manga-1",
                )
            viewModel.selectAllLibraryMangaItems(listOf(item))
            advanceUntilIdle()
            viewModel.libraryScreenState.value.selectedItems shouldHaveSize 1

            // When: shareSelectedManga is invoked BEFORE any collector attaches to events
            viewModel.shareSelectedManga()
            advanceUntilIdle()

            val collectedEvents = mutableListOf<LibraryScreenEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.events.collect { collectedEvents += it }
            }
            advanceUntilIdle()

            val lateSubscriberEvents = mutableListOf<LibraryScreenEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.events.collect { lateSubscriberEvents += it }
            }
            advanceUntilIdle()

            // Then
            viewModel.libraryScreenState.value.selectedItems.shouldBeEmpty()
            collectedEvents shouldContainExactly
                listOf(
                    LibraryScreenEvent.ShareManga("https://mangadex.org/title/uuid-1/manga-1"),
                )
            lateSubscriberEvents.shouldBeEmpty()
        }

    @Test
    fun `given all-blank share URLs in selected items when shareSelectedManga called then emits no event and leaves selection untouched`() =
        runTest {
            // Given
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            subscribeToLibraryState(viewModel)
            advanceUntilIdle()

            val blankItems =
                listOf(
                    createLibraryMangaItem(mangaId = 1L, url = ""),
                    createLibraryMangaItem(mangaId = 2L, url = "   "),
                    createLibraryMangaItem(mangaId = 3L, url = "\t \n"),
                )
            viewModel.selectAllLibraryMangaItems(blankItems)
            advanceUntilIdle()
            viewModel.libraryScreenState.value.selectedItems shouldContainExactly blankItems

            val collectedEvents = mutableListOf<LibraryScreenEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.events.collect { collectedEvents += it }
            }

            // When
            viewModel.shareSelectedManga()
            advanceUntilIdle()

            // Then
            collectedEvents.shouldBeEmpty()
            viewModel.libraryScreenState.value.selectedItems shouldContainExactly blankItems
        }

    @Test
    fun `given mixed valid blank and whitespace-padded duplicate share URLs when shareSelectedManga called then emits trimmed distinct non-blank URLs joined by newline and clears selection`() =
        runTest {
            // Given
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            subscribeToLibraryState(viewModel)
            advanceUntilIdle()

            val selectedItems =
                listOf(
                    createLibraryMangaItem(
                        mangaId = 1L,
                        url = "  https://mangadex.org/title/1/alpha  ",
                    ),
                    createLibraryMangaItem(mangaId = 2L, url = ""),
                    createLibraryMangaItem(mangaId = 3L, url = "   "),
                    createLibraryMangaItem(
                        mangaId = 4L,
                        url = "https://mangadex.org/title/1/alpha",
                    ),
                    createLibraryMangaItem(
                        mangaId = 5L,
                        url = "\thttps://mangadex.org/title/2/beta\n",
                    ),
                )
            viewModel.selectAllLibraryMangaItems(selectedItems)
            advanceUntilIdle()
            viewModel.libraryScreenState.value.selectedItems shouldHaveSize 5

            val collectedEvents = mutableListOf<LibraryScreenEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.events.collect { collectedEvents += it }
            }

            // When
            viewModel.shareSelectedManga()
            advanceUntilIdle()

            // Then
            viewModel.libraryScreenState.value.selectedItems.shouldBeEmpty()
            collectedEvents shouldContainExactly
                listOf(
                    LibraryScreenEvent.ShareManga(
                        "https://mangadex.org/title/1/alpha\nhttps://mangadex.org/title/2/beta",
                    ),
                )
        }

    @Test
    fun `given updateLibraryUseCase throws CancellationException when updateLibrary called then rethrows CancellationException without logging error`() =
        runTest {
            // Given
            val recordingTree = RecordingTree()
            Timber.plant(recordingTree)
            val cancellation = CancellationException("Library update cancelled")
            coEvery { mockUpdateLibraryUseCase() } throws cancellation
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            advanceUntilIdle()

            val scopeJob = viewModel.viewModelScope.coroutineContext[Job]!!
            val jobsBefore = scopeJob.children.toSet()

            // When
            viewModel.updateLibrary()
            val updateJob = (scopeJob.children.toSet() - jobsBefore).single()
            advanceUntilIdle()

            // Then
            updateJob.isCancelled shouldBe true
            recordingTree.logs.filter { it.priority == Log.ERROR }.shouldBeEmpty()
            viewModel.viewModelScope.isActive shouldBe true
        }

    @Test
    fun `given updateLibraryUseCase throws CancellationException when refreshCategory called then rethrows CancellationException without logging error`() =
        runTest {
            // Given
            val recordingTree = RecordingTree()
            Timber.plant(recordingTree)
            val cancellation = CancellationException("Category refresh cancelled")
            val category =
                CategoryItem(
                    id = 3,
                    name = "Action",
                    sortOrder = LibrarySort.Title,
                    isDynamic = false,
                )
            coEvery { mockUpdateLibraryUseCase(category, null) } throws cancellation
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            advanceUntilIdle()

            val scopeJob = viewModel.viewModelScope.coroutineContext[Job]!!
            val jobsBefore = scopeJob.children.toSet()

            // When
            viewModel.refreshCategory(category)
            val refreshJob = (scopeJob.children.toSet() - jobsBefore).single()
            advanceUntilIdle()

            // Then
            refreshJob.isCancelled shouldBe true
            recordingTree.logs.filter { it.priority == Log.ERROR }.shouldBeEmpty()
            viewModel.viewModelScope.isActive shouldBe true
        }

    @Test
    fun `given updateLibraryUseCase throws RuntimeException when updateLibrary called then catches and logs without crashing viewModelScope`() =
        runTest {
            // Given
            val recordingTree = RecordingTree()
            Timber.plant(recordingTree)
            val runtimeFailure = IllegalStateException("WorkManager unavailable")
            coEvery { mockUpdateLibraryUseCase() } throws runtimeFailure andThen true
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            advanceUntilIdle()

            val scopeJob = viewModel.viewModelScope.coroutineContext[Job]!!
            val jobsBefore = scopeJob.children.toSet()

            // When
            viewModel.updateLibrary()
            val failedAttemptJob = (scopeJob.children.toSet() - jobsBefore).single()
            advanceUntilIdle()

            // Subsequent call verifies viewModelScope remains healthy
            viewModel.updateLibrary()
            advanceUntilIdle()

            // Then
            failedAttemptJob.isCompleted shouldBe true
            failedAttemptJob.isCancelled shouldBe false
            viewModel.viewModelScope.isActive shouldBe true
            val errorLogs = recordingTree.logs.filter { it.priority == Log.ERROR }
            errorLogs shouldHaveSize 1
            errorLogs.single().throwable shouldBe runtimeFailure
            errorLogs.single().message shouldContain "Failed to start library update"
            coVerify(exactly = 2) { mockUpdateLibraryUseCase() }
        }

    @Test
    fun `given updateLibraryUseCase throws RuntimeException when refreshCategory called then catches and logs without crashing viewModelScope`() =
        runTest {
            // Given
            val recordingTree = RecordingTree()
            Timber.plant(recordingTree)
            val runtimeFailure = RuntimeException("WorkManager enqueue failed")
            val category =
                CategoryItem(
                    id = 3,
                    name = "Action",
                    sortOrder = LibrarySort.Title,
                    isDynamic = false,
                )
            coEvery { mockUpdateLibraryUseCase(category, null) } throws runtimeFailure andThen true
            val viewModel = LibraryViewModel(mockUpdateLibraryUseCase)
            advanceUntilIdle()

            val scopeJob = viewModel.viewModelScope.coroutineContext[Job]!!
            val jobsBefore = scopeJob.children.toSet()

            // When
            viewModel.refreshCategory(category)
            val failedAttemptJob = (scopeJob.children.toSet() - jobsBefore).single()
            advanceUntilIdle()

            // Subsequent call verifies viewModelScope remains healthy
            viewModel.refreshCategory(category)
            advanceUntilIdle()

            // Then
            failedAttemptJob.isCompleted shouldBe true
            failedAttemptJob.isCancelled shouldBe false
            viewModel.viewModelScope.isActive shouldBe true
            val errorLogs = recordingTree.logs.filter { it.priority == Log.ERROR }
            errorLogs shouldHaveSize 1
            errorLogs.single().throwable shouldBe runtimeFailure
            errorLogs.single().message shouldContain "Failed to refresh category Action"
            coVerify(exactly = 2) { mockUpdateLibraryUseCase(category, null) }
        }
}
