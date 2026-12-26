package org.nekomanga.presentation.screens.stats

import android.content.Context
import android.graphics.Color
import android.icu.text.NumberFormat
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.MangaReadingStatSummary
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.category.GetCategoriesUseCase
import org.nekomanga.usecases.library.ShouldUpdateMangaUseCase
import org.nekomanga.usecases.stats.AggregateDetailedStatsUseCase
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var mangaRepository: MangaRepository
    private lateinit var readingHistoryStatRepository: ReadingHistoryStatRepository
    private lateinit var trackRepository: TrackRepository
    private lateinit var mergeMangaRepository: MergeMangaRepository
    private lateinit var categoryUseCases: CategoryUseCases
    private lateinit var getCategoriesUseCase: GetCategoriesUseCase
    private lateinit var preferences: PreferencesHelper
    private lateinit var libraryPreferences: LibraryPreferences
    private lateinit var trackManager: TrackManager
    private lateinit var downloadManager: DownloadManager
    private lateinit var shouldUpdateMangaUseCase: ShouldUpdateMangaUseCase

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher
        mockkStatic(NumberFormat::class)
        val numberFormat: NumberFormat = mockk {
            every { format(any<Long>()) } answers { firstArg<Long>().toString() }
            every { format(any<Int>()) } answers { firstArg<Int>().toString() }
        }
        every { NumberFormat.getInstance(any<Int>()) } returns numberFormat
        mockkStatic(Color::class)
        every { Color.parseColor(any()) } returns 0
        mockkObject(StatsHelper)
        every { with(StatsHelper) { any<Long>().getReadDuration(any()) } } answers
            {
                val ms = firstArg<Long>()
                if (ms <= 0L) secondArg() else "${ms / 3_600_000L}h"
            }

        Injekt = InjektScope(DefaultRegistrar())

        val context: Context = mockk(relaxed = true)
        every { context.getString(any()) } returns "str"

        preferences = mockk(relaxed = true)
        every { preferences.context } returns context

        libraryPreferences = mockk(relaxed = true)
        every { libraryPreferences.lastUpdateTimestamp() } returns preference(0L)
        every { libraryPreferences.lastUpdateAttemptTimestamp() } returns preference(0L)
        every { libraryPreferences.lastUpdateDuration() } returns preference("")
        every { libraryPreferences.whichCategoriesToUpdate() } returns preference(emptySet())
        every { libraryPreferences.whichCategoriesToExclude() } returns preference(emptySet())
        every { libraryPreferences.autoUpdateMangaRestrictions() } returns preference(emptySet())

        getCategoriesUseCase = mockk(relaxed = true)
        coEvery { getCategoriesUseCase.getMangaCategories(any()) } returns emptyMap()
        coEvery { getCategoriesUseCase.get() } returns emptyList()
        categoryUseCases =
            mockk(relaxed = true) { every { getCategories } returns getCategoriesUseCase }

        readingHistoryStatRepository = mockk(relaxed = true)
        mangaRepository = mockk(relaxed = true)
        mergeMangaRepository = mockk(relaxed = true)
        trackRepository = mockk(relaxed = true)
        trackManager = mockk(relaxed = true)
        every { trackManager.services } returns hashMapOf()
        downloadManager = mockk(relaxed = true)
        shouldUpdateMangaUseCase = mockk(relaxed = true)

        coEvery { mergeMangaRepository.getAllMergeManga() } returns emptyList()
        coEvery { mangaRepository.getFavoriteMangaList() } returns emptyList()
        coEvery { trackRepository.getTracksForMangaByIds(any()) } returns emptyList()

        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(readingHistoryStatRepository)
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(trackRepository)
        Injekt.addSingleton(preferences)
        Injekt.addSingleton(libraryPreferences)
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(downloadManager)
        Injekt.addSingleton(shouldUpdateMangaUseCase)
        Injekt.addSingleton(AggregateDetailedStatsUseCase(defaultDispatcher = testDispatcher))
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given empty library when initialized then emits NoResults and stops loading`() =
        runTest(testDispatcher) {
            // Given
            coEvery { mangaRepository.getLibraryList() } returns emptyList()

            // When
            val viewModel = StatsViewModel()
            advanceUntilIdle()

            // Then
            assertEquals(
                StatsConstants.ScreenState.NoResults,
                viewModel.simpleState.value.screenState,
            )
            assertFalse(viewModel.detailState.value.isLoading)
        }

    @Test
    fun `given deleted completed chapters and stat summaries when initialized then preserves read counts, durations, and startYear`() =
        runTest(testDispatcher) {
            // Given
            val mangaWithDeletedChapters =
                LibraryManga().apply {
                    id = 1L
                    url = "/manga/1"
                    title = "Alpha"
                    read = 2 // live chapters only show 2 read
                    unread = 8
                }
            val mangaWithHigherLiveReads =
                LibraryManga().apply {
                    id = 2L
                    url = "/manga/2"
                    title = "Beta"
                    read = 8 // live chapters > stat count
                    unread = 2
                }
            val mangaWithInvalidEarliest =
                LibraryManga().apply {
                    id = 3L
                    url = "/manga/3"
                    title = "Gamma"
                    read = 0
                    unread = 5
                }
            coEvery { mangaRepository.getLibraryList() } returns
                listOf(mangaWithDeletedChapters, mangaWithHigherLiveReads, mangaWithInvalidEarliest)

            val zoneId = ZoneId.systemDefault()
            val jan1LocalMillis =
                LocalDate.of(2024, 1, 1).atStartOfDay(zoneId).toInstant().toEpochMilli()

            coEvery { readingHistoryStatRepository.getTotalReadDuration() } returns 3_600_000L
            coEvery { readingHistoryStatRepository.getPerMangaSummaryByUrls(any()) } returns
                mapOf(
                    "/manga/1" to
                        MangaReadingStatSummary(
                            mangaUrl = "/manga/1",
                            totalTimeRead = 1_200_000L,
                            earliestReadAt = jan1LocalMillis,
                            distinctChaptersRead = 5,
                        ),
                    "/manga/2" to
                        MangaReadingStatSummary(
                            mangaUrl = "/manga/2",
                            totalTimeRead = 2_400_000L,
                            earliestReadAt = null,
                            distinctChaptersRead = 3,
                        ),
                    "/manga/3" to
                        MangaReadingStatSummary(
                            mangaUrl = "/manga/3",
                            totalTimeRead = 0L,
                            earliestReadAt = 0L,
                            distinctChaptersRead = 0,
                        ),
                )

            // When
            val viewModel = StatsViewModel()
            advanceUntilIdle()

            // Then: Simple stats
            val simple = viewModel.simpleState.value
            assertEquals(StatsConstants.ScreenState.Simple, simple.screenState)
            // maxOf(2, 5) + maxOf(8, 3) + maxOf(0, 0) = 13
            assertEquals(13, simple.readCount)
            assertEquals("1h", simple.readDuration)

            // Detailed stats
            val detail = viewModel.detailState.value
            assertFalse(detail.isLoading)
            val byId = detail.manga.associateBy { it.id }
            assertEquals(5, byId[1L]?.readChapters)
            assertEquals(1_200_000L, byId[1L]?.readDuration)
            assertEquals(2024, byId[1L]?.startYear)

            assertEquals(8, byId[2L]?.readChapters)
            assertEquals(2_400_000L, byId[2L]?.readDuration)
            assertNull(byId[2L]?.startYear)

            assertEquals(0, byId[3L]?.readChapters)
            assertNull(byId[3L]?.startYear)
        }

    private fun <T : Any> preference(value: T): Preference<T> = mockk {
        every { get() } returns value
    }
}
