package org.nekomanga.presentation.screens.browse

import android.content.Context
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.BrowseFilterImpl
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.activeNetworkState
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
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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
import org.nekomanga.domain.manga.MangaContentRating
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.components.UiText
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.filter.CalculateDexFilterUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import tachiyomi.core.preference.Preference
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class BrowseViewModelTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private val online = NetworkState(isConnected = true, isValidated = true, isUnmetered = true)
    private val offline =
        NetworkState(isConnected = false, isValidated = false, isUnmetered = false)
    private val displayManga =
        DisplayManga(
            mangaId = 1L,
            inLibrary = false,
            currentArtwork = Artwork(mangaId = 1L),
            url = "/title/1",
            originalTitle = "Title",
            userTitle = "",
            displayTextRes = FollowStatus.READING.stringRes,
        )

    private lateinit var mockContext: Context
    private lateinit var mockBrowseRepository: BrowseRepository
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockLibraryPreferences: LibraryPreferences
    private lateinit var mockMangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockMangaDexPreferences: MangaDexPreferences
    private lateinit var mockSecurityPreferences: SecurityPreferences
    private lateinit var mockBrowseFilterRepository: BrowseFilterRepository
    private lateinit var mockMangaRepository: MangaRepository
    private lateinit var mockCategoryRepository: CategoryRepository
    private lateinit var mockMangaUseCases: MangaUseCases
    private lateinit var calculateDexFilterUseCase: CalculateDexFilterUseCase

    private val savedFilterStore = mutableListOf<BrowseFilterImpl>()
    private val requestedPages = mutableListOf<Int>()

    private val defaultVisibleRatings =
        setOf(MdConstants.ContentRating.safe, MdConstants.ContentRating.suggestive)

    private fun <T> mockPreference(defaultValue: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns defaultValue
        every { pref.changes() } returns flowOf(defaultValue)
        return pref
    }

    private fun buildDexFilters(
        queryText: String = "",
        hasAvailableChapters: Boolean = false,
    ): DexFilters {
        val contentRatings =
            MangaContentRating.getOrdered()
                .map { Filter.ContentRating(it, defaultVisibleRatings.contains(it.key)) }
                .toList()
        return DexFilters(
            query = Filter.Query(queryText, QueryType.Title),
            contentRatings = contentRatings,
            contentRatingVisible = true,
            hasAvailableChapters = Filter.HasAvailableChapters(hasAvailableChapters),
        )
    }

    /**
     * Makes [Dispatchers.IO] run each block in place. A nested launch then runs before the rest of
     * its caller, as it can on a free IO thread. The test dispatcher always runs the nested launch
     * last, so a caller that clears the error of that launch would pass the test.
     */
    private fun runIoInPlace() {
        every { Dispatchers.IO } returns
            object : CoroutineDispatcher() {
                override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
            }
    }

    /**
     * Makes each search request take a second. Page n is item n of [pages]. MangaDex answers a
     * request for a later page with an empty page, until it refuses the requests. Here it refuses
     * every page after 5.
     */
    private fun answerSearch(vararg pages: Pair<Boolean, List<DisplayManga>>) {
        coEvery { mockBrowseRepository.getSearchPage(any(), any()) } coAnswers
            {
                val page = firstArg<Int>()
                requestedPages += page
                delay(1.seconds)
                if (page > 5) Err(ResultError.Generic("page $page"))
                else Ok(pages.getOrNull(page - 1) ?: (false to emptyList()))
            }
    }

    private fun title(number: Int, inLibrary: Boolean = false) =
        displayManga.copy(
            mangaId = number.toLong(),
            url = "/title/$number",
            inLibrary = inLibrary,
        )

    /**
     * Makes a search of [lastPage] pages. Page n has only title n, and takes [time] to load. The
     * library has the titles with the numbers in [inLibrary].
     */
    private fun answerSearchByPage(
        lastPage: Int,
        inLibrary: IntRange = IntRange.EMPTY,
        time: Duration = 1.seconds,
    ) {
        coEvery { mockBrowseRepository.getSearchPage(any(), any()) } coAnswers
            {
                val page = firstArg<Int>()
                requestedPages += page
                delay(time)
                Ok((page < lastPage) to listOf(title(page, inLibrary = page in inLibrary)))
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

    private val BrowseViewModel.shownTitles: List<Long>
        get() = browseScreenState.value.displayMangaHolder.filteredDisplayManga.map { it.mangaId }

    @BeforeEach
    fun setup() {
        Timber.uprootAll()
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher

        mockkStatic(Context::activeNetworkState)
        every { any<Context>().activeNetworkState() } returns online

        savedFilterStore.clear()
        initMocks()
        stubPreferences()
        stubRepositories()
        registerInjektDependencies()
    }

    private fun initMocks() {
        mockContext = mockk(relaxed = true)
        mockBrowseRepository = mockk()
        mockPreferences = mockk()
        mockLibraryPreferences = mockk()
        mockMangaDetailsPreferences = mockk()
        mockMangaDexPreferences = mockk()
        mockSecurityPreferences = mockk()
        mockBrowseFilterRepository = mockk()
        mockMangaRepository = mockk()
        mockCategoryRepository = mockk()
        mockMangaUseCases = mockk(relaxed = true)
        calculateDexFilterUseCase = CalculateDexFilterUseCase()
    }

    private fun stubPreferences() {
        every { mockPreferences.context } returns mockContext
        every { mockPreferences.browseAsList() } returns mockPreference(false)
        every { mockPreferences.browseDisplayMode() } returns mockPreference(0)
        every { mockPreferences.useVividColorHeaders() } returns mockPreference(true)

        every { mockLibraryPreferences.outlineOnCovers() } returns mockPreference(false)
        every { mockLibraryPreferences.layout() } returns
            mockPreference(LibraryDisplayMode.ComfortableGrid)
        every { mockLibraryPreferences.gridSize() } returns mockPreference(2f)
        every { mockLibraryPreferences.defaultCategory() } returns mockPreference(-1)

        every { mockMangaDetailsPreferences.dynamicCovers() } returns mockPreference(false)

        every { mockMangaDexPreferences.visibleContentRatings() } returns
            mockPreference(defaultVisibleRatings)
        every { mockMangaDexPreferences.showContentRatingFilter() } returns mockPreference(true)

        every { mockSecurityPreferences.incognitoMode() } returns mockPreference(false)
    }

    private fun stubRepositories() {
        every { mockBrowseRepository.isLoggedInFlow() } returns flowOf(false)
        // A homepage that loaded always has sections
        coEvery { mockBrowseRepository.getHomePage() } returns
            Ok(listOf(BrowseHomeSection(DisplayScreenType.RecentlyAdded, listOf(displayManga))))
        coEvery { mockBrowseRepository.getSearchPage(any(), any()) } returns
            Ok(false to listOf(displayManga))

        coEvery { mockCategoryRepository.getCategories() } returns emptyList()

        coEvery { mockBrowseFilterRepository.getBrowseFilters() } answers
            {
                savedFilterStore.toList()
            }
        coEvery { mockBrowseFilterRepository.insertBrowseFilter(any()) } answers
            {
                val filter = firstArg<BrowseFilterImpl>()
                savedFilterStore.removeAll { it.name == filter.name }
                savedFilterStore.add(filter.copy(id = filter.id ?: (savedFilterStore.size + 1L)))
            }
        coEvery { mockBrowseFilterRepository.insertBrowseFilters(any()) } answers
            {
                val filters = firstArg<List<BrowseFilterImpl>>()
                savedFilterStore.clear()
                savedFilterStore.addAll(filters)
            }
        coEvery { mockBrowseFilterRepository.deleteBrowseFilterByName(any()) } answers
            {
                val targetName = firstArg<String>()
                savedFilterStore.removeAll { it.name == targetName }
            }
    }

    private fun registerInjektDependencies() {
        val categoryUseCases =
            CategoryUseCases(
                mangaRepository = mockMangaRepository,
                categoryRepository = mockCategoryRepository,
                libraryPreferences = mockLibraryPreferences,
            )

        Injekt.addSingleton(mockBrowseRepository)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockLibraryPreferences)
        Injekt.addSingleton(mockMangaDetailsPreferences)
        Injekt.addSingleton(mockMangaDexPreferences)
        Injekt.addSingleton(mockSecurityPreferences)
        Injekt.addSingleton(mockBrowseFilterRepository)
        Injekt.addSingleton(mockMangaRepository)
        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(mockMangaUseCases)
        Injekt.addSingleton(calculateDexFilterUseCase)
    }

    @AfterEach
    fun tearDown() {
        Timber.uprootAll()
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    @Test
    fun `given saved filters when loaded reset and modified then maps SavedFilterUiModel and toggles isSelected accurately`() =
        runTest {
            // Given
            val actionFilters = buildDexFilters(queryText = "Dungeon", hasAvailableChapters = true)
            val romanceFilters =
                buildDexFilters(queryText = "Romance", hasAvailableChapters = false)
            savedFilterStore.addAll(
                listOf(
                    BrowseFilterImpl(
                        id = 11L,
                        name = "Dungeon Filter",
                        default = false,
                        dexFilters = Json.encodeToString(actionFilters),
                    ),
                    BrowseFilterImpl(
                        id = null,
                        name = "Romance Filter",
                        default = false,
                        dexFilters = Json.encodeToString(romanceFilters),
                    ),
                ),
            )

            val viewModel = BrowseViewModel()
            advanceUntilIdle()

            viewModel.browseScreenState.value.savedFilters shouldContainExactly
                listOf(
                    SavedFilterUiModel(
                        id = 11L,
                        name = "Dungeon Filter",
                        isDefault = false,
                        isSelected = false,
                    ),
                    SavedFilterUiModel(
                        id = 0L,
                        name = "Romance Filter",
                        isDefault = false,
                        isSelected = false,
                    ),
                )

            // When 1: loadFilter selects "Dungeon Filter"
            viewModel.loadFilter("Dungeon Filter")
            advanceUntilIdle()

            // Then 1: filters adopt actionFilters and isSelected flips to true
            viewModel.browseScreenState.value.filters shouldBe actionFilters
            viewModel.browseScreenState.value.savedFilters.map {
                it.name to it.isSelected
            } shouldContainExactly listOf("Dungeon Filter" to true, "Romance Filter" to false)

            // When 2: resetFilter restores initial blank filters
            viewModel.resetFilter()
            advanceUntilIdle()

            // Then 2: isSelected flips back to false
            viewModel.browseScreenState.value.filters shouldBe buildDexFilters()
            viewModel.browseScreenState.value.savedFilters.all { !it.isSelected } shouldBe true

            // When 3: loadFilter again, then filterChanged mutates active filters
            viewModel.loadFilter("Romance Filter")
            advanceUntilIdle()
            viewModel.browseScreenState.value.savedFilters.map {
                it.name to it.isSelected
            } shouldContainExactly listOf("Dungeon Filter" to false, "Romance Filter" to true)

            viewModel.filterChanged(Filter.HasAvailableChapters(true))
            advanceUntilIdle()

            // Then 3: mutated filters no longer match saved filter so isSelected flips to false
            viewModel.browseScreenState.value.filters.hasAvailableChapters.state shouldBe true
            viewModel.browseScreenState.value.savedFilters.all { !it.isSelected } shouldBe true
        }

    @Test
    fun `given default saved filter in repository when BrowseViewModel initializes then adopts default DexFilters and marks isDefault and isSelected true`() =
        runTest {
            // Given
            val defaultDexFilters =
                buildDexFilters(queryText = "Slice of Life", hasAvailableChapters = true)
            val otherDexFilters = buildDexFilters(queryText = "Sci-Fi")
            savedFilterStore.addAll(
                listOf(
                    BrowseFilterImpl(
                        id = 1L,
                        name = "Sci-Fi",
                        default = false,
                        dexFilters = Json.encodeToString(otherDexFilters),
                    ),
                    BrowseFilterImpl(
                        id = 2L,
                        name = "Daily Default",
                        default = true,
                        dexFilters = Json.encodeToString(defaultDexFilters),
                    ),
                ),
            )

            // When
            val viewModel = BrowseViewModel()
            advanceUntilIdle()

            // Then
            viewModel.browseScreenState.value.filters shouldBe defaultDexFilters
            viewModel.browseScreenState.value.savedFilters shouldContainExactly
                listOf(
                    SavedFilterUiModel(
                        id = 1L,
                        name = "Sci-Fi",
                        isDefault = false,
                        isSelected = false,
                    ),
                    SavedFilterUiModel(
                        id = 2L,
                        name = "Daily Default",
                        isDefault = true,
                        isSelected = true,
                    ),
                )
        }

    @Test
    fun `given saved filter with malformed JSON when initialized and loaded then does not crash renders isSelected false and leaves current filters untouched`() =
        runTest {
            // Given
            val validDexFilters = buildDexFilters(queryText = "Valid Query")
            savedFilterStore.addAll(
                listOf(
                    BrowseFilterImpl(
                        id = 1L,
                        name = "Corrupted Default",
                        default = true,
                        dexFilters = "{ malformed-json: [[[",
                    ),
                    BrowseFilterImpl(
                        id = 2L,
                        name = "Valid Filter",
                        default = false,
                        dexFilters = Json.encodeToString(validDexFilters),
                    ),
                ),
            )

            // When 1: ViewModel initializes with corrupted default filter
            val viewModel = BrowseViewModel()
            advanceUntilIdle()

            // Then 1: Does not crash, keeps initial filters, and renders corrupted entry unselected
            viewModel.browseScreenState.value.filters shouldBe buildDexFilters()
            viewModel.browseScreenState.value.savedFilters shouldContainExactly
                listOf(
                    SavedFilterUiModel(
                        id = 1L,
                        name = "Corrupted Default",
                        isDefault = true,
                        isSelected = false,
                    ),
                    SavedFilterUiModel(
                        id = 2L,
                        name = "Valid Filter",
                        isDefault = false,
                        isSelected = false,
                    ),
                )

            // Select valid filter first to establish non-initial active filters
            viewModel.loadFilter("Valid Filter")
            advanceUntilIdle()
            viewModel.browseScreenState.value.filters shouldBe validDexFilters

            // When 2: Attempting to load corrupted filter
            viewModel.loadFilter("Corrupted Default")
            advanceUntilIdle()

            // Then 2: Current filters and selection remain untouched
            viewModel.browseScreenState.value.filters shouldBe validDexFilters
            viewModel.browseScreenState.value.savedFilters.map {
                it.name to it.isSelected
            } shouldContainExactly listOf("Corrupted Default" to false, "Valid Filter" to true)
        }

    @Test
    fun `given saved filter when loadFilter called with unknown name or uppercase name then unknown no-ops and case-insensitive match loads DexFilters`() =
        runTest {
            // Given
            val myDexFilters = buildDexFilters(queryText = "Frieren", hasAvailableChapters = true)
            savedFilterStore.add(
                BrowseFilterImpl(
                    id = 5L,
                    name = "My Filter",
                    default = false,
                    dexFilters = Json.encodeToString(myDexFilters),
                ),
            )

            val viewModel = BrowseViewModel()
            advanceUntilIdle()
            val initialFilters = viewModel.browseScreenState.value.filters

            // When 1: Unknown filter name
            viewModel.loadFilter("NonExistent Filter")
            advanceUntilIdle()

            // Then 1: No-op
            viewModel.browseScreenState.value.filters shouldBe initialFilters
            viewModel.browseScreenState.value.savedFilters.single().isSelected shouldBe false

            // When 2: Case-insensitive filter name
            viewModel.loadFilter("MY FILTER")
            advanceUntilIdle()

            // Then 2: Loads matching DexFilters and marks saved filter selected
            viewModel.browseScreenState.value.filters shouldBe myDexFilters
            viewModel.browseScreenState.value.savedFilters.single().isSelected shouldBe true
        }

    @Test
    fun `given BrowseViewModel when saveFilter markFilterAsDefault and deleteFilter called then delegates to browseFilterRepository and refreshes savedFilters`() =
        runTest {
            // Given
            val firstFilters = buildDexFilters(queryText = "First")
            savedFilterStore.add(
                BrowseFilterImpl(
                    id = 1L,
                    name = "First",
                    default = true,
                    dexFilters = Json.encodeToString(firstFilters),
                ),
            )

            val viewModel = BrowseViewModel()
            advanceUntilIdle()

            // Mutate current filters and save as "Second"
            viewModel.filterChanged(Filter.Query("Second", QueryType.Title))
            advanceUntilIdle()
            val secondFilters = viewModel.browseScreenState.value.filters

            // When 1: saveFilter("Second")
            val insertedSlot = slot<BrowseFilterImpl>()
            viewModel.saveFilter("Second")
            advanceUntilIdle()

            // Then 1: Inserts encoded filter and refreshes savedFilters with "Second" selected
            coVerify(exactly = 1) {
                mockBrowseFilterRepository.insertBrowseFilter(capture(insertedSlot))
            }
            insertedSlot.captured.name shouldBe "Second"
            insertedSlot.captured.default shouldBe false
            Json.decodeFromString<DexFilters>(insertedSlot.captured.dexFilters) shouldBe
                secondFilters
            viewModel.browseScreenState.value.savedFilters shouldHaveSize 2
            viewModel.browseScreenState.value.savedFilters.map {
                Triple(it.name, it.isDefault, it.isSelected)
            } shouldContainExactly
                listOf(
                    Triple("First", true, false),
                    Triple("Second", false, true),
                )

            // When 2: markFilterAsDefault("Second", true) switches default exclusively to "Second"
            viewModel.markFilterAsDefault("Second", makeDefault = true)
            advanceUntilIdle()

            // Then 2
            coVerify(exactly = 1) {
                mockBrowseFilterRepository.insertBrowseFilters(
                    match { list ->
                        list.size == 2 &&
                            list.first { it.name == "First" }.default == false &&
                            list.first { it.name == "Second" }.default == true
                    },
                )
            }
            viewModel.browseScreenState.value.savedFilters.map {
                it.name to it.isDefault
            } shouldContainExactly listOf("First" to false, "Second" to true)

            // When 3: markFilterAsDefault("Second", false) clears default flag
            viewModel.markFilterAsDefault("Second", makeDefault = false)
            advanceUntilIdle()

            // Then 3
            coVerify(exactly = 1) {
                mockBrowseFilterRepository.insertBrowseFilters(
                    match { list -> list.size == 2 && list.none { it.default } },
                )
            }
            viewModel.browseScreenState.value.savedFilters.none { it.isDefault } shouldBe true

            // When 4: deleteFilter("First")
            viewModel.deleteFilter("First")
            advanceUntilIdle()

            // Then 4: Deletes by name and refreshes savedFilters
            coVerify(exactly = 1) { mockBrowseFilterRepository.deleteBrowseFilterByName("First") }
            viewModel.browseScreenState.value.savedFilters.map { it.name } shouldContainExactly
                listOf("Second")

            // Delete remaining filter -> empty list
            viewModel.deleteFilter("Second")
            advanceUntilIdle()
            viewModel.browseScreenState.value.savedFilters.shouldBeEmpty()
        }

    @Test
    fun `given My follows failed to load when retry is called then loads the follows again`() =
        runTest {
            // Given
            coEvery { mockBrowseRepository.getFollows() } returnsMany
                listOf(Err(ResultError.Generic("timeout")), Ok(listOf(displayManga)))
            val viewModel = BrowseViewModel()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            advanceUntilIdle()
            viewModel.browseScreenState.value.error shouldBe UiText.String("timeout")

            // When
            viewModel.retry()
            advanceUntilIdle()

            // Then
            val state = viewModel.browseScreenState.value
            state.screenType shouldBe BrowseScreenType.Follows
            state.error shouldBe null
            state.initialLoading shouldBe false
            state.displayMangaHolder.resultType shouldBe BrowseScreenType.Follows
            state.displayMangaHolder.allDisplayManga shouldContainExactly listOf(displayManga)
            coVerify(exactly = 0) { mockBrowseRepository.getSearchPage(any(), any()) }
        }

    @Test
    fun `given My follows opened without a network when retry is called online then loads the follows`() =
        runTest {
            // Given
            coEvery { mockBrowseRepository.getFollows() } returns Ok(listOf(displayManga))
            val viewModel = BrowseViewModel()
            advanceUntilIdle()
            every { any<Context>().activeNetworkState() } returns offline
            viewModel.changeScreenType(BrowseScreenType.Follows)
            advanceUntilIdle()
            viewModel.browseScreenState.value.error shouldBe
                UiText.StringResource(R.string.no_network_connection)

            // When
            every { any<Context>().activeNetworkState() } returns online
            viewModel.retry()
            advanceUntilIdle()

            // Then
            val state = viewModel.browseScreenState.value
            state.screenType shouldBe BrowseScreenType.Follows
            state.error shouldBe null
            state.initialLoading shouldBe false
            state.displayMangaHolder.allDisplayManga shouldContainExactly listOf(displayManga)
            coVerify(exactly = 1) { mockBrowseRepository.getFollows() }
        }

    @Test
    fun `given the homepage or a search failed to load when retry is called then loads the same tab again`() =
        runTest {
            // Given
            coEvery { mockBrowseRepository.getHomePage() } returnsMany
                listOf(Err(ResultError.Generic("timeout")), Ok(emptyList()))
            coEvery { mockBrowseRepository.getSearchPage(any(), any()) } returnsMany
                listOf(Err(ResultError.Generic("timeout")), Ok(false to listOf(displayManga)))
            val viewModel = BrowseViewModel()
            advanceUntilIdle()
            viewModel.browseScreenState.value.error shouldBe UiText.String("timeout")

            // When 1
            viewModel.retry()
            advanceUntilIdle()

            // Then 1
            viewModel.browseScreenState.value.screenType shouldBe BrowseScreenType.Homepage
            viewModel.browseScreenState.value.error shouldBe null
            coVerify(exactly = 2) { mockBrowseRepository.getHomePage() }

            // When 2
            viewModel.getSearchPage()
            advanceUntilIdle()
            viewModel.browseScreenState.value.error shouldBe UiText.String("timeout")
            viewModel.retry()
            advanceUntilIdle()

            // Then 2
            viewModel.browseScreenState.value.screenType shouldBe BrowseScreenType.Filter
            viewModel.browseScreenState.value.error shouldBe null
            coVerify(exactly = 2) { mockBrowseRepository.getSearchPage(any(), any()) }
        }

    @Test
    fun `given no network when My follows is opened then the error stays until another tab is opened`() =
        runTest {
            // Given
            val viewModel = BrowseViewModel()
            advanceUntilIdle()
            every { any<Context>().activeNetworkState() } returns offline
            runIoInPlace()

            // When 1
            viewModel.changeScreenType(BrowseScreenType.Follows)
            advanceUntilIdle()

            // Then 1
            viewModel.browseScreenState.value.screenType shouldBe BrowseScreenType.Follows
            viewModel.browseScreenState.value.error shouldBe
                UiText.StringResource(R.string.no_network_connection)

            // When 2
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            advanceUntilIdle()

            // Then 2
            viewModel.browseScreenState.value.screenType shouldBe BrowseScreenType.Homepage
            viewModel.browseScreenState.value.error shouldBe null
        }

    @Test
    fun `given a search started without a network when retry is called online then runs the search`() =
        runTest {
            coEvery { mockBrowseRepository.getFollows() } returns Ok(listOf(displayManga))
            listOf(BrowseScreenType.Homepage, BrowseScreenType.Follows).forEach { openTab ->
                withClue("started from $openTab") {
                    // Given
                    val viewModel = BrowseViewModel()
                    viewModel.changeScreenType(openTab)
                    advanceUntilIdle()
                    every { any<Context>().activeNetworkState() } returns offline
                    viewModel.getSearchPage()
                    advanceUntilIdle()
                    viewModel.browseScreenState.value.error shouldBe
                        UiText.StringResource(R.string.no_network_connection)
                    viewModel.browseScreenState.value.initialLoading shouldBe false

                    // When
                    every { any<Context>().activeNetworkState() } returns online
                    viewModel.retry()
                    advanceUntilIdle()

                    // Then
                    val state = viewModel.browseScreenState.value
                    state.screenType shouldBe BrowseScreenType.Filter
                    state.error shouldBe null
                    state.displayMangaHolder.resultType shouldBe BrowseScreenType.Filter
                    state.displayMangaHolder.allDisplayManga shouldContainExactly
                        listOf(displayManga)
                }
            }
        }

    @Test
    fun `given a search without results when it ends then asks for no other page`() = runTest {
        // Given
        answerSearch(false to emptyList())
        val viewModel = BrowseViewModel()

        // When
        viewModel.getSearchPage()
        advanceUntilIdle()

        // Then
        requestedPages shouldContainExactly listOf(1)
        val state = viewModel.browseScreenState.value
        state.displayMangaHolder.allDisplayManga.shouldBeEmpty()
        state.endReached shouldBe true
        state.initialLoading shouldBe false
        state.pageLoading shouldBe false
        state.error shouldBe null
    }

    @Test
    fun `given a search without results when the next search runs then shows its first page`() =
        runTest {
            // Given
            answerSearch(false to emptyList())
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceTimeBy(1.5.seconds)
            viewModel.browseScreenState.value.initialLoading shouldBe false

            // When
            answerSearch(false to listOf(displayManga))
            viewModel.getSearchPage()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 1)
            val state = viewModel.browseScreenState.value
            state.displayMangaHolder.allDisplayManga shouldContainExactly listOf(displayManga)
            state.error shouldBe null
        }

    @Test
    fun `given a search without results when another tab is opened then stays on that tab`() =
        runTest {
            // Given
            answerSearch(false to emptyList())
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceTimeBy(1.5.seconds)

            // When
            viewModel.changeScreenType(BrowseScreenType.Homepage)
            advanceUntilIdle()

            // Then
            viewModel.browseScreenState.value.screenType shouldBe BrowseScreenType.Homepage
        }

    @Test
    fun `given a library filter that hides the first page when a search runs then loads pages until a title shows`() =
        runTest {
            // Given
            every { mockPreferences.browseDisplayMode() } returns
                mockPreference(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearch(
                true to listOf(displayManga.copy(url = "/title/2", inLibrary = true)),
                true to listOf(displayManga),
                false to listOf(displayManga.copy(url = "/title/3")),
            )
            val viewModel = BrowseViewModel()

            // When
            viewModel.getSearchPage()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2)
            val state = viewModel.browseScreenState.value
            state.displayMangaHolder.filteredDisplayManga shouldContainExactly listOf(displayManga)
            state.endReached shouldBe false
        }

    @Test
    fun `given a library filter that hides every result when the last page is loaded then asks for no other page`() =
        runTest {
            // Given
            every { mockPreferences.browseDisplayMode() } returns
                mockPreference(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearch(
                true to listOf(displayManga.copy(url = "/title/2", inLibrary = true)),
                false to listOf(displayManga.copy(url = "/title/3", inLibrary = true)),
            )
            val viewModel = BrowseViewModel()

            // When
            viewModel.getSearchPage()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1, 2)
            val state = viewModel.browseScreenState.value
            state.displayMangaHolder.allDisplayManga shouldHaveSize 2
            state.displayMangaHolder.filteredDisplayManga.shouldBeEmpty()
            state.endReached shouldBe true
            state.error shouldBe null
        }

    @Test
    fun `given search results when the library filter hides them all then loads pages until a title shows`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_ALL)
            answerSearchByPage(lastPage = 30, inLibrary = 1..3)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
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
            answerSearchByPage(lastPage = 30)
            coEvery { mockMangaUseCases.toggleMangaFavorite(1L, any(), any()) } returns true
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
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
            answerSearchByPage(lastPage = 30)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()
            viewModel.shownTitles shouldContainExactly listOf(1L)
            coEvery { mockMangaRepository.getMangaByIds(any()) } returns
                listOf(
                    Manga.create("/title/1", "Title").apply {
                        id = 1L
                        favorite = true
                    },
                )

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
            answerSearchByPage(lastPage = 30, inLibrary = 2..4)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1)

            // When
            viewModel.loadNextItems()
            advanceTimeBy(1.5.seconds)

            // Then
            requestedPages shouldContainExactly listOf(1, 2, 3)
            viewModel.shownTitles shouldContainExactly listOf(1L)
            viewModel.browseScreenState.value.initialLoading shouldBe false
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1, 2, 3, 4, 5)
            viewModel.shownTitles shouldContainExactly listOf(1L, 5L)
        }

    @Test
    fun `given search results when the next page is asked for twice at once then loads one page`() =
        runTest {
            // Given
            answerSearchByPage(lastPage = 30, time = Duration.ZERO)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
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
    fun `given the user left the search results when their next page is asked for then loads nothing`() =
        runTest {
            // Given
            answerSearchByPage(lastPage = 30)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()
            viewModel.changeScreenType(BrowseScreenType.Homepage)

            // When
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly listOf(1)
            viewModel.browseScreenState.value.pageLoading shouldBe false
        }

    @Test
    fun `given a library filter that hides page after page when 10 pages showed nothing then waits for the user`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearchByPage(lastPage = 30, inLibrary = 1..30)
            val viewModel = BrowseViewModel()

            // When 1
            viewModel.getSearchPage()
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..10).toList()
            viewModel.browseScreenState.value.loadingPaused shouldBe true
            viewModel.browseScreenState.value.initialLoading shouldBe false

            // When 2
            viewModel.loadNextItems()
            advanceTimeBy(0.5.seconds)

            // Then 2
            viewModel.browseScreenState.value.loadingPaused shouldBe false
            viewModel.browseScreenState.value.initialLoading shouldBe true
            advanceUntilIdle()
            requestedPages shouldContainExactly (1..20).toList()
            viewModel.browseScreenState.value.loadingPaused shouldBe true

            // When 3
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 3
            requestedPages shouldContainExactly (1..30).toList()
            viewModel.browseScreenState.value.endReached shouldBe true
            viewModel.browseScreenState.value.loadingPaused shouldBe false
        }

    @Test
    fun `given visible titles when 10 more pages show no new one then waits for the user`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearchByPage(lastPage = 30, inLibrary = 2..12)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()

            // When 1
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..11).toList()
            viewModel.browseScreenState.value.loadingPaused shouldBe true

            // When 2
            viewModel.loadNextItems()
            advanceUntilIdle()

            // Then 2
            requestedPages shouldContainExactly (1..13).toList()
            viewModel.shownTitles shouldContainExactly listOf(1L, 13L)
            viewModel.browseScreenState.value.loadingPaused shouldBe false
        }

    @Test
    fun `given a search that waits for the user when it loads more then the button stays until a new title shows`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearchByPage(lastPage = 30, inLibrary = 2..22)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()
            // The number of requested pages at each change of the button
            val buttonChanges = mutableListOf<Pair<Int, Boolean>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.browseScreenState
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
    fun `given a search that waits for the user when the library filter changes then loads pages again`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_IN_LIBRARY)
            answerSearchByPage(lastPage = 30)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()
            viewModel.browseScreenState.value.loadingPaused shouldBe true

            // When 1
            viewModel.switchLibraryEntryVisibility(LibraryEntryVisibility.SHOW_ALL)
            advanceUntilIdle()

            // Then 1
            requestedPages shouldContainExactly (1..10).toList()
            viewModel.shownTitles shouldHaveSize 10
            viewModel.browseScreenState.value.loadingPaused shouldBe false

            // When 2
            viewModel.switchLibraryEntryVisibility(LibraryEntryVisibility.SHOW_IN_LIBRARY)
            advanceUntilIdle()

            // Then 2
            requestedPages shouldContainExactly (1..20).toList()
            viewModel.browseScreenState.value.loadingPaused shouldBe true
        }

    @Test
    fun `given a search that showed nothing when the user searches again then loads 10 pages before it waits`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearchByPage(lastPage = 3, inLibrary = 1..3)
            val viewModel = BrowseViewModel()
            viewModel.getSearchPage()
            advanceUntilIdle()
            requestedPages shouldContainExactly listOf(1, 2, 3)

            // When
            requestedPages.clear()
            answerSearchByPage(lastPage = 30, inLibrary = 1..30)
            viewModel.getSearchPage()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly (1..10).toList()
            viewModel.browseScreenState.value.loadingPaused shouldBe true
        }

    @Test
    fun `given a library filter that hides the first pages when the next one loads then the tab still loads`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            answerSearchByPage(lastPage = 30, inLibrary = 1..2)
            val viewModel = BrowseViewModel()

            // When
            viewModel.getSearchPage()

            // Then
            listOf(0.5, 1.5, 2.5).forEach { time ->
                withClue("after $time seconds") {
                    advanceTimeBy((time * 1000).toLong() - testScheduler.currentTime)
                    viewModel.browseScreenState.value.initialLoading shouldBe true
                    viewModel.browseScreenState.value.pageLoading shouldBe true
                }
            }
            advanceUntilIdle()
            viewModel.shownTitles shouldContainExactly listOf(3L)
            viewModel.browseScreenState.value.initialLoading shouldBe false
            viewModel.browseScreenState.value.pageLoading shouldBe false
        }

    @Test
    fun `given a library filter that hides page after page when a page fails then shows the error`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            val hiddenPage = true to listOf(title(1, inLibrary = true))
            answerSearch(hiddenPage, hiddenPage, hiddenPage, hiddenPage, hiddenPage)
            val viewModel = BrowseViewModel()

            // When
            viewModel.getSearchPage()
            advanceUntilIdle()

            // Then
            requestedPages shouldContainExactly (1..6).toList()
            viewModel.browseScreenState.value.error shouldBe UiText.String("page 6")
            viewModel.browseScreenState.value.initialLoading shouldBe false
        }

    @Test
    fun `given library titles are hidden when My follows is read from the library again then hides the new library titles`() =
        runTest {
            // Given
            setLibraryFilter(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)
            coEvery { mockBrowseRepository.getFollows() } returns Ok(listOf(title(1), title(2)))
            val viewModel = BrowseViewModel()
            viewModel.changeScreenType(BrowseScreenType.Follows)
            advanceUntilIdle()
            coEvery { mockMangaRepository.getMangaByIds(any()) } returns
                listOf(1L to true, 2L to false).map { (mangaId, isFavorite) ->
                    Manga.create("/title/$mangaId", "Title").apply {
                        id = mangaId
                        favorite = isFavorite
                    }
                }

            // When
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            // Then
            val groups = viewModel.browseScreenState.value.displayMangaHolder.groupedDisplayManga
            groups.values.single().map { it.mangaId to it.isVisible } shouldContainExactly
                listOf(1L to false, 2L to true)
            viewModel.shownTitles shouldContainExactly listOf(2L)
        }
}
