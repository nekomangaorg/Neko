package eu.kanade.tachiyomi.ui.source.latest

import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.presentation.components.UiText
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

    private fun <T> mockPreference(defaultValue: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns defaultValue
        every { pref.changes() } returns flowOf(defaultValue)
        return pref
    }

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
}
