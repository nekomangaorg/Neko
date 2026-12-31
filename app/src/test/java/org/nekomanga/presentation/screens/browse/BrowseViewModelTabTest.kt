package org.nekomanga.presentation.screens.browse

import android.content.Context
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.Result
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.activeNetworkState
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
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

/** Opens another tab, or starts another search, while Browse still waits for an answer. */
@ExtendWith(InjektResetExtension::class)
class BrowseViewModelTabTest {

    // Runs each launch in place, so a test sees the result of a call at once
    @RegisterExtension
    val mainDispatcherExtension = MainDispatcherExtension(UnconfinedTestDispatcher())

    /** The requests of one kind. Each one waits until the test answers it. */
    private class Requests<T> {
        private val answers = mutableListOf<CompletableDeferred<Result<T, ResultError>>>()

        val count: Int
            get() = answers.size

        suspend fun send(): Result<T, ResultError> {
            val answer = CompletableDeferred<Result<T, ResultError>>()
            answers += answer
            return answer.await()
        }

        /** Answers the last request, or the one with this [number]. */
        fun succeed(value: T, number: Int = count) = answer(number, Ok(value))

        fun fail(number: Int = count) = answer(number, Err(ResultError.Generic("timeout")))

        private fun answer(number: Int, result: Result<T, ResultError>) {
            val answer = answers.getOrNull(number - 1) ?: error("Request $number was not sent")
            answer.complete(result)
        }
    }

    private val homePage = Requests<List<BrowseHomeSection>>()
    private val follows = Requests<List<DisplayManga>>()
    private val searches = Requests<Pair<Boolean, List<DisplayManga>>>()
    private val randomTitles = Requests<DisplayManga>()

    /** Page and text of each search request, in the order they were sent. */
    private val requestedPages = mutableListOf<Pair<Int, String>>()
    private var displayMode = LibraryEntryVisibility.SHOW_ALL

    /** Runs at the next read of the display mode, to change Browse in the middle of a load. */
    private var onDisplayModeRead: () -> Unit = {}
    private lateinit var mockMangaRepository: MangaRepository

    private val sections =
        listOf(BrowseHomeSection(DisplayScreenType.RecentlyAdded, listOf(displayManga(1))))
    private val timeout = UiText.String("timeout")

    private val BrowseViewModel.state: BrowseScreenState
        get() = browseScreenState.value

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher

        mockkStatic(Context::activeNetworkState)
        setOnline(true)

