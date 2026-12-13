package org.nekomanga.usecases.library

import android.app.Application
import android.content.Context
import eu.kanade.tachiyomi.data.database.models.Category
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.presentation.screens.library.LibrarySort
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class UpdateLibraryUseCaseTest {

    private lateinit var mockContext: Context
    private lateinit var mockAppContext: Context
    private lateinit var mockStartLibraryUpdate:
        suspend (Context, Category?, List<Long>?) -> Boolean
    private lateinit var mockStopLibraryUpdate: suspend (Context) -> Unit

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        mockAppContext = mockk()
        mockContext = mockk()
        every { mockContext.applicationContext } returns mockAppContext
        mockStartLibraryUpdate = mockk()
        mockStopLibraryUpdate = mockk()
    }

    @After
    fun tearDown() {
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given startLibraryUpdate returns true when invoking full library update then dispatches null category and null mangaIds and returns true`() =
        runTest {
            // Given
            val capturedContext = slot<Context>()
            val capturedCategory = mutableListOf<Category?>()
            val capturedMangaIds = mutableListOf<List<Long>?>()
            coEvery {
                mockStartLibraryUpdate(
                    capture(capturedContext),
                    captureNullable(capturedCategory),
                    captureNullable(capturedMangaIds),
                )
            } returns true
            val useCase = UpdateLibraryUseCase(mockContext, mockStartLibraryUpdate)

            // When
            val result = useCase()

            // Then
            result shouldBe true
            coVerify(exactly = 1) { mockStartLibraryUpdate(mockAppContext, null, null) }
            capturedContext.captured shouldBeSameInstanceAs mockAppContext
            capturedCategory.single().shouldBeNull()
            capturedMangaIds.single().shouldBeNull()
        }

    @Test
    fun `given startLibraryUpdate returns false when invoking full library update then dispatches null category and null mangaIds and returns false`() =
        runTest {
            // Given
            coEvery { mockStartLibraryUpdate(mockAppContext, null, null) } returns false
            val useCase = UpdateLibraryUseCase(mockContext, mockStartLibraryUpdate)

            // When
            val result = useCase()

            // Then
            result shouldBe false
            coVerify(exactly = 1) { mockStartLibraryUpdate(mockAppContext, null, null) }
        }

    @Test
    fun `given dynamic category and null mangaIds when invoking category update then returns false without invoking startLibraryUpdate`() =
        runTest {
            // Given
            val dynamicCategory =
                CategoryItem(
                    id = 1,
                    name = "Ongoing",
                    sortOrder = LibrarySort.Title,
                    isDynamic = true,
                )
            val useCase = UpdateLibraryUseCase(mockContext, mockStartLibraryUpdate)

            // When
            val resultExplicitNull = useCase(dynamicCategory, null)
            val resultDefaultNull = useCase(dynamicCategory)

            // Then
            resultExplicitNull shouldBe false
            resultDefaultNull shouldBe false
            coVerify(exactly = 0) { mockStartLibraryUpdate(any(), any(), any()) }
        }

    @Test
    fun `given dynamic category and empty mangaIds when invoking category update then returns false without invoking startLibraryUpdate`() =
        runTest {
            // Given
            val dynamicCategory =
                CategoryItem(
                    id = 1,
                    name = "Ongoing",
                    sortOrder = LibrarySort.Title,
                    isDynamic = true,
                )
            val useCase = UpdateLibraryUseCase(mockContext, mockStartLibraryUpdate)

            // When
            val result = useCase(dynamicCategory, emptyList())

            // Then
            result shouldBe false
            coVerify(exactly = 0) { mockStartLibraryUpdate(any(), any(), any()) }
        }

    @Test
    fun `given dynamic category and non-empty mangaIds when invoking category update then dispatches null category with mangaIds and propagates result`() =
        runTest {
            // Given
            val dynamicCategory =
                CategoryItem(
                    id = 2,
                    name = "English",
                    sortOrder = LibrarySort.Title,
                    isDynamic = true,
                )
            val mangaIds = listOf(1L, 2L)
            val capturedCategory = mutableListOf<Category?>()
            val capturedMangaIds = slot<List<Long>>()
            coEvery {
                mockStartLibraryUpdate(
                    mockAppContext,
                    captureNullable(capturedCategory),
                    capture(capturedMangaIds),
                )
            } returns true andThen false
            val useCase = UpdateLibraryUseCase(mockContext, mockStartLibraryUpdate)

            // When
            val firstResult = useCase(dynamicCategory, mangaIds)
            val secondResult = useCase(dynamicCategory, mangaIds)

            // Then
            firstResult shouldBe true
            secondResult shouldBe false
            coVerify(exactly = 2) { mockStartLibraryUpdate(mockAppContext, null, mangaIds) }
            capturedCategory.all { it == null } shouldBe true
            capturedMangaIds.captured shouldBe listOf(1L, 2L)
        }

    @Test
    fun `given non-dynamic category when invoking category update then dispatches mapped dbCategory with null mangaIds and propagates result`() =
        runTest {
            // Given
            val regularCategory =
                CategoryItem(
                    id = 7,
                    name = "Favorites",
                    order = 3,
                    flags = 5,
                    mangaOrder = listOf(100L, 200L),
                    sortOrder = LibrarySort.Unread,
                    isAscending = false,
                    isDynamic = false,
                )
            val capturedCategory = slot<Category>()
            val capturedMangaIds = mutableListOf<List<Long>?>()
            coEvery {
                mockStartLibraryUpdate(
                    mockAppContext,
                    capture(capturedCategory),
                    captureNullable(capturedMangaIds),
                )
            } returns true andThen false
            val useCase = UpdateLibraryUseCase(mockContext, mockStartLibraryUpdate)

            // When
            val firstResult = useCase(regularCategory, listOf(1L, 2L))
            val secondResult = useCase(regularCategory, null)

            // Then
            firstResult shouldBe true
            secondResult shouldBe false
            coVerify(exactly = 2) { mockStartLibraryUpdate(mockAppContext, any(), null) }
            val dbCategory = capturedCategory.captured
            dbCategory.shouldNotBeNull()
            dbCategory.id shouldBe 7
            dbCategory.name shouldBe "Favorites"
            dbCategory.order shouldBe 3
            dbCategory.flags shouldBe 5
            dbCategory.mangaOrder shouldBe listOf(100L, 200L)
            dbCategory.mangaSort shouldBe LibrarySort.Unread.categoryValueDescending
            dbCategory.isDynamic shouldBe false
            capturedMangaIds.all { it == null } shouldBe true
        }

    @Test
    fun `given context with non-null applicationContext when invoking use case then uses applicationContext`() =
        runTest {
            // Given
            val activityContext = mockk<Context>()
            val appContext = mockk<Context>()
            every { activityContext.applicationContext } returns appContext
            val capturedContext = slot<Context>()
            coEvery { mockStartLibraryUpdate(capture(capturedContext), null, null) } returns true
            val useCase = UpdateLibraryUseCase(activityContext, mockStartLibraryUpdate)

            // When
            val result = useCase()

            // Then
            result shouldBe true
            capturedContext.captured shouldBeSameInstanceAs appContext
        }

    @Test
    fun `given context with null applicationContext when invoking use case then falls back to original context`() =
        runTest {
            // Given
            val standaloneContext = mockk<Context>()
            every { standaloneContext.applicationContext } returns null
            val capturedContext = slot<Context>()
            coEvery { mockStartLibraryUpdate(capture(capturedContext), null, null) } returns true
            val useCase = UpdateLibraryUseCase(standaloneContext, mockStartLibraryUpdate)

            // When
            val result = useCase()

            // Then
            result shouldBe true
            capturedContext.captured shouldBeSameInstanceAs standaloneContext
        }

    @Test
    fun `given Application registered in Injekt when constructed with default context then resolves Application context`() =
        runTest {
            // Given
            val mockApplication = mockk<Application>()
            every { mockApplication.applicationContext } returns mockApplication
            Injekt.addSingleton(mockApplication)
            val capturedContext = slot<Context>()
            coEvery { mockStartLibraryUpdate(capture(capturedContext), null, null) } returns true
            val useCase = UpdateLibraryUseCase(startLibraryUpdate = mockStartLibraryUpdate)

            // When
            val result = useCase()

            // Then
            result shouldBe true
            capturedContext.captured shouldBeSameInstanceAs mockApplication
        }

    @Test
    fun `given context with non-null applicationContext when stopping library update then forwards applicationContext to stop lambda`() =
        runTest {
            // Given
            val capturedContext = slot<Context>()
            coEvery { mockStopLibraryUpdate(capture(capturedContext)) } just runs
            val useCase =
                UpdateLibraryUseCase(
                    context = mockContext,
                    startLibraryUpdate = mockStartLibraryUpdate,
                    stop = mockStopLibraryUpdate,
                )

            // When
            useCase.stop()

            // Then
            coVerify(exactly = 1) { mockStopLibraryUpdate(mockAppContext) }
            coVerify(exactly = 0) { mockStartLibraryUpdate(any(), any(), any()) }
            capturedContext.captured shouldBeSameInstanceAs mockAppContext
        }

    @Test
    fun `given context with null applicationContext when stopping library update then falls back to original context`() =
        runTest {
            // Given
            val standaloneContext = mockk<Context>()
            every { standaloneContext.applicationContext } returns null
            val capturedContext = slot<Context>()
            coEvery { mockStopLibraryUpdate(capture(capturedContext)) } just runs
            val useCase =
                UpdateLibraryUseCase(
                    context = standaloneContext,
                    startLibraryUpdate = mockStartLibraryUpdate,
                    stop = mockStopLibraryUpdate,
                )

            // When
            useCase.stop()

            // Then
            coVerify(exactly = 1) { mockStopLibraryUpdate(standaloneContext) }
            coVerify(exactly = 0) { mockStartLibraryUpdate(any(), any(), any()) }
            capturedContext.captured shouldBeSameInstanceAs standaloneContext
        }

    @Test
    fun `given Application registered in Injekt when constructed with default context and stopping library update then forwards Application context to stop lambda`() =
        runTest {
            // Given
            val mockApplication = mockk<Application>()
            every { mockApplication.applicationContext } returns mockApplication
            Injekt.addSingleton(mockApplication)
            val capturedContext = slot<Context>()
            coEvery { mockStopLibraryUpdate(capture(capturedContext)) } just runs
            val useCase =
                UpdateLibraryUseCase(
                    startLibraryUpdate = mockStartLibraryUpdate,
                    stop = mockStopLibraryUpdate,
                )

            // When
            useCase.stop()

            // Then
            coVerify(exactly = 1) { mockStopLibraryUpdate(mockApplication) }
            capturedContext.captured shouldBeSameInstanceAs mockApplication
        }
}
