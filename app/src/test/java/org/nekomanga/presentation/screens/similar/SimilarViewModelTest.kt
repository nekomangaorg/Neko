package org.nekomanga.presentation.screens.similar

import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.maps.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.nekomanga.R
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.repository.SimilarMangaRepository
import org.nekomanga.domain.details.MangaDetailsPreferences
import org.nekomanga.domain.library.LibraryDisplayMode
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.manga.Artwork
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.similar.SimilarMangaGroup
import org.nekomanga.domain.similar.SimilarMangaGroupType
import org.nekomanga.presentation.screens.browse.LibraryEntryVisibility
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import org.nekomanga.usecases.category.CategoryUseCases
import org.nekomanga.usecases.manga.MangaUseCases
import tachiyomi.core.preference.Preference
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class SimilarViewModelTest {

    @RegisterExtension val mainDispatcherExtension = MainDispatcherExtension()

    private val testDispatcher
        get() = mainDispatcherExtension.testDispatcher

    private lateinit var mockSimilarMangaRepository: SimilarMangaRepository
    private lateinit var mockPreferences: PreferencesHelper
    private lateinit var mockLibraryPreferences: LibraryPreferences
    private lateinit var mockMangaDetailsPreferences: MangaDetailsPreferences
    private lateinit var mockSecurityPreferences: SecurityPreferences
    private lateinit var mockMangaRepository: MangaRepository
    private lateinit var mockCategoryRepository: CategoryRepository
    private lateinit var mockMangaUseCases: MangaUseCases

    private val libraryIds = mutableSetOf<Long>()

    private fun <T> mockPreference(defaultValue: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns defaultValue
        every { pref.changes() } returns flowOf(defaultValue)
        return pref
    }

    private fun displayManga(id: Long, title: String): DisplayManga {
        return DisplayManga(
            mangaId = id,
            inLibrary = false,
            currentArtwork = Artwork(mangaId = id),
            url = "/manga/$id",
            originalTitle = title,
            userTitle = "",
        )
    }

    /** The manga has one related title. */
    private fun answerWithRelated(title: DisplayManga) {
        coEvery { mockSimilarMangaRepository.fetchSimilar("manga-uuid-123", false) } returns
            listOf(SimilarMangaGroup(SimilarMangaGroupType.Related, listOf(title)))
    }

    /** A read of titles gets their data at its start, and then waits for [answer]. */
    private fun answerLibraryReads(
        answer: CompletableDeferred<Unit> = CompletableDeferred(Unit),
    ) {
        coEvery { mockMangaRepository.getMangaByIds(any()) } coAnswers
            {
                val rows =
                    firstArg<List<Long>>().map { mangaId ->
                        Manga.create("/manga/$mangaId", "Title $mangaId").apply {
                            id = mangaId
                            favorite = mangaId in libraryIds
                            thumbnail_url = "new cover"
                        }
                    }
                answer.await()
                rows
            }
    }

    private val SimilarViewModel.relatedTitle: DisplayManga?
        get() = similarScreenState.value.filteredDisplayManga[R.string.related_type]?.single()

    @BeforeEach
    fun setup() {
        mockkStatic(Dispatchers::class)
        every { Dispatchers.IO } returns testDispatcher

        mockSimilarMangaRepository = mockk()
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

        coEvery { mockCategoryRepository.getCategories() } returns emptyList()

        val categoryUseCases =
            CategoryUseCases(
                mangaRepository = mockMangaRepository,
                categoryRepository = mockCategoryRepository,
                libraryPreferences = mockLibraryPreferences,
            )

        Injekt.addSingleton(mockSimilarMangaRepository)
        Injekt.addSingleton(mockPreferences)
        Injekt.addSingleton(mockLibraryPreferences)
        Injekt.addSingleton(mockMangaDetailsPreferences)
        Injekt.addSingleton(mockSecurityPreferences)
        Injekt.addSingleton(mockMangaRepository)
        Injekt.addSingleton(categoryUseCases)
        Injekt.addSingleton(mockMangaUseCases)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
        unmockkStatic(Dispatchers::class)
    }

    @Test
    fun `given all 6 SimilarMangaGroupType values when initialized then maps each group to its exact string resource ID`() =
        runTest {
            // Given
            val uuid = "manga-uuid-123"
            val groups =
                listOf(
                    SimilarMangaGroup(
                        type = SimilarMangaGroupType.Related,
                        manga = listOf(displayManga(1L, "Related")),
                    ),
                    SimilarMangaGroup(
                        type = SimilarMangaGroupType.Recommended,
                        manga = listOf(displayManga(2L, "Recommended")),
                    ),
                    SimilarMangaGroup(
                        type = SimilarMangaGroupType.Similar,
                        manga = listOf(displayManga(3L, "Similar")),
                    ),
                    SimilarMangaGroup(
                        type = SimilarMangaGroupType.MangaUpdates,
                        manga = listOf(displayManga(4L, "MangaUpdates")),
                    ),
                    SimilarMangaGroup(
                        type = SimilarMangaGroupType.Anilist,
                        manga = listOf(displayManga(5L, "Anilist")),
                    ),
                    SimilarMangaGroup(
                        type = SimilarMangaGroupType.MyAnimeList,
                        manga = listOf(displayManga(6L, "MyAnimeList")),
                    ),
                )
            coEvery { mockSimilarMangaRepository.fetchSimilar(uuid, false) } returns groups

            // When
            val viewModel = SimilarViewModel(uuid)
            advanceUntilIdle()

            // Then
            val allDisplayManga = viewModel.similarScreenState.value.allDisplayManga
            allDisplayManga.keys shouldContainExactlyInAnyOrder
                listOf(
                    R.string.related_type,
                    R.string.recommended_type,
                    R.string.similar_type,
                    R.string.manga_updates,
                    R.string.anilist,
                    R.string.myanimelist,
                )
            assertEquals(1L, allDisplayManga[R.string.related_type]?.single()?.mangaId)
            assertEquals(2L, allDisplayManga[R.string.recommended_type]?.single()?.mangaId)
            assertEquals(3L, allDisplayManga[R.string.similar_type]?.single()?.mangaId)
            assertEquals(4L, allDisplayManga[R.string.manga_updates]?.single()?.mangaId)
            assertEquals(5L, allDisplayManga[R.string.anilist]?.single()?.mangaId)
            assertEquals(6L, allDisplayManga[R.string.myanimelist]?.single()?.mangaId)
            assertFalse(viewModel.similarScreenState.value.isRefreshing)
        }

    @Test
    fun `given empty mangaUUID when initialized then skips fetchSimilar`() = runTest {
        // Given / When
        val viewModel = SimilarViewModel("")
        advanceUntilIdle()

        // Then
        coVerify(exactly = 0) { mockSimilarMangaRepository.fetchSimilar(any(), any()) }
        viewModel.similarScreenState.value.allDisplayManga.shouldBeEmpty()
        assertFalse(viewModel.similarScreenState.value.isRefreshing)
    }

    @Test
    fun `given all titles are in the library when library titles are hidden then has no group`() =
        runTest {
            // Given
            answerWithRelated(displayManga(1L, "Related").copy(inLibrary = true))
            every { mockPreferences.browseDisplayMode() } returns
                mockPreference(LibraryEntryVisibility.SHOW_NOT_IN_LIBRARY)

            // When
            val viewModel = SimilarViewModel("manga-uuid-123")
            advanceUntilIdle()

            // Then
            viewModel.similarScreenState.value.filteredDisplayManga.shouldBeEmpty()
        }

    @Test
    fun `given a title changed on its own screen when the user returns then shows the changes`() =
        runTest {
            // Given
            answerWithRelated(displayManga(1L, "Related"))
            val viewModel = SimilarViewModel("manga-uuid-123")
            advanceUntilIdle()
            libraryIds += 1L
            answerLibraryReads()

            // When
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            // Then
            viewModel.relatedTitle?.inLibrary shouldBe true
            viewModel.relatedTitle?.currentArtwork?.originalCover shouldBe "new cover"
        }

    @Test
    fun `given a title is in two groups when the user returns then one query reads both groups`() =
        runTest {
            // Given
            val sequel = displayManga(1L, "Title").copy(displayText = "Sequel")
            val match = displayManga(1L, "Title").copy(displayText = "90.00% match")
            coEvery { mockSimilarMangaRepository.fetchSimilar("manga-uuid-123", false) } returns
                listOf(
                    SimilarMangaGroup(SimilarMangaGroupType.Related, listOf(sequel)),
                    SimilarMangaGroup(SimilarMangaGroupType.Similar, listOf(match)),
                )
            val viewModel = SimilarViewModel("manga-uuid-123")
            advanceUntilIdle()
            libraryIds += 1L
            answerLibraryReads()

            // When
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            // Then
            coVerify(exactly = 1) { mockMangaRepository.getMangaByIds(any()) }
            val titles = viewModel.similarScreenState.value.filteredDisplayManga.values.flatten()
            titles.map { it.inLibrary to it.displayText } shouldBe
                listOf(true to "Sequel", true to "90.00% match")
        }

    @Test
    fun `given the titles are still loading when the screen opens then does not read the library`() =
        runTest {
            // Given
            coEvery { mockSimilarMangaRepository.fetchSimilar("manga-uuid-123", false) } coAnswers
                {
                    awaitCancellation()
                }
            answerLibraryReads()
            val viewModel = SimilarViewModel("manga-uuid-123")
            advanceUntilIdle()

            // When
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            // Then
            coVerify(exactly = 0) { mockMangaRepository.getMangaByIds(any()) }
        }

    @Test
    fun `given titles are read from the library when the user adds one then shows it as added`() =
        runTest {
            // Given
            answerWithRelated(displayManga(1L, "Related"))
            coEvery { mockMangaUseCases.toggleMangaFavorite(1L, any(), any()) } answers
                {
                    libraryIds += 1L
                    true
                }
            val viewModel = SimilarViewModel("manga-uuid-123")
            advanceUntilIdle()
            val libraryRead = CompletableDeferred<Unit>()
            answerLibraryReads(libraryRead)
            viewModel.updateMangaForChanges()
            advanceUntilIdle()

            // When
            viewModel.toggleFavorite(1L, emptyList())
            advanceUntilIdle()
            libraryRead.complete(Unit)
            advanceUntilIdle()

            // Then
            viewModel.relatedTitle?.inLibrary shouldBe true
            viewModel.relatedTitle?.currentArtwork?.originalCover shouldBe "new cover"
        }
}
