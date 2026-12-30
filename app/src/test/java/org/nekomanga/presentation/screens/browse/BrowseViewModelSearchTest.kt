package org.nekomanga.presentation.screens.browse

import android.content.Context
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.BrowseFilterImpl
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.activeNetworkState
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.constants.MdConstants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.BrowseFilterRepository
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.repository.BrowseRepository
import org.nekomanga.domain.browse.BrowseHomeSection
import org.nekomanga.domain.browse.DisplayScreenType
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.filter.DexFilters
import org.nekomanga.domain.filter.Filter
import org.nekomanga.domain.filter.QueryType
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.components.UiText
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.filter.CalculateDexFilterUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class BrowseViewModelSearchTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var mockBrowseRepository: BrowseRepository
    private lateinit var mockBrowseFilterRepository: BrowseFilterRepository

    /** Page and text of each title search request, in the order they were sent. */
    private val requests = mutableListOf<Pair<Int, String>>()
    private var requestsFail = false
    private val openedScreens = mutableListOf<DisplayScreenType>()

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher

        mockkStatic(Context::activeNetworkState)
        every { any<Context>().activeNetworkState() } returns
            NetworkState(isConnected = true, isValidated = true, isUnmetered = true)

        stubBrowseRepository()
        registerInjektDependencies()
    }

    private fun stubBrowseRepository() {
        mockBrowseRepository = mockk()
        every { mockBrowseRepository.isLoggedInFlow() } returns flowOf(true)
        coEvery { mockBrowseRepository.getHomePage() } returns
            Ok(listOf(BrowseHomeSection(DisplayScreenType.RecentlyAdded, listOf(displayManga(1)))))
        coEvery { mockBrowseRepository.getFollows() } returns Ok(listOf(displayManga(1)))
        coEvery { mockBrowseRepository.getSearchPage(any(), any()) } answers
            {
                val page = firstArg<Int>()
                requests += page to secondArg<DexFilters>().query.text
                if (requestsFail) Err(ResultError.Generic("timeout"))
                else Ok(true to listOf(displayManga(page)))
            }
    }

    private fun registerInjektDependencies() {
        val mockPreferences = mockk<PreferencesHelper>()
        every { mockPreferences.context } returns mockk(relaxed = true)
        every { mockPreferences.browseAsList() } returns mockPreference(false)
        every { mockPreferences.browseDisplayMode() } returns mockPreference(0)
        every { mockPreferences.useVividColorHeaders() } returns mockPreference(true)

        val mockLibraryPreferences = mockk<LibraryPreferences>()
        every { mockLibraryPreferences.outlineOnCovers() } returns mockPreference(false)
        every { mockLibraryPreferences.layout() } returns
            mockPreference(LibraryDisplayMode.ComfortableGrid)
        every { mockLibraryPreferences.gridSize() } returns mockPreference(2f)
        every { mockLibraryPreferences.defaultCategory() } returns mockPreference(-1)

        val mockMangaDetailsPreferences = mockk<MangaDetailsPreferences>()
        every { mockMangaDetailsPreferences.dynamicCovers() } returns mockPreference(false)

        val mockMangaDexPreferences = mockk<MangaDexPreferences>()
        every { mockMangaDexPreferences.visibleContentRatings() } returns
            mockPreference(setOf(MdConstants.ContentRating.safe))
        every { mockMangaDexPreferences.showContentRatingFilter() } returns mockPreference(true)

        val mockSecurityPreferences = mockk<SecurityPreferences>()
        every { mockSecurityPreferences.incognitoMode() } returns mockPreference(false)

        mockBrowseFilterRepository = mockk()
        coEvery { mockBrowseFilterRepository.getBrowseFilters() } returns emptyList()

        val mockMangaRepository = mockk<MangaRepository>()
        val mockCategoryRepository = mockk<CategoryRepository>()
        coEvery { mockCategoryRepository.getCategories() } returns emptyList()

        Injekt.addSingleton(mockBrowseRepository)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockLibraryPreferences)
        Injekt.addSingleton(mockMangaDetailsPreferences)
        Injekt.addSingleton(mockMangaDexPreferences)
        Injekt.addSingleton(mockSecurityPreferences)
        Injekt.addSingleton(mockBrowseFilterRepository)
        Injekt.addSingleton(mockMangaRepository)
        Injekt.addSingleton(
            CategoryUseCases(
                mangaRepository = mockMangaRepository,
                categoryRepository = mockCategoryRepository,
                libraryPreferences = mockLibraryPreferences,
            ),
        )
        Injekt.addSingleton(mockk<MangaUseCases>(relaxed = true))
        Injekt.addSingleton(CalculateDexFilterUseCase())
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    private fun <T> mockPreference(defaultValue: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns defaultValue
        every { pref.changes() } returns flowOf(defaultValue)
        return pref
    }

    private fun displayManga(id: Int) =
        DisplayManga(
            mangaId = id.toLong(),
            inLibrary = false,
            currentArtwork = Artwork(mangaId = id.toLong()),
            url = "/title/$id",
            originalTitle = "Title $id",
            userTitle = "",
            displayTextRes = FollowStatus.READING.stringRes,
        )

    private fun TestScope.openBrowse(): BrowseViewModel {
        val viewModel = BrowseViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.navigateEvent.collect { event ->
                when (event) {
                    is NavigationEvent.NavigateToDisplay -> openedScreens += event.displayScreenType
                }
            }
        }
        advanceUntilIdle()
        return viewModel
    }

    /** Changes the text in the filter sheet, without a search. */
    private fun TestScope.typeText(viewModel: BrowseViewModel, text: String, mode: QueryType) {
        viewModel.filterChanged(Filter.Query(text, mode))
        advanceUntilIdle()
    }

    private fun TestScope.search(viewModel: BrowseViewModel, text: String, mode: QueryType) {
        typeText(viewModel, text, mode)
        viewModel.search()
        advanceUntilIdle()
    }

    /** Fails if anything except the content of the filter sheet is different. */
    private fun BrowseViewModel.shouldStillShow(before: BrowseScreenState) {
        browseScreenState.value.copy(filters = before.filters) shouldBe before
    }

    @Test
    fun `given Home page when an author group or list search runs then opens its screen and leaves Home page as it was`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            val homePage = viewModel.browseScreenState.value
            homePage.homePageManga.single().displayManga shouldContainExactly
                listOf(displayManga(1))

            listOf(
                    QueryType.Author to DisplayScreenType.AuthorByName("text"),
                    QueryType.Group to DisplayScreenType.GroupByName("text"),
                    QueryType.List to DisplayScreenType.List("", "text"),
                )
                .forEach { (mode, screen) ->
                    withClue("$mode search") {
                        // When
                        openedScreens.clear()
                        search(viewModel, "text", mode)

                        // Then
                        openedScreens shouldContainExactly listOf(screen)
                        viewModel.shouldStillShow(homePage)
                    }
                }
        }

    @Test
    fun `given My follows when an author search runs then keeps the follows on the screen`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            advanceUntilIdle()
            val follows = viewModel.browseScreenState.value
            follows.displayMangaHolder.resultType shouldBe BrowseScreenType.Follows

            // When
            search(viewModel, "text", QueryType.Author)

            // Then
            viewModel.shouldStillShow(follows)
            coVerify(exactly = 1) { mockBrowseRepository.getFollows() }
        }

    @Test
    fun `given no network when an author search runs then opens its screen and shows no error in Browse`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            val homePage = viewModel.browseScreenState.value
            every { any<Context>().activeNetworkState() } returns
                NetworkState(isConnected = false, isValidated = false, isUnmetered = false)

            // When
            search(viewModel, "text", QueryType.Author)

            // Then
            openedScreens shouldContainExactly listOf(DisplayScreenType.AuthorByName("text"))
            viewModel.shouldStillShow(homePage)
        }

    @Test
    fun `given title results when the filter sheet changes then later pages keep the filters of the results`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            search(viewModel, "one", QueryType.Title)

            // When 1
            typeText(viewModel, "two", QueryType.Title)
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 1
            requests shouldContainExactly listOf(1 to "one", 2 to "one")

            // When 2
            search(viewModel, "text", QueryType.Author)
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 2
            requests shouldContainExactly listOf(1 to "one", 2 to "one", 3 to "one")
            viewModel.browseScreenState.value.displayMangaHolder
                .allDisplayManga shouldContainExactly
                listOf(displayManga(1), displayManga(2), displayManga(3))
        }

    @Test
    fun `given a failed title search when retry is called after an author search then runs the title search again`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            requestsFail = true
            search(viewModel, "one", QueryType.Title)
            viewModel.browseScreenState.value.error shouldBe UiText.String("timeout")
            search(viewModel, "text", QueryType.Author)

            // When
            requestsFail = false
            viewModel.retry()
            advanceUntilIdle()

            // Then
            requests shouldContainExactly listOf(1 to "one", 1 to "one")
            openedScreens shouldContainExactly listOf(DisplayScreenType.AuthorByName("text"))
            val state = viewModel.browseScreenState.value
            state.initialLoading shouldBe false
            state.error shouldBe null
            state.displayMangaHolder.allDisplayManga shouldContainExactly listOf(displayManga(1))
        }

    @Test
    fun `given a failed title search when the text in the filter sheet changes then retry and the Search tab use the old text`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            requestsFail = true
            search(viewModel, "one", QueryType.Title)
            typeText(viewModel, "two", QueryType.Title)

            // When 1
            viewModel.retry()
            advanceUntilIdle()

            // Then 1
            requests shouldContainExactly listOf(1 to "one", 1 to "one")

            // When 2
            viewModel.changeScreenType(BrowseScreenType.Filter)
            advanceUntilIdle()

            // Then 2
            requests shouldContainExactly listOf(1 to "one", 1 to "one", 1 to "one")
        }

    @Test
    fun `given title results when another title search runs then replaces them with its first page`() =
        runTest {
            // Given
            val viewModel = openBrowse()
            search(viewModel, "one", QueryType.Title)
            viewModel.loadNextItems()
            advanceUntilIdle()

            // When
            search(viewModel, "two", QueryType.Title)

            // Then
            requests shouldContainExactly listOf(1 to "one", 2 to "one", 1 to "two")
            val state = viewModel.browseScreenState.value
            state.screenType shouldBe BrowseScreenType.Filter
            state.initialLoading shouldBe false
            state.displayMangaHolder.allDisplayManga shouldContainExactly listOf(displayManga(1))
        }

    @Test
    fun `given a title from another screen when Browse opens with it then searches for that title`() =
        runTest {
            // Given
            val viewModel = openBrowse()

            // When
            viewModel.initSearch("one")
            advanceUntilIdle()

            // Then
            requests shouldContainExactly listOf(1 to "one")
            viewModel.browseScreenState.value.screenType shouldBe BrowseScreenType.Filter
            viewModel.browseScreenState.value.filters.query.text shouldBe "one"
        }

    @Test
    fun `given a default saved filter when Browse opens with a title from another screen then searches for that title`() =
        runTest {
            // Given
            val savedFilters =
                DexFilters(
                    query = Filter.Query("saved", QueryType.Title),
                    contentRatings = emptyList(),
                    contentRatingVisible = true,
                )
            coEvery { mockBrowseFilterRepository.getBrowseFilters() } returns
                listOf(
                    BrowseFilterImpl(
                        id = 1L,
                        name = "saved",
                        dexFilters = Json.encodeToString(savedFilters),
                        default = true,
                    ),
                )

            // When
            val viewModel = BrowseViewModel()
            viewModel.initSearch("one")
            advanceUntilIdle()

            // Then
            // The saved filter replaced the title in the sheet before the search started
            viewModel.browseScreenState.value.filters.query.text shouldBe "saved"
            requests shouldContainExactly listOf(1 to "one")
        }
}