        registerInjektDependencies(stubBrowseRepository())
    }

    private fun stubBrowseRepository(): BrowseRepository {
        val mockBrowseRepository = mockk<BrowseRepository>()
        every { mockBrowseRepository.isLoggedInFlow() } returns flowOf(true)
        coEvery { mockBrowseRepository.getHomePage() } coAnswers { homePage.send() }
        coEvery { mockBrowseRepository.getFollows() } coAnswers { follows.send() }
        coEvery { mockBrowseRepository.getSearchPage(any(), any()) } coAnswers
            {
                requestedPages += firstArg<Int>() to secondArg<DexFilters>().query.text
                searches.send()
            }
        coEvery { mockBrowseRepository.getRandomManga() } coAnswers { randomTitles.send() }
        return mockBrowseRepository
    }

    private fun registerInjektDependencies(mockBrowseRepository: BrowseRepository) {
        val mockPreferences = mockk<PreferencesHelper>()
        every { mockPreferences.context } returns mockk(relaxed = true)
        every { mockPreferences.browseAsList() } returns mockPreference(false)
        every { mockPreferences.browseDisplayMode() } answers
            {
                val action = onDisplayModeRead
                onDisplayModeRead = {}
                action()
                mockPreference(displayMode)
            }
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

        val mockBrowseFilterRepository = mockk<BrowseFilterRepository>()
        coEvery { mockBrowseFilterRepository.getBrowseFilters() } returns emptyList()

        mockMangaRepository = mockk()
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

    private fun setOnline(online: Boolean) {
        every { any<Context>().activeNetworkState() } returns
            NetworkState(isConnected = online, isValidated = online, isUnmetered = online)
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

    /** Fails if the open tab shows anything except its own content. */
    private fun BrowseViewModel.shouldShow(tab: BrowseScreenType) {
        state.screenType shouldBe tab
        state.initialLoading shouldBe false
        state.error shouldBe null
    }

    private fun BrowseViewModel.shouldLoad(tab: BrowseScreenType) {
        state.screenType shouldBe tab
        state.initialLoading shouldBe true
        state.error shouldBe null
    }

    private fun BrowseViewModel.shouldShowTitles(tab: BrowseScreenType, vararg ids: Int) {
        shouldShow(tab)
        state.pageLoading shouldBe false
        state.displayMangaHolder.resultType shouldBe tab
        val shownIds = state.displayMangaHolder.filteredDisplayManga.map { it.mangaId.toInt() }
        shownIds shouldContainExactly ids.toList()
    }

    /** From now on, a launch on [Dispatchers.IO] waits for [advanceUntilIdle]. */
    private fun TestScope.holdLaunches() {
        every { Dispatchers.IO } returns StandardTestDispatcher(testScheduler)
    }

    private fun BrowseViewModel.search(text: String) {
        filterChanged(Filter.Query(text, QueryType.Title))
        search()
    }

    /** From now on, the library has every title that is read from it. A read waits for [answer]. */
    private fun fillLibrary(answer: CompletableDeferred<Unit> = CompletableDeferred(Unit)) {
        coEvery { mockMangaRepository.getMangaByIds(any()) } coAnswers
            {
                answer.await()
                firstArg<List<Long>>().map { id ->
                    Manga.create("/title/$id", "Title $id").apply {
                        this.id = id
                        favorite = true
                    }
                }
            }
    }

    @Test
    fun `given the homepage failed to load when its tab is opened again then loads it again`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.fail()
            viewModel.state.error shouldBe timeout
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // When
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // Then
            homePage.count shouldBe 2
            viewModel.shouldLoad(BrowseScreenType.Homepage)
            homePage.succeed(sections)
            viewModel.shouldShow(BrowseScreenType.Homepage)
            viewModel.state.homePageManga.single().displayManga shouldContainExactly
                listOf(displayManga(1))
        }

    @Test
    fun `given the homepage has a request when its tab is opened again then sends no other one`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            // The other tabs end their loads, but not the load of the homepage
            viewModel.changeScreenType(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))
            viewModel.changeScreenType(BrowseScreenType.Follows)
            follows.fail()

            // When 1
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // Then 1
            viewModel.shouldLoad(BrowseScreenType.Homepage)
            homePage.succeed(sections)
            viewModel.shouldShow(BrowseScreenType.Homepage)

            // When 2
            viewModel.changeScreenType(BrowseScreenType.Follows)
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // Then 2
            viewModel.shouldShow(BrowseScreenType.Homepage)
            homePage.count shouldBe 1
        }

    @Test
    fun `given My follows has a request when its tab is opened again then sends no other one`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // When 1
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // Then 1
            viewModel.shouldLoad(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)

            // When 2
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // Then 2
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
            follows.count shouldBe 1
        }

    @Test
    fun `given My follows still loads when the homepage is opened then shows only the homepage`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // When 1
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // Then 1
            viewModel.shouldShow(BrowseScreenType.Homepage)
            follows.fail()
            viewModel.shouldShow(BrowseScreenType.Homepage)

            // When 2
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // Then 2
            viewModel.shouldLoad(BrowseScreenType.Follows)
            follows.count shouldBe 2
        }

    @Test
    fun `given My follows still loads when the homepage answers then My follows keeps loading`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // When
            homePage.succeed(sections)

            // Then
            viewModel.shouldLoad(BrowseScreenType.Follows)
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            viewModel.shouldShow(BrowseScreenType.Homepage)
            viewModel.state.homePageManga.single().displayManga shouldContainExactly
                listOf(displayManga(1))
        }

    @Test
    fun `given search results when the homepage fails then the results stay on the screen`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))

            // When
            homePage.fail()

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 3)
        }

    @Test
    fun `given a random title failed when the homepage is opened again then shows the homepage`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.randomManga()
            viewModel.shouldLoad(BrowseScreenType.Homepage)
            randomTitles.fail()
            viewModel.state.initialLoading shouldBe false
            viewModel.state.error shouldBe timeout

            // When
            viewModel.changeScreenType(BrowseScreenType.Follows)
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // Then
            viewModel.shouldShow(BrowseScreenType.Homepage)
            homePage.count shouldBe 1
        }

    @Test
    fun `given My follows is open when a random title fails then the follows stay on the screen`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.randomManga()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))

            // When
            randomTitles.fail()

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
        }

    @Test
    fun `given My follows still loads when a random title arrives then only opens the title`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.randomManga()
            viewModel.randomManga()
            randomTitles.count shouldBe 1
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // When
            randomTitles.succeed(displayManga(4))

            // Then
            viewModel.deepLinkMangaFlow.value shouldBe 4L
            viewModel.shouldLoad(BrowseScreenType.Follows)
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            viewModel.shouldShow(BrowseScreenType.Homepage)
        }

    @Test
    fun `given a tab without content when it is opened then loads before its request starts`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.fail()
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))
            holdLaunches()

            // When 1
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // Then 1
            follows.count shouldBe 0
            viewModel.shouldLoad(BrowseScreenType.Follows)

            // When 2
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // Then 2
            homePage.count shouldBe 1
            viewModel.shouldLoad(BrowseScreenType.Homepage)

            // When 3
            viewModel.changeScreenType(BrowseScreenType.Filter)

            // Then 3
            searches.count shouldBe 1
            viewModel.shouldLoad(BrowseScreenType.Filter)
        }

    @Test
    fun `given a search is retried when My follows is opened before its request starts then shows the follows`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.fail()
            holdLaunches()
            viewModel.retry()

            // When
            viewModel.changeScreenType(BrowseScreenType.Follows)
            advanceUntilIdle()

            // Then
            viewModel.shouldLoad(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))
            advanceUntilIdle()
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
        }

    @Test
    fun `given My follows is loaded when its tab is opened again without a network then shows the follows`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.changeScreenType(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            setOnline(false)

            // When
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
            viewModel.state.hideFooterButton shouldBe false
            follows.count shouldBe 1
        }

    @Test
    fun `given the homepage is open when My follows finds no network then the tabs stay visible`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            setOnline(false)
            holdLaunches()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // When
            advanceUntilIdle()

            // Then
            viewModel.shouldShow(BrowseScreenType.Homepage)
            viewModel.state.hideFooterButton shouldBe false
        }

    @Test
    fun `given Browse opened without a network when retry is called online then loads the homepage`() =
        runTest {
            // Given
            setOnline(false)
            val viewModel = BrowseViewModel()
            homePage.count shouldBe 0
            viewModel.state.initialLoading shouldBe false
            viewModel.state.hideFooterButton shouldBe true
            viewModel.state.error shouldBe UiText.StringResource(R.string.no_network_connection)

            // When
            setOnline(true)
            viewModel.retry()

            // Then
            viewModel.shouldLoad(BrowseScreenType.Homepage)
            viewModel.state.hideFooterButton shouldBe false
            homePage.succeed(sections)
            viewModel.shouldShow(BrowseScreenType.Homepage)
        }

    @Test
    fun `given My follows still loads when a search starts then shows only the results`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.changeScreenType(BrowseScreenType.Follows)

            // When
            viewModel.search("one")
            follows.succeed(listOf(displayManga(2)))

            // Then
            viewModel.shouldLoad(BrowseScreenType.Filter)
            searches.succeed(true to listOf(displayManga(3)))
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 3)
        }

    @Test
    fun `given a search still loads when My follows is opened then shows only the follows`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")

            // When
            viewModel.changeScreenType(BrowseScreenType.Follows)
            searches.succeed(true to listOf(displayManga(3)))

            // Then
            viewModel.shouldLoad(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
        }

    @Test
    fun `given a search still loads when the homepage is opened then hides the error of the search`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.search("one")

            // When
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            searches.fail()

            // Then
            viewModel.shouldShow(BrowseScreenType.Homepage)
        }

    @Test
    fun `given a search that the user left when it answers then asks for no other page`() =
        runTest {
            // Given
            // Hides the title. An open Search tab then asks for the next page
            displayMode = LibraryEntryVisibility.SHOW_IN_LIBRARY
            val viewModel = BrowseViewModel()
            homePage.succeed(sections)
            viewModel.search("one")
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // When
            searches.succeed(true to listOf(displayManga(3)))

            // Then
            viewModel.shouldShow(BrowseScreenType.Homepage)
            requestedPages shouldContainExactly listOf(1 to "one")
        }

    @Test
    fun `given My follows is opened again after a search when the first answer fails then waits for the second`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            viewModel.search("one")
            viewModel.changeScreenType(BrowseScreenType.Follows)
            follows.count shouldBe 2

            // When
            follows.fail(number = 1)

            // Then
            viewModel.shouldLoad(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)), number = 2)
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
        }

    @Test
    fun `given a search still loads when another search starts then shows only the new results`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")

            // When
            viewModel.search("two")
            searches.succeed(true to listOf(displayManga(3)), number = 1)

            // Then
            requestedPages shouldContainExactly listOf(1 to "one", 1 to "two")
            viewModel.shouldLoad(BrowseScreenType.Filter)
            searches.succeed(true to listOf(displayManga(4)), number = 2)
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 4)
        }

    @Test
    fun `given the next page still loads when another search starts then shows only the new results`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))
            viewModel.loadNextItems()

            // When
            viewModel.search("two")
            searches.succeed(true to listOf(displayManga(4)), number = 3)
            searches.succeed(true to listOf(displayManga(5)), number = 2)

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 4)
            viewModel.loadNextItems()
            searches.succeed(true to listOf(displayManga(6)))
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 4, 6)
            requestedPages shouldContainExactly
                listOf(1 to "one", 2 to "one", 1 to "two", 2 to "two")
        }

    @Test
    fun `given the next page still loads when an older search fails then waits for the page`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            viewModel.search("two")
            searches.succeed(true to listOf(displayManga(4)), number = 2)
            viewModel.loadNextItems()

            // When
            searches.fail(number = 1)

            // Then
            viewModel.shouldShow(BrowseScreenType.Filter)
            viewModel.state.pageLoading shouldBe true
            searches.succeed(true to listOf(displayManga(5)))
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 4, 5)
        }

    @Test
    fun `given results are read from the library when the next page arrives then shows both pages`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))
            viewModel.loadNextItems()
            val libraryRead = CompletableDeferred<Unit>()
            fillLibrary(libraryRead)
            viewModel.updateMangaForChanges()

            // When
            searches.succeed(true to listOf(displayManga(4)))
            libraryRead.complete(Unit)

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 3, 4)
            viewModel.state.displayMangaHolder.allDisplayManga.map {
                it.inLibrary
            } shouldContainExactly listOf(true, true)
        }

    @Test
    fun `given My follows is loaded when the library is read again then the groups change too`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            follows.succeed(listOf(displayManga(2)))
            fillLibrary()

            // When
            viewModel.updateMangaForChanges()

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Follows, 2)
            val groups = viewModel.state.displayMangaHolder.groupedDisplayManga
            groups.keys shouldContainExactly setOf(FollowStatus.READING.stringRes)
            groups.values.single().map { it.inLibrary } shouldContainExactly listOf(true)
        }

    @Test
    fun `given library titles are hidden when the library is read again then hides what it has`() =
        runTest {
            // Given
            displayMode = LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.succeed(false to listOf(displayManga(3)))
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 3)
            fillLibrary()

            // When
            viewModel.updateMangaForChanges()

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Filter)
        }

    @Test
    fun `given the next page is added when the library is read meanwhile then keeps what was read`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))
            viewModel.loadNextItems()
            fillLibrary()
            onDisplayModeRead = { thread { viewModel.updateMangaForChanges() }.join() }

            // When
            searches.succeed(true to listOf(displayManga(4)))

            // Then
            viewModel.shouldShowTitles(BrowseScreenType.Filter, 3, 4)
            viewModel.state.displayMangaHolder.allDisplayManga.map {
                it.inLibrary
            } shouldContainExactly listOf(true, false)
        }

    @Test
    fun `given results are read from the library when the filters change then reads them only once`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            viewModel.search("one")
            searches.succeed(true to listOf(displayManga(3)))
            val libraryRead = CompletableDeferred<Unit>()
            fillLibrary(libraryRead)
            viewModel.updateMangaForChanges()

            // When
            viewModel.filterChanged(Filter.Query("two", QueryType.Title))
            libraryRead.complete(Unit)

            // Then
            coVerify(exactly = 1) { mockMangaRepository.getMangaByIds(any()) }
            viewModel.state.filters.query.text shouldBe "two"
            viewModel.state.displayMangaHolder.allDisplayManga.single().inLibrary shouldBe true
        }
}
