package eu.kanade.tachiyomi.ui.source.latest

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.repository.DisplayRepository
import org.nekomanga.domain.DisplayResult
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.display.DisplayPageQuery
import org.nekomanga.domain.display.DisplayPageResult
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.browse.LibraryEntryVisibility
import org.nekomanga.presentation.screens.library.LibraryDisplayMode
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class DisplayViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mockDisplayRepository: DisplayRepository
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockLibraryPreferences: LibraryPreferences
    private lateinit var mockMangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockSecurityPreferences: SecurityPreferences
    private lateinit var mockMangaRepository: MangaRepository
    private lateinit var mockCategoryRepository: CategoryRepository
    private lateinit var mockMangaUseCases: MangaUseCases

    private val requestedPages = mutableListOf<Int>()

    private fun <T> mockPreference(defaultValue: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns defaultValue
        every { pref.changes() } returns flowOf(defaultValue)
        return pref
    }

    private fun title(number: Int, inLibrary: Boolean = false) =
        DisplayManga(
            mangaId = number.toLong(),
            inLibrary = inLibrary,
            currentArtwork = Artwork(mangaId = number.toLong()),
            url = "/title/$number",
            originalTitle = "Title $number",
            userTitle = "",
        )

    /**
     * Makes a list of [lastPage] pages. Page n has only title n, and takes [time] to load. The
     * library has the titles with the numbers in [inLibrary].
     */
    private fun answerByPage(
        lastPage: Int,
        inLibrary: IntRange = IntRange.EMPTY,
        time: Duration = 1.seconds,
    ) {
        coEvery { mockDisplayRepository.getPage(any(), any()) } coAnswers
            {
                val page = firstArg<Int>()
                requestedPages += page
                delay(time)
                Ok(
                    DisplayPageResult(
                        hasNextPage = page < lastPage,
                        displayManga = listOf(title(page, inLibrary = page in inLibrary)),
                    ),
                )
            }
    }

    private fun failPages() {
        coEvery { mockDisplayRepository.getPage(any(), any()) } coAnswers
            {
                requestedPages += firstArg<Int>()
                delay(1.seconds)
                Err(ResultError.Generic("timeout"))
            }
    }

    /** Sets the library filter. The view model can switch this one. */
    private fun setLibraryFilter(visibility: Int) {
        val filter = MutableStateFlow(visibility)
        val pref = mockk<Preference<Int>>()
        every { pref.get() } answers { filter.value }
        every { pref.changes() } returns filter
        every { pref.set(any()) } answers { filter.value = firstArg() }
        every { mockPreferences.browseDisplayMode() } returns pref
    }

    /** From now on, the library has every title that is read from it. A read waits for [answer]. */
    private fun fillLibrary(answer: CompletableDeferred<Unit> = CompletableDeferred(Unit)) {
        coEvery { mockMangaRepository.getMangaByIds(any()) } coAnswers
            {
                answer.await()
                firstArg<List<Long>>().map { mangaId ->
                    Manga.create("/title/$mangaId", "Title $mangaId").apply {
                        id = mangaId
                        favorite = true
                    }
                }
            }
    }

    private val DisplayViewModel.state: DisplayScreenState
        get() = displayScreenState.value

    private val DisplayViewModel.shownTitles: List<Long>
        get() = state.filteredDisplayManga.map { it.mangaId }

    @Before
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        Dispatchers.setMain(testDispatcher)

        Injekt = InjektScope(DefaultRegistrar())

        mockDisplayRepository = mockk()
        mockPreferences = mockk()
        mockLibraryPreferences = mockk()
        mockMangaDetailsPreferences = mockk()
        mockSecurityPreferences = mockk()
        mockMangaRepository = mockk()
        mockCategoryRepository = mockk()
        mockMangaUseCases = mockk(relaxed = true)

        every { mockPreferences.browseAsList() } returns mockPreference(false)
        every { mockPreferences.browseDisplayMode() } returns mockPreference(0)
        every { mockLibraryPreferences.outlineOnCovers() } returns mockPreference(false)
        every { mockLibraryPreferences.layout() } returns
            mockPreference(LibraryDisplayMode.ComfortableGrid)
        every { mockLibraryPreferences.gridSize() } returns mockPreference(2f)
        every { mockLibraryPreferences.defaultCategory() } returns mockPreference(-1)
        every { mockMangaDetailsPreferences.dynamicCovers() } returns mockPreference(false)
        every { mockSecurityPreferences.incognitoMode() } returns mockPreference(false)

        coEvery { mockDisplayRepository.getPage(any(), any()) } returns Ok(DisplayPageResult())
        coEvery { mockCategoryRepository.getCategories() } returns emptyList()

        val categoryUseCases =
            CategoryUseCases(
                mangaRepository = mockMangaRepository,
                categoryRepository = mockCategoryRepository,
                libraryPreferences = mockLibraryPreferences,
            )

        Injekt.addSingleton(mockDisplayRepository)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockLibraryPreferences)
        Injekt.addSingleton(mockMangaDetailsPreferences)
        Injekt.addSingleton(mockSecurityPreferences)
        Injekt.addSingleton(mockMangaRepository)
        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(mockMangaUseCases)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given AuthorByName screen type when onResultItemClick called then emits NavigateToDisplay with serialized AuthorWithUuid`() =
        runTest {
            // Given
            val title = UiText.String("Naoki Urasawa")
            val authorUuid = "author-uuid-123"
            val viewModel = DisplayViewModel(DisplayScreenType.AuthorByName(title = title))
            advanceUntilIdle()

            val collectedEvents = mutableListOf<DisplayNavigationEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.navigationEvent.collect { collectedEvents += it }
            }

            // When
            viewModel.onResultItemClick(authorUuid)
            advanceUntilIdle()

            // Then
            val expectedTarget =
                DisplayScreenType.AuthorWithUuid(title = title, authorUUID = authorUuid)
                    .toSerializable()
            collectedEvents shouldContainExactly
                listOf(DisplayNavigationEvent.NavigateToDisplay(expectedTarget))
        }

    @Test
    fun `given GroupByName screen type when onResultItemClick called then emits NavigateToDisplay with serialized GroupByUuid`() =
        runTest {
            // Given
            val title = UiText.String("EverydayHeroes Scans")
            val groupUuid = "group-uuid-456"
            val viewModel = DisplayViewModel(DisplayScreenType.GroupByName(title = title))
            advanceUntilIdle()

            val collectedEvents = mutableListOf<DisplayNavigationEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.navigationEvent.collect { collectedEvents += it }
            }

            // When
            viewModel.onResultItemClick(groupUuid)
            advanceUntilIdle()

            // Then
            val expectedTarget =
                DisplayScreenType.GroupByUuid(title = title, groupUUID = groupUuid).toSerializable()
            collectedEvents shouldContainExactly
                listOf(DisplayNavigationEvent.NavigateToDisplay(expectedTarget))
        }

    @Test
    fun `given non-result DisplayScreenType variants when onResultItemClick called then emits nothing`() =
        runTest {
            // Given
            val nonResultTypes =
                listOf(
                    DisplayScreenType.LatestChapters,
                    DisplayScreenType.FeedUpdates,
                    DisplayScreenType.RecentlyAdded,
                    DisplayScreenType.PopularNewTitles,
                    DisplayScreenType.Tag(title = UiText.String("Action")),
                    DisplayScreenType.List(
                        title = UiText.String("Staff Picks"),
                        listUUID = "list-uuid-1",
                    ),
                    DisplayScreenType.AuthorWithUuid(
                        title = UiText.String("Author Name"),
                        authorUUID = "author-uuid-1",
                    ),
                    DisplayScreenType.GroupByUuid(
                        title = UiText.String("Group Name"),
                        groupUUID = "group-uuid-1",
                    ),
                )

            nonResultTypes.forEach { screenType ->
                val viewModel = DisplayViewModel(screenType)
                advanceUntilIdle()

                val collectedEvents = mutableListOf<DisplayNavigationEvent>()
                val collectorJob =
                    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                        viewModel.navigationEvent.collect { collectedEvents += it }
                    }

                // When
                viewModel.onResultItemClick("ignored-uuid")
                advanceUntilIdle()

                // Then
                collectedEvents.shouldBeEmpty()
                collectorJob.cancel()
            }
        }

    @Test
    fun `given navigation event emitted before collector attaches when first collector consumes event then second collector does not receive replayed event`() =
        runTest {
            // Given
            val title = UiText.String("Takehiko Inoue")
            val authorUuid = "inoue-uuid-789"
            val viewModel = DisplayViewModel(DisplayScreenType.AuthorByName(title = title))
            advanceUntilIdle()

            // Emit before any collector subscribes (tests Channel.BUFFERED one-shot delivery)
            viewModel.onResultItemClick(authorUuid)
            advanceUntilIdle()

            // When: first collector attaches, consumes the buffered event, and cancels
            val firstCollectorEvents = mutableListOf<DisplayNavigationEvent>()
            val firstCollectorJob =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    viewModel.navigationEvent.collect { firstCollectorEvents += it }
                }
            advanceUntilIdle()
            firstCollectorJob.cancel()

            // And a second collector attaches afterwards
            val secondCollectorEvents = mutableListOf<DisplayNavigationEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.navigationEvent.collect { secondCollectorEvents += it }
            }
            advanceUntilIdle()

            // Then
            val expectedTarget =
                DisplayScreenType.AuthorWithUuid(title = title, authorUUID = authorUuid)
                    .toSerializable()
            firstCollectorEvents shouldContainExactly
                listOf(DisplayNavigationEvent.NavigateToDisplay(expectedTarget))
            secondCollectorEvents.shouldBeEmpty()
        }

    @Test
    fun `given a library filter that hides the first pages when the list opens then loads pages until a title shows`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerByPage(lastPage = 30, inLibrary = 1..3)

            // When
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)

            // Then
            listOf(0.5, 1.5, 2.5, 3.5).forEach { time ->
                withClue("after $time seconds") {
                    advanceTimeBy((time * 1000).toLong() - testScheduler.currentTime)
                    viewModel.state.initialLoading shouldBe true
                    viewModel.state.isLoading shouldBe true
                }
            }
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1, 2, 3, 4)
            viewModel.shownTitles shouldContainExactly listOf(4L)
            viewModel.state.initialLoading shouldBe false
            viewModel.state.isLoading shouldBe false
        }

    @Test
    fun `given a loaded list when the library filter hides all titles then loads pages until a title shows`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_ALL)
            answerByPage(lastPage = 30, inLibrary = 1..3)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1)

            // When
            viewModel.switchLibraryEntryVisibility(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2, 3, 4)
            viewModel.shownTitles shouldContainExactly listOf(4L)
        }

    @Test
    fun `given one visible title when the user adds it to the library then loads the next page`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerByPage(lastPage = 30)
            coEvery { mockMangaUseCases.toggleMangaFavorite(1L, any(), any()) } returns true
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            viewModel.shownTitles shouldContainExactly listOf(1L)

            // When
            viewModel.toggleFavorite(1L, emptyList())
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2)
            viewModel.shownTitles shouldContainExactly listOf(2L)
        }

    @Test
    fun `given one visible title when the library has it after a visit then loads the next page`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerByPage(lastPage = 30)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            viewModel.shownTitles shouldContainExactly listOf(1L)
            fillLibrary()

            // When
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2)
            viewModel.shownTitles shouldContainExactly listOf(2L)
        }

    @Test
    fun `given visible titles when the next pages show no new one then loads pages until one shows`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerByPage(lastPage = 30, inLibrary = 2..4)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1)

            // When
            viewModel.loadNextItems()
            advanceTimeBy(1.5.seconds)

            // Then
            requestedPages shouldContainExactly listOf(1, 2, 3)
            viewModel.shownTitles shouldContainExactly listOf(1L)
            viewModel.state.initialLoading shouldBe false
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1, 2, 3, 4, 5)
            viewModel.shownTitles shouldContainExactly listOf(1L, 5L)
        }

    @Test
    fun `given a loaded list when the next page is asked for twice at once then loads one page`() =
        runTest {
            // Given
            answerByPage(lastPage = 30, time = Duration.ZERO)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()

            // When
            viewModel.loadNextItems()
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2)
            viewModel.shownTitles shouldContainExactly listOf(1L, 2L)
        }

    @Test
    fun `given a library filter that hides page after page when 10 pages showed nothing then waits for the user`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerByPage(lastPage = 25, inLibrary = 1..25)

            // When 1
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..10).toList()
            viewModel.state.loadingPaused shouldBe true
            viewModel.state.visibleItemCount shouldBe 0
            viewModel.state.initialLoading shouldBe false

            // When 2
            viewModel.loadNextItems()
            advanceTimeBy(0.5.seconds)

            // Then 2
            viewModel.state.loadingPaused shouldBe false
            viewModel.state.initialLoading shouldBe true
            advanceUntilIdle()
            requestedPages shouldContainExactly (1..20).toList()
            viewModel.state.loadingPaused shouldBe true

            // When 3
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 3
            requestedPages shouldContainExactly (1..25).toList()
            viewModel.state.endReached shouldBe true
            viewModel.state.loadingPaused shouldBe false
            viewModel.state.visibleItemCount shouldBe 0
        }

    @Test
    fun `given a list that waits for the user when it loads more then the button stays until a new title shows`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerByPage(lastPage = 30, inLibrary = 2..22)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            // The number of requested pages at each change of the button
            val buttonChanges = mutableListOf<Pair<Int, Boolean>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.displayScreenState
                    .map { it.showLoadMore }
                    .distinctUntilChanged()
                    .collect { buttonChanges += requestedPages.size to it }
            }

            // When 1
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..11).toList()
            buttonChanges shouldContainExactly listOf(1 to false, 11 to true)

            // When 2
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 2
            requestedPages shouldContainExactly (1..21).toList()
            buttonChanges shouldContainExactly listOf(1 to false, 11 to true)

            // When 3
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 3
            requestedPages shouldContainExactly (1..23).toList()
            viewModel.shownTitles shouldContainExactly listOf(1L, 23L)
            buttonChanges shouldContainExactly listOf(1 to false, 11 to true, 23 to false)
        }

    @Test
    fun `given a list that waits for the user when the library filter changes then loads pages again`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_IN_LIBRARY)
            answerByPage(lastPage = 30)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            viewModel.state.loadingPaused shouldBe true

            // When 1
            viewModel.switchLibraryEntryVisibility(LibraryEntryVisibility.SHOW_ALL)
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..10).toList()
            viewModel.shownTitles shouldHaveSize 10
            viewModel.state.loadingPaused shouldBe false

            // When 2
            viewModel.switchLibraryEntryVisibility(LibraryEntryVisibility.SHOW_IN_LIBRARY)
            advanceUntilIdle()

            // Then 2
            requestedPages shouldContainExactly (1..20).toList()
            viewModel.state.loadingPaused shouldBe true
        }

    @Test
    fun `given a name search with empty pages when 10 pages showed nothing then waits for the user`() =
        runTest {
            // Given
            val result = DisplayResult(title = "One", information = "", uuid = "1")
            coEvery { mockDisplayRepository.getPage(any(), any()) } coAnswers
                {
                    val page = firstArg<Int>()
                    requestedPages += page
                    delay(1.seconds)
                    Ok(
                        DisplayPageResult(
                            hasNextPage = true,
                            displayResult = if (page == 12) listOf(result) else emptyList(),
                        ),
                    )
                }

            // When 1
            val viewModel = DisplayViewModel(DisplayScreenType.AuthorByName(UiText.String("One")))
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..10).toList()
            viewModel.state.loadingPaused shouldBe true

            // When 2
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 2
            requestedPages shouldContainExactly (1..12).toList()
            viewModel.state.visibleItemCount shouldBe 1
            viewModel.state.showLoadMore shouldBe false
        }

    @Test
    fun `given a list or a name search without results when it ends then has nothing to show`() =
        runTest {
            listOf(
                    DisplayScreenType.RecentlyAdded,
                    DisplayScreenType.AuthorByName(UiText.String("Nobody")),
                )
                .forEach { screenType ->
                    withClue("${screenType::class.simpleName}") {
                        // When
                        val viewModel = DisplayViewModel(screenType)
                        viewModel.state.initialLoading shouldBe true
                        advanceUntilIdle()

                        // Then
                        viewModel.state.visibleItemCount shouldBe 0
                        viewModel.state.initialLoading shouldBe false
                        viewModel.state.loadingPaused shouldBe false
                    }
                }
        }

    @Test
    fun `given a name search with a result when it ends then has something to show`() = runTest {
        // Given
        coEvery { mockDisplayRepository.getPage(any(), any()) } returns
            Ok(
                DisplayPageResult(
                    displayResult =
                        listOf(DisplayResult(title = "One", information = "", uuid = "1")),
                ),
            )

        // When
        val viewModel = DisplayViewModel(DisplayScreenType.GroupByName(UiText.String("One")))
        advanceUntilIdle()

        // Then
        viewModel.state.visibleItemCount shouldBe 1
        viewModel.state.initialLoading shouldBe false
    }

    @Test
    fun `given the first page failed when it is loaded again then shows its titles`() = runTest {
        // Given
        failPages()
        val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
        advanceUntilIdle()
        viewModel.state.error shouldBe "timeout"
        viewModel.state.initialLoading shouldBe false

        // When
        answerByPage(lastPage = 30)
        viewModel.loadNextItems()
        advanceTimeBy(0.5.seconds)

        // Then
        viewModel.state.initialLoading shouldBe true
        advanceUntilIdle()
        requestedPages shouldContainExactly listOf(1, 1)
        viewModel.state.error shouldBe null
        viewModel.shownTitles shouldContainExactly listOf(1L)
    }

    @Test
    fun `given a later page failed when it is loaded again then keeps the titles before it`() =
        runTest {
            // Given
            answerByPage(lastPage = 30)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            failPages()
            viewModel.loadNextItems()
            advanceUntilIdle()
            viewModel.state.error shouldBe "timeout"

            // When
            answerByPage(lastPage = 30)
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2, 2)
            viewModel.state.error shouldBe null
            viewModel.shownTitles shouldContainExactly listOf(1L, 2L)
        }

    @Test
    fun `given titles are read from the library when the next page arrives then shows both pages`() =
        runTest {
            // Given
            answerByPage(lastPage = 30)
            val viewModel = DisplayViewModel(DisplayScreenType.RecentlyAdded)
            advanceUntilIdle()
            viewModel.loadNextItems()
            val libraryRead = CompletableDeferred<Unit>()
            fillLibrary(libraryRead)
            viewModel.updateMangaForChanges()

            // When
            advanceTimeBy(1.5.seconds)
            libraryRead.complete(Unit)
            advanceUntilIdle()

            // Then
            viewModel.state.allDisplayManga.map { it.mangaId to it.inLibrary } shouldContainExactly
                listOf(1L to true, 2L to true)
            viewModel.shownTitles shouldContainExactly listOf(1L, 2L)
        }

    @Test
    fun `given all DisplayScreenType variants when initialized then maps each to expected DisplayPageQuery`() =
        runTest {
            // Given
            val cases =
                listOf(
                    DisplayScreenType.LatestChapters to DisplayPageQuery.LatestChapters,
                    DisplayScreenType.FeedUpdates to DisplayPageQuery.FeedUpdates,
                    DisplayScreenType.RecentlyAdded to DisplayPageQuery.RecentlyAdded,
                    DisplayScreenType.PopularNewTitles to DisplayPageQuery.PopularNewTitles,
                    DisplayScreenType.List(
                        title = UiText.String("Staff Picks"),
                        listUUID = "list-uuid-1",
                    ) to DisplayPageQuery.MangaList("list-uuid-1"),
                    DisplayScreenType.AuthorByName(
                        title = UiText.String("Naoki Urasawa"),
                    ) to DisplayPageQuery.AuthorByName("Naoki Urasawa"),
                    DisplayScreenType.AuthorWithUuid(
                        title = UiText.String("Naoki Urasawa"),
                        authorUUID = "author-uuid-1",
                    ) to DisplayPageQuery.AuthorByUuid("author-uuid-1"),
                    DisplayScreenType.GroupByName(
                        title = UiText.String("ScanGroup"),
                    ) to DisplayPageQuery.GroupByName("ScanGroup"),
                    DisplayScreenType.GroupByUuid(
                        title = UiText.String("ScanGroup"),
                        groupUUID = "group-uuid-1",
                    ) to DisplayPageQuery.GroupByUuid("group-uuid-1"),
                    DisplayScreenType.Tag(
                        title = UiText.String("Action"),
                    ) to DisplayPageQuery.Tag("Action"),
                )

            cases.forEach { (screenType, expectedQuery) ->
                // When
                DisplayViewModel(screenType)
                advanceUntilIdle()

                // Then
                coVerify(exactly = 1) { mockDisplayRepository.getPage(1, expectedQuery) }
            }
        }
}
