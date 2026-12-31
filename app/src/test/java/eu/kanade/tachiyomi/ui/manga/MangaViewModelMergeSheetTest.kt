package eu.kanade.tachiyomi.ui.manga

import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.merged.InvalidHttpSource
import eu.kanade.tachiyomi.source.online.merged.comix.Comix
import eu.kanade.tachiyomi.source.online.merged.kagane.Kagane
import eu.kanade.tachiyomi.source.online.merged.komga.Komga
import eu.kanade.tachiyomi.source.online.merged.suwayomi.Suwayomi
import eu.kanade.tachiyomi.source.online.merged.weebcentral.WeebCentral
import eu.kanade.tachiyomi.ui.main.AppSnackbarManager
import eu.kanade.tachiyomi.util.chapter.ChapterItemFilter
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.constants.Constants
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaAggregateRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSheetSearchResult
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.chapters.ChapterUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import org.nekomanga.usecases.preferences.GetDateFormatUseCase
import org.nekomanga.usecases.tracking.TrackUseCases
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class MangaViewModelMergeSheetTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val mangaFlow = MutableStateFlow<Manga?>(null)
    private val mergedListFlow = MutableStateFlow<List<MergeMangaImpl>>(emptyList())

    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val mergeMangaRepository: MergeMangaRepository = mockk(relaxed = true)
    private val chapterRepository: ChapterRepository = mockk(relaxed = true)
    private val sourceManager: SourceManager = mockk(relaxed = true)
    private val komga: Komga = mockk()
    private val suwayomi: Suwayomi = mockk()
    private val weebCentral: WeebCentral = mockk()
    private val comix: Comix = mockk()
    private val kagane: Kagane = mockk()
    private val invalidMergeSource: InvalidHttpSource = mockk()

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher

        coEvery { mangaRepository.getMangaById(MANGA_ID) } answers { mangaFlow.value }
        every { mangaRepository.observeMangaById(MANGA_ID) } returns mangaFlow
        every { mergeMangaRepository.observeMergeMangaList(MANGA_ID) } returns mergedListFlow
        coEvery { mergeMangaRepository.getMergeMangaList(MANGA_ID) } answers
            {
                mergedListFlow.value
            }

        every { sourceManager.komga } returns komga
        every { sourceManager.suwayomi } returns suwayomi
        every { sourceManager.weebCentral } returns weebCentral
        every { sourceManager.comix } returns comix
        every { sourceManager.kagane } returns kagane
        every { sourceManager.invalidMergeSource } returns invalidMergeSource

        every { komga.isConfigured() } returns true
        every { komga.hostUrl() } returns "https://komga.local"
        every { suwayomi.isConfigured() } returns false
        every { suwayomi.hostUrl() } returns ""

        val trackManager: TrackManager = mockk(relaxed = true)
        every { trackManager.services } returns hashMapOf()

        Injekt.addSingleton(mockk<PreferencesHelper>(relaxed = true))
        Injekt.addSingleton(mockk<GetDateFormatUseCase>(relaxed = true))
        Injekt.addSingleton(MangaDexPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(LibraryPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(SecurityPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(MangaDetailsPreferences(InMemoryPreferenceStore()))
        Injekt.addSingleton(mockk<CoverCache>(relaxed = true))
        Injekt.addSingleton(mangaRepository)
        Injekt.addSingleton(mockk<MangaAggregateRepository>(relaxed = true))
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(mockk<ArtworkRepository>(relaxed = true))
        Injekt.addSingleton(chapterRepository)
        Injekt.addSingleton(mockk<HistoryRepository>(relaxed = true))
        Injekt.addSingleton(mockk<TrackRepository>(relaxed = true))
        Injekt.addSingleton(mockk<DownloadManager>(relaxed = true))
        Injekt.addSingleton(AppSnackbarManager())
        Injekt.addSingleton(mockk<ChapterItemFilter>(relaxed = true))
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(mockk<MangaDexLoginHelper>(relaxed = true))
        Injekt.addSingleton(mockk<StatusHandler>(relaxed = true))
        Injekt.addSingleton(trackManager)
        Injekt.addSingleton(mockk<MangaUpdateCoordinator>(relaxed = true))
        Injekt.addSingleton(mockk<StorageManager>(relaxed = true))
        Injekt.addSingleton(mockk<ChapterUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<TrackUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<CategoryUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<MangaUseCases>(relaxed = true))
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given unmerged manga with userTitle originalTitle and altTitles when page opens then mergeSheetUiState maps titles and configured sources`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val manga =
                createManga(
                    title = "Original Dex Title",
                    userTitle = "Custom User Title",
                    altTitles = listOf("Alt One", "   ", "Alt Two"),
                )

            // When
            val viewModel = openPage(manga)
            val sheetState = viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState

            // Then
            assertFalse(sheetState.isMerged)
            assertEquals("Custom User Title", sheetState.title)
            assertEquals(listOf("Original Dex Title", "Alt One", "Alt Two"), sheetState.altTitles)
            assertTrue(sheetState.mergedItems.isEmpty())
            assertEquals(MergeSheetSearchResult.Initial, sheetState.searchResults)

            val byType = sheetState.availableSources.associateBy { it.mergeType }
            assertFalse(byType.containsKey(MergeType.Invalid))
            assertFalse(byType.containsKey(MergeType.Suwayomi))
            assertTrue(byType.containsKey(MergeType.Komga))
            assertEquals("https://komga.local", byType.getValue(MergeType.Komga).homeUrl)
            assertEquals(
                MergeType.WeebCentral.baseUrl,
                byType.getValue(MergeType.WeebCentral).homeUrl,
            )
            assertTrue(sheetState.availableSources.all { it.isAvailable })
        }

    @Test
    fun `given merged manga with WeebCentral and Komga when merge list updates then mergeSheetUiState resolves webUrls and updates multiMerge availability`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { weebCentral.getMangaUrl("/series/wc-1") } returns
                "https://weebcentral.com/series/wc-1"
            every { komga.getMangaUrl("/series/k-1") } returns "https://komga.local/series/k-1"
            val viewModel = openPage(createManga())

            // When
            mergedListFlow.value =
                listOf(
                    MergeMangaImpl(
                        id = 101L,
                        mangaId = MANGA_ID,
                        coverUrl = "https://img.example.org/wc.jpg",
                        url = "/series/wc-1",
                        title = "WC Entry",
                        mergeType = MergeType.WeebCentral,
                    ),
                    MergeMangaImpl(
                        id = 102L,
                        mangaId = MANGA_ID,
                        coverUrl = "https://komga.local/series/k-1/thumbnail",
                        url = "/series/k-1",
                        title = "Komga Entry",
                        mergeType = MergeType.Komga,
                    ),
                )
            advanceUntilIdle()
            val sheetState = viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState

            // Then
            assertTrue(sheetState.isMerged)
            assertEquals(2, sheetState.mergedItems.size)
            assertEquals("https://weebcentral.com/series/wc-1", sheetState.mergedItems[0].webUrl)
            assertEquals("https://komga.local/series/k-1", sheetState.mergedItems[1].webUrl)

            val byType = sheetState.availableSources.associateBy { it.mergeType }
            assertFalse(byType.getValue(MergeType.WeebCentral).isAvailable)
            assertTrue(byType.getValue(MergeType.Komga).isAvailable)
            assertTrue(byType.getValue(MergeType.Kagane).isAvailable)
            assertTrue(byType.getValue(MergeType.Comix).isAvailable)
        }

    @Test
    fun `given all single-merge sources merged and Komga and Suwayomi unconfigured when page opens then all single-merge sources in mergeSheetUiState are unavailable`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { komga.isConfigured() } returns false
            every { suwayomi.isConfigured() } returns false
            val singleMergeTypes =
                MergeType.entries.filter { it != MergeType.Invalid && !it.multiMerge }
            mergedListFlow.value = singleMergeTypes.mapIndexed { index, type ->
                MergeMangaImpl(
                    id = index.toLong() + 1L,
                    mangaId = MANGA_ID,
                    url = "",
                    title = "Merged ${type.name}",
                    mergeType = type,
                )
            }

            // When
            val viewModel = openPage(createManga())
            val sheetState = viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState

            // Then
            assertTrue(sheetState.isMerged)
            val singleMergeSources =
                sheetState.availableSources.filterNot { it.mergeType.multiMerge }
            assertEquals(6, singleMergeSources.size)
            assertTrue(singleMergeSources.none { it.isAvailable })
            assertFalse(sheetState.availableSources.any { it.mergeType == MergeType.Komga })
            assertFalse(sheetState.availableSources.any { it.mergeType == MergeType.Suwayomi })
        }

    @Test
    fun `given remote search candidates and one already-merged url when searchMergedManga runs then Loading transitions to Success excluding existing url with resolved webUrls`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { kagane.getMangaUrl("/series/existing") } returns
                "https://kagane.org/series/existing"
            every { kagane.getMangaUrl("/series/new-hit") } returns
                "https://kagane.org/series/new-hit"
            mergedListFlow.value =
                listOf(
                    MergeMangaImpl(
                        id = 1L,
                        mangaId = MANGA_ID,
                        url = "/series/existing",
                        title = "Already Merged Kagane",
                        mergeType = MergeType.Kagane,
                    ),
                )
            val deferredResults = CompletableDeferred<List<SManga>>()
            coEvery { kagane.searchManga("Berserk") } coAnswers { deferredResults.await() }

            val viewModel = openPage(createManga())

            // When: start search before deferred completes
            viewModel.searchMergedManga("Berserk", MergeType.Kagane)
            runCurrent()

            // Then: intermediate Loading state is emitted
            assertEquals(
                MergeSheetSearchResult.Loading,
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults,
            )

            // When: search finishes with one existing URL and one new URL
            deferredResults.complete(
                listOf(
                    createSManga(url = "/series/existing", title = "Already Merged Kagane"),
                    createSManga(
                        url = "/series/new-hit",
                        title = "New Kagane Match",
                        coverUrl = "https://kagane.org/cover.jpg",
                        langFlag = "en",
                    ),
                ),
            )
            advanceUntilIdle()

            // Then: already-merged URL is filtered out and remaining item resolves webUrl
            val finalSearch =
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults
            assertEquals(
                MergeSheetSearchResult.Success(
                    listOf(
                        MergeSearchItemUiModel(
                            title = "New Kagane Match",
                            coverUrl = "https://kagane.org/cover.jpg",
                            url = "/series/new-hit",
                            webUrl = "https://kagane.org/series/new-hit",
                            mergeType = MergeType.Kagane,
                            language = "en",
                        ),
                    ),
                ),
                finalSearch,
            )
        }

    @Test
    fun `given remote search returns only already-merged urls when searchMergedManga runs then searchResults transitions to NoResult`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { komga.getMangaUrl("/series/1") } returns "https://komga.local/series/1"
            mergedListFlow.value =
                listOf(
                    MergeMangaImpl(
                        id = 1L,
                        mangaId = MANGA_ID,
                        url = "/series/1",
                        title = "Existing Komga",
                        mergeType = MergeType.Komga,
                    ),
                )
            coEvery { komga.searchManga("Query") } returns
                listOf(createSManga(url = "/series/1", title = "Existing Komga"))
            val viewModel = openPage(createManga())

            // When
            viewModel.searchMergedManga("Query", MergeType.Komga)
            advanceUntilIdle()

            // Then
            assertEquals(
                MergeSheetSearchResult.NoResult,
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults,
            )
        }

    @Test
    fun `given source throws exception when searchMergedManga runs then searchResults transitions to Error`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            coEvery { weebCentral.searchManga("Query") } throws IllegalStateException("HTTP 503")
            val viewModel = openPage(createManga())

            // When
            viewModel.searchMergedManga("Query", MergeType.WeebCentral)
            advanceUntilIdle()

            // Then
            assertEquals(
                MergeSheetSearchResult.Error("HTTP 503"),
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults,
            )
        }

    @Test
    fun `given completed search when clearMergeSearch is called then searchResults resets to Initial`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            coEvery { weebCentral.searchManga("Empty") } returns emptyList()
            val viewModel = openPage(createManga())
            viewModel.searchMergedManga("Empty", MergeType.WeebCentral)
            advanceUntilIdle()
            assertEquals(
                MergeSheetSearchResult.NoResult,
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults,
            )

            // When
            viewModel.clearMergeSearch()
            advanceUntilIdle()

            // Then
            assertEquals(
                MergeSheetSearchResult.Initial,
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults,
            )
        }

    @Test
    fun `given selected MergeSearchItemUiModel when addMergedManga is called then searchResults resets to Initial and MergeMangaImpl is inserted`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            coEvery { weebCentral.searchManga("Empty") } returns emptyList()
            val viewModel = openPage(createManga())
            viewModel.searchMergedManga("Empty", MergeType.WeebCentral)
            advanceUntilIdle()

            val selected =
                MergeSearchItemUiModel(
                    title = "Selected WeebCentral",
                    coverUrl = "https://weebcentral.com/cover.jpg",
                    url = "/series/wc-99",
                    webUrl = "https://weebcentral.com/series/wc-99",
                    mergeType = MergeType.WeebCentral,
                    language = "en",
                )

            // When
            viewModel.addMergedManga(selected)
            advanceUntilIdle()

            // Then
            assertEquals(
                MergeSheetSearchResult.Initial,
                viewModel.mangaDetailScreenState.value.merge.mergeSheetUiState.searchResults,
            )
            coVerify(exactly = 1) {
                mergeMangaRepository.insertMergeManga(
                    MergeMangaImpl(
                        mangaId = MANGA_ID,
                        coverUrl = "https://weebcentral.com/cover.jpg",
                        url = "/series/wc-99",
                        title = "Selected WeebCentral",
                        mergeType = MergeType.WeebCentral,
                    ),
                )
            }
        }

    @Test
    fun `given existing MergedItemUiModel when removeMergedManga is called then matching MergeMangaImpl is deleted`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            every { comix.getMangaUrl("/99-comix") } returns "https://comix.to/title/99-comix"
            val storedEntry =
                MergeMangaImpl(
                    id = 77L,
                    mangaId = MANGA_ID,
                    coverUrl = "https://comix.to/cover.jpg",
                    url = "/99-comix",
                    title = "Comix Title",
                    mergeType = MergeType.Comix,
                )
            mergedListFlow.value = listOf(storedEntry)
            coEvery { chapterRepository.getChaptersForManga(MANGA_ID) } returns emptyList()
            val viewModel = openPage(createManga())

            val itemToRemove =
                MergedItemUiModel(
                    id = 77L,
                    mangaId = MANGA_ID,
                    title = "Comix Title",
                    sourceName = MergeType.Comix.name,
                    coverUrl = "https://comix.to/cover.jpg",
                    url = "/99-comix",
                    webUrl = "https://comix.to/title/99-comix",
                    mergeType = MergeType.Comix,
                )

            // When
            viewModel.removeMergedManga(itemToRemove)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { mergeMangaRepository.deleteMergeManga(storedEntry) }
        }

    private fun TestScope.openPage(manga: Manga): MangaViewModel {
        mangaFlow.value = manga
        return MangaViewModel(MANGA_ID).also { advanceUntilIdle() }
    }

    private fun createManga(
        title: String = "Default Title",
        userTitle: String? = null,
        altTitles: List<String> = emptyList(),
    ): Manga =
        Manga.create("/title/$MANGA_UUID", title).apply {
            id = MANGA_ID
            initialized = true
            user_title = userTitle
            alt_titles =
                altTitles.takeIf { it.isNotEmpty() }?.joinToString(Constants.ALT_TITLES_SEPARATOR)
        }

    private fun createSManga(
        url: String,
        title: String,
        coverUrl: String? = null,
        langFlag: String? = null,
    ): SManga =
        SManga.create().apply {
            this.url = url
            this.title = title
            this.thumbnail_url = coverUrl
            this.lang_flag = langFlag
        }

    private companion object {
        const val MANGA_ID = 42L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
    }
}
