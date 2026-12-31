package eu.kanade.tachiyomi.ui.manga.controller

import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.SourceMergeManga
import eu.kanade.tachiyomi.ui.manga.MergeConstants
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSheetSearchResult
import org.nekomanga.presentation.components.sheets.MergeSourceUiModel
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.manga.AddMergedManga
import org.nekomanga.usecases.manga.GetAvailableMergeSourcesUseCase
import org.nekomanga.usecases.manga.MergeMangaUseCases
import org.nekomanga.usecases.manga.RemoveMergedManga
import org.nekomanga.usecases.manga.SearchMergedManga

class MangaMergeControllerTest {

    @JvmField @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val mangaFlow = MutableStateFlow(MangaItem(id = MANGA_ID))
    private val mergedFlow =
        MutableStateFlow<MergeConstants.IsMergedManga>(MergeConstants.IsMergedManga.No)

    private val getAvailableMergeSources: GetAvailableMergeSourcesUseCase = mockk()
    private val searchMergedManga: SearchMergedManga = mockk()
    private val addMergedManga: AddMergedManga = mockk(relaxed = true)
    private val removeMergedManga: RemoveMergedManga = mockk()

    private val mergeMangaUseCases: MergeMangaUseCases = mockk()
    private val refreshCalls = mutableListOf<Pair<Boolean, Boolean>>()
    private val controllerScopes = mutableListOf<CoroutineScope>()

    @BeforeEach
    fun setUp() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns mainDispatcherExtension.testDispatcher
        every { Dispatchers.Default } returns mainDispatcherExtension.testDispatcher

        every { getAvailableMergeSources.getConfiguredMergeTypes() } returns listOf(MergeType.Komga)
        every { getAvailableMergeSources.invoke(any(), any()) } answers
            {
                val valid = firstArg<List<MergeType>>()
                val currentlyMerged = secondArg<Set<Int>>()
                valid
                    .filterNot { it.id in currentlyMerged }
                    .map {
                        MergeSourceUiModel(mergeType = it)
                    }
            }
        every { getAvailableMergeSources.mapMergedItems(any()) } answers
            {
                firstArg<List<MergeMangaImpl>>().map {
                    MergedItemUiModel(
                        id = it.id,
                        title = it.title,
                        url = it.url,
                        webUrl = "https://komga.local${it.url}",
                        coverUrl = it.coverUrl,
                        mergeType = it.mergeType,
                    )
                }
            }
        every { getAvailableMergeSources.mapSearchResults(any()) } answers
            {
                firstArg<List<SourceMergeManga>>().map {
                    MergeSearchItemUiModel(
                        title = it.title,
                        url = it.url,
                        webUrl = "https://komga.local${it.url}",
                        coverUrl = it.coverUrl,
                        mergeType = it.mergeType,
                        language = it.language,
                    )
                }
            }

