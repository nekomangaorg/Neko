package org.nekomanga.presentation.screens.library.controller

import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.library.LibraryGroup
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibrarySort
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.manga.LibraryMangaItem
import org.nekomanga.presentation.screens.library.LibraryCategoryItem
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.category.GetCategoriesUseCase
import org.nekomanga.usecases.category.ModifyCategoryUseCase
import org.nekomanga.usecases.library.UpdateLibraryUseCase
import tachiyomi.core.preference.InMemoryPreferenceStore

@ExtendWith(InjektResetExtension::class)
class LibraryCategoryControllerTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var mockGetCategories: GetCategoriesUseCase
    private lateinit var mockModifyCategory: ModifyCategoryUseCase
    private lateinit var categoryUseCases: CategoryUseCases
    private lateinit var mockUpdateLibraryUseCase: UpdateLibraryUseCase
    private lateinit var categoriesFlow: MutableStateFlow<List<CategoryItem>>

    private var libraryItems: List<LibraryCategoryItem> = emptyList()
    private var allCollapsed: Boolean = false
    private var clearSelectedCalls: Int = 0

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
        categoriesFlow = MutableStateFlow(emptyList())

        mockGetCategories = mockk(relaxed = true)
        every { mockGetCategories.observe() } returns categoriesFlow
        mockModifyCategory = mockk(relaxed = true)
        categoryUseCases = mockk()
        every { categoryUseCases.getCategories } returns mockGetCategories
        every { categoryUseCases.modifyCategory } returns mockModifyCategory

        mockUpdateLibraryUseCase = mockk()
        coEvery { mockUpdateLibraryUseCase(any(), any()) } returns true

        libraryItems = emptyList()
        allCollapsed = false
        clearSelectedCalls = 0
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun TestScope.createController(): LibraryCategoryControllerImpl {
        return LibraryCategoryControllerImpl(
            scope =
                CoroutineScope(
                    backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler),
                ),
            getLibraryItems = { libraryItems },
            getAllCollapsed = { allCollapsed },
            onClearSelectedManga = { clearSelectedCalls++ },
            libraryPreferences = libraryPreferences,
            categoryUseCases = categoryUseCases,
            updateLibraryUseCase = mockUpdateLibraryUseCase,
        )
    }

    private fun createCategoryItem(
        id: Int,
        name: String = "Category $id",
        isDynamic: Boolean = false,
    ): CategoryItem {
        return CategoryItem(
            id = id,
            name = name,
            order = id,
            sortOrder = LibrarySort.Title,
            isDynamic = isDynamic,
        )
    }

    private fun createLibraryMangaItem(mangaId: Long): LibraryMangaItem {
        return LibraryMangaItem(
            displayManga =
                DisplayManga(
                    mangaId = mangaId,
                    inLibrary = true,
                    currentArtwork = Artwork(mangaId = mangaId),
                    url = "/manga/$mangaId",
                    originalTitle = "Title $mangaId",
                    userTitle = "",
                ),
            userCover = null,
            dynamicCover = null,
            url = "/manga/$mangaId",
        )
    }

    @Nested
    inner class CategoryClicks {

        @Test
        fun `given static category when categoryItemClick is called twice then collapsedCategories toggles`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val category = createCategoryItem(id = 42, isDynamic = false)

                // When: collapse
                controller.categoryItemClick(category)
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedCategories().get() shouldContainExactly setOf("42")

                // When: expand
                controller.categoryItemClick(category)
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedCategories().get() shouldBe emptySet()
            }

        @Test
        fun `given dynamic category when categoryItemClick is called twice then collapsedDynamicCategories toggles`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                libraryPreferences.groupBy().set(LibraryGroup.ByStatus)
                val category = createCategoryItem(id = -1, name = "Ongoing", isDynamic = true)
                val expectedKey =
                    controller.dynamicCategoryName(LibraryGroup.ByStatus.type, "Ongoing")

                // When: collapse
                controller.categoryItemClick(category)
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedDynamicCategories().get() shouldContainExactly
                    setOf(expectedKey)

                // When: expand
                controller.categoryItemClick(category)
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedDynamicCategories().get() shouldBe emptySet()
            }
    }

    @Nested
    inner class CategoryMutations {

        @Test
        fun `given new category name when addNewCategory is called then modifyCategory adds it`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()

                // When
                controller.addNewCategory("Favorites")
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockModifyCategory.addNewCategory("Favorites") }
            }

        @Test
        fun `given ByCategory grouping when editCategories is called then updates and clears`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                libraryPreferences.groupBy().set(LibraryGroup.ByCategory)
                val mangaList = listOf(createLibraryMangaItem(1L).displayManga)
                val categories = listOf(createCategoryItem(id = 1))

                // When
                controller.editCategories(mangaList, categories)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) {
                    mockModifyCategory.setMangaCategories(mangaList, categories)
                }
                clearSelectedCalls shouldBe 1
                libraryPreferences.groupBy().get() shouldBe LibraryGroup.ByCategory
            }

        @Test
        fun `given category when sort and ascending clicks are invoked then modifyCategory updates sort`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val category = createCategoryItem(id = 3)

                // When
                controller.categoryAscendingClick(category)
                controller.categoryItemLibrarySortClick(category, LibrarySort.DateAdded)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockModifyCategory.updateCategorySortAscending(category) }
                coVerify(exactly = 1) {
                    mockModifyCategory.updateCategoryLibrarySort(category, LibrarySort.DateAdded)
                }
            }
    }

    @Nested
    inner class CollapseExpandAndRefresh {

        @Test
        fun `given static categories when collapseExpandAllCategories toggles then all collapse and expand`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val cat1 = createCategoryItem(id = 1)
                val cat2 = createCategoryItem(id = 2)
                libraryItems =
                    listOf(
                        LibraryCategoryItem(categoryItem = cat1, libraryItems = emptyList()),
                        LibraryCategoryItem(categoryItem = cat2, libraryItems = emptyList()),
                    )
                allCollapsed = false

                // When: collapse all
                controller.collapseExpandAllCategories()
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedCategories().get() shouldContainExactly setOf("1", "2")

                // Given: all collapsed now true
                allCollapsed = true

                // When: expand all
                controller.collapseExpandAllCategories()
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedCategories().get() shouldBe emptySet()
            }

        @Test
        fun `given dynamic categories when collapseExpandAllCategories toggles then toggles all`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                libraryPreferences.groupBy().set(LibraryGroup.ByStatus)
                val cat1 = createCategoryItem(id = 1, name = "Ongoing", isDynamic = true)
                val cat2 = createCategoryItem(id = 2, name = "Completed", isDynamic = true)
                libraryItems =
                    listOf(
                        LibraryCategoryItem(categoryItem = cat1, libraryItems = emptyList()),
                        LibraryCategoryItem(categoryItem = cat2, libraryItems = emptyList()),
                    )
                allCollapsed = false

                // When: collapse all
                controller.collapseExpandAllCategories()
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedDynamicCategories().get() shouldContainExactly
                    setOf(
                        controller.dynamicCategoryName(LibraryGroup.ByStatus.type, "Ongoing"),
                        controller.dynamicCategoryName(LibraryGroup.ByStatus.type, "Completed"),
                    )

                // Given
                allCollapsed = true

                // When: expand all
                controller.collapseExpandAllCategories()
                advanceUntilIdle()

                // Then
                libraryPreferences.collapsedDynamicCategories().get() shouldBe emptySet()
            }

        @Test
        fun `given static category when refreshCategory is called then updateLibraryUseCase runs with null mangaIds`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val category = createCategoryItem(id = 5, isDynamic = false)

                // When
                controller.refreshCategory(category)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockUpdateLibraryUseCase(category, null) }
            }

        @Test
        fun `given dynamic category when refreshCategory runs then passes matched mangaIds`() =
            runTest(testDispatcher) {
                // Given
                val controller = createController()
                val category = createCategoryItem(id = -1, name = "Ongoing", isDynamic = true)
                libraryItems =
                    listOf(
                        LibraryCategoryItem(
                            categoryItem = category,
                            libraryItems =
                                listOf(createLibraryMangaItem(10L), createLibraryMangaItem(20L)),
                        ),
                    )

                // When
                controller.refreshCategory(category)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockUpdateLibraryUseCase(category, listOf(10L, 20L)) }
            }

        @Test
        fun `given CancellationException when refreshCategory runs then cancels job`() =
            runTest(testDispatcher) {
                // Given
                var launchedJob: Job? = null
                every { any<CoroutineScope>().launchNonCancellable(any()) } answers
                    {
                        val block = secondArg<suspend CoroutineScope.() -> Unit>()
                        firstArg<CoroutineScope>()
                            .launch(UnconfinedTestDispatcher(testDispatcher.scheduler)) {
                                withContext(NonCancellable, block)
                            }
                            .also { launchedJob = it }
                    }
                val controller = createController()
                val category = createCategoryItem(id = 7, isDynamic = false)
                coEvery { mockUpdateLibraryUseCase(category, null) } throws
                    CancellationException("cancelled")

                // When
                controller.refreshCategory(category)
                advanceUntilIdle()

                // Then: CancellationException is rethrown so the job is cancelled
                launchedJob?.isCancelled shouldBe true
            }
    }
}