        every { mergeMangaUseCases.getAvailableMergeSources } returns getAvailableMergeSources
        every { mergeMangaUseCases.searchMergedManga } returns searchMergedManga
        every { mergeMangaUseCases.addMergedManga } returns addMergedManga
        every { mergeMangaUseCases.removeMergedManga } returns removeMergedManga
    }

    @AfterEach
    fun tearDown() {
        controllerScopes.forEach { it.cancel() }
        controllerScopes.clear()
        refreshCalls.clear()
        unmockkAll()
    }

    private fun createController(initialManga: MangaItem? = null): MangaMergeControllerImpl {
        val scope = CoroutineScope(SupervisorJob() + mainDispatcherExtension.testDispatcher)
        controllerScopes += scope
        return MangaMergeControllerImpl(
            mangaId = MANGA_ID,
            scope = scope,
            mangaFlow = mangaFlow,
            mergedFlow = mergedFlow,
            initialManga = initialManga,
            onRefresh = { isMerging, isUnmerging -> refreshCalls += (isMerging to isUnmerging) },
            mergeMangaUseCases = mergeMangaUseCases,
        )
    }

    @Test
    fun `given uninitialized then initialized manga when state updates then mergeSheetUiState reflects titles and merged items`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val initialManga =
                MangaItem(
                    id = MANGA_ID,
                    title = "Initial Title",
                    userTitle = "Custom Title",
                    altTitles = listOf("Alt 1", " "),
                    initialized = false,
                )
            mangaFlow.value = initialManga
            val controller = createController(initialManga)
            advanceUntilIdle()

            // When (uninitialized manga uses title only, not userTitle or altTitles)
            val uninitializedSheet = controller.state.value.mergeSheetUiState
            uninitializedSheet.title shouldBe "Initial Title"
            uninitializedSheet.altTitles shouldContainExactly listOf("Initial Title")
            uninitializedSheet.isMerged shouldBe false
            controller.state.value.validMergeTypes shouldContainExactly listOf(MergeType.Komga)

            // When (initialized + merged)
            val mergedManga =
                MergeMangaImpl(
                    id = 10L,
                    mangaId = MANGA_ID,
                    coverUrl = "https://komga.local/cover.jpg",
                    url = "/series/1",
                    title = "Komga Series",
                    mergeType = MergeType.Komga,
                )
            mangaFlow.value = initialManga.copy(initialized = true)
            mergedFlow.value = MergeConstants.IsMergedManga.Yes(listOf(mergedManga))
            advanceUntilIdle()

            // Then
            val initializedSheet = controller.state.value.mergeSheetUiState
            initializedSheet.isMerged shouldBe true
            initializedSheet.title shouldBe "Custom Title"
            initializedSheet.altTitles shouldContainExactly listOf("Initial Title", "Alt 1")
            initializedSheet.mergedItems shouldHaveSize 1
            initializedSheet.mergedItems.first().url shouldBe "/series/1"
            initializedSheet.availableSources.shouldBeEmpty()
        }

    @Test
    fun `given overlapping searches when searchMergedManga is called then stale search is cancelled and only latest result emits`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val existingMerged =
                MergeMangaImpl(
                    id = 10L,
                    mangaId = MANGA_ID,
                    coverUrl = "",
                    url = "/series/existing",
                    title = "Existing",
                    mergeType = MergeType.Komga,
                )
            mergedFlow.value = MergeConstants.IsMergedManga.Yes(listOf(existingMerged))
            val controller = createController()
            advanceUntilIdle()

            val firstSearchGate = CompletableDeferred<Unit>()
            val secondSearchGate = CompletableDeferred<Unit>()
            coEvery {
                searchMergedManga.execute("first", MergeType.Komga, listOf("/series/existing"))
            } coAnswers
                {
                    firstSearchGate.await()
                    Ok(
                        listOf(
                            SourceMergeManga(
                                coverUrl = "",
                                url = "/series/stale",
                                title = "Stale Result",
                                mergeType = MergeType.Komga,
                            ),
                        ),
                    )
                }
            coEvery {
                searchMergedManga.execute("second", MergeType.Komga, listOf("/series/existing"))
            } coAnswers
                {
                    secondSearchGate.await()
                    Ok(
                        listOf(
                            SourceMergeManga(
                                coverUrl = "",
                                url = "/series/fresh",
                                title = "Fresh Result",
                                mergeType = MergeType.Komga,
                            ),
                        ),
                    )
                }

            // When
            controller.searchMergedManga("first", MergeType.Komga)
            runCurrent()
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.Loading

            controller.searchMergedManga("second", MergeType.Komga)
            runCurrent()
            firstSearchGate.complete(Unit)
            runCurrent()
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.Loading

            secondSearchGate.complete(Unit)
            advanceUntilIdle()

            // Then
            val result =
                controller.state.value.mergeSheetUiState.searchResults
                    as MergeSheetSearchResult.Success
            result.items shouldHaveSize 1
            result.items.first().title shouldBe "Fresh Result"
        }

    @Test
    fun `given empty or failing search when searchMergedManga completes then NoResult or Error is emitted`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()
            coEvery { searchMergedManga.execute("empty", MergeType.Komga, emptyList()) } returns
                Ok(emptyList())
            coEvery { searchMergedManga.execute("boom", MergeType.Komga, emptyList()) } returns
                Err("Network error")

            // When
            controller.searchMergedManga("empty", MergeType.Komga)
            advanceUntilIdle()

            // Then
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.NoResult

            // When
            controller.searchMergedManga("boom", MergeType.Komga)
            advanceUntilIdle()

            // Then
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.Error("Network error")
        }

    @Test
    fun `given active search when clearMergeSearch is called then job is cancelled and state resets to Initial`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()
            val searchGate = CompletableDeferred<Unit>()
            coEvery { searchMergedManga.execute("query", MergeType.Komga, emptyList()) } coAnswers
                {
                    searchGate.await()
                    Ok(
                        listOf(
                            SourceMergeManga(
                                coverUrl = "",
                                url = "/series/1",
                                title = "Should Not Emit",
                                mergeType = MergeType.Komga,
                            ),
                        ),
                    )
                }

            controller.searchMergedManga("query", MergeType.Komga)
            runCurrent()
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.Loading

            // When
            controller.clearMergeSearch()
            searchGate.complete(Unit)
            advanceUntilIdle()

            // Then
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.Initial
        }

    @Test
    fun `given searchItem when addMergedManga is called then search clears, use case executes, and onRefresh is invoked`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()
            coEvery { searchMergedManga.execute("query", MergeType.Komga, emptyList()) } returns
                Ok(
                    listOf(
                        SourceMergeManga(
                            coverUrl = "cover",
                            url = "/series/1",
                            title = "Item",
                            mergeType = MergeType.Komga,
                        ),
                    ),
                )
            controller.searchMergedManga("query", MergeType.Komga)
            advanceUntilIdle()

            val searchItem =
                MergeSearchItemUiModel(
                    title = "Item",
                    url = "/series/1",
                    webUrl = "https://komga.local/series/1",
                    coverUrl = "cover",
                    mergeType = MergeType.Komga,
                    language = "en",
                )

            // When
            controller.addMergedManga(searchItem)
            advanceUntilIdle()

            // Then
            controller.state.value.mergeSheetUiState.searchResults shouldBe
                MergeSheetSearchResult.Initial
            coVerify(exactly = 1) {
                addMergedManga.execute(
                    MANGA_ID,
                    SourceMergeManga(
                        coverUrl = "cover",
                        url = "/series/1",
                        title = "Item",
                        mergeType = MergeType.Komga,
                        language = "en",
                    ),
                )
            }
            refreshCalls shouldContainExactly listOf(true to false)
        }

    @Test
    fun `given merged item when removeMergedManga returns false then onRefresh unmerging is invoked`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val existingMerged =
                MergeMangaImpl(
                    id = 42L,
                    mangaId = MANGA_ID,
                    coverUrl = "cover",
                    url = "/series/42",
                    title = "Komga 42",
                    mergeType = MergeType.Komga,
                )
            mergedFlow.value = MergeConstants.IsMergedManga.Yes(listOf(existingMerged))
            val controller = createController()
            advanceUntilIdle()

            coEvery { removeMergedManga.execute(MANGA_ID, existingMerged) } returns false
            val uiItem =
                MergedItemUiModel(
                    id = 42L,
                    title = "Komga 42",
                    url = "/series/42",
                    webUrl = "https://komga.local/series/42",
                    coverUrl = "cover",
                    mergeType = MergeType.Komga,
                )

            // When
            controller.removeMergedManga(uiItem)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { removeMergedManga.execute(MANGA_ID, existingMerged) }
            refreshCalls shouldContainExactly listOf(false to true)
        }

    @Test
    fun `given merged item when removeMergedManga returns true then onRefresh is not invoked`() =
        runTest(mainDispatcherExtension.testDispatcher) {
            // Given
            val controller = createController()
            advanceUntilIdle()
            coEvery { removeMergedManga.execute(MANGA_ID, any()) } returns true
            val uiItem =
                MergedItemUiModel(
                    id = null,
                    title = "Fallback",
                    url = "/series/99",
                    webUrl = "https://komga.local/series/99",
                    coverUrl = "",
                    mergeType = MergeType.Komga,
                )

            // When
            controller.removeMergedManga(uiItem)
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { removeMergedManga.execute(MANGA_ID, any()) }
            refreshCalls.shouldBeEmpty()
        }

    companion object {
        private const val MANGA_ID = 1L
    }
}
