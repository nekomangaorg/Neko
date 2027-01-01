package org.nekomanga.presentation.screens.deepLink

import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.MangaListPage
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(MainDispatcherExtension::class, InjektResetExtension::class)
class DeepLinkViewModelTest {

    private lateinit var mockMangaMappings: MangaMappings
    private lateinit var mockSourceManager: SourceManager
    private lateinit var mockMangaDex: MangaDex
    private lateinit var mockMangaRepository: MangaRepository

    private lateinit var viewModel: DeepLinkViewModel

    @BeforeEach
    fun setup() {
        mockMangaMappings = mockk()
        mockSourceManager = mockk()
        mockMangaDex = mockk()
        mockMangaRepository = mockk()

        every { mockSourceManager.mangaDex } returns mockMangaDex

        Injekt.addSingleton(mockMangaMappings)
        Injekt.addSingleton(mockSourceManager)
        Injekt.addSingleton(mockMangaRepository)

        viewModel = DeepLinkViewModel()
    }

    @Test
    fun `given anilist host and no mapping found when handling deep link then state is Error`() =
        runTest {
            // Arrange
            val host = "anilist.co"
            val path = "manga"
            val id = "12345"

            every { mockMangaMappings.getMangadexUUID(id, "al") } returns null

            // Act
            viewModel.handleDeepLink(host, path, id)
            advanceUntilIdle()

            // Assert
            val state = viewModel.deepLinkState.value
            assertTrue(state is DeepLinkState.Error)
            assertEquals(
                "Unable to map MangaDex manga, no mapping entry found for AniList ID",
                (state as DeepLinkState.Error).errorMessage,
            )
        }

    @Test
    fun `given malformed base36 mangaupdates ID when handling deep link then emits Error without throwing`() =
        runTest {
            // Arrange
            val host = "mangaupdates.com"
            val path = "series"
            val id = "not-valid-base36!"

            // Act
            viewModel.handleDeepLink(host, path, id)
            advanceUntilIdle()

            // Assert
            val state = viewModel.deepLinkState.value
            assertTrue(state is DeepLinkState.Error)
            assertEquals(
                "Invalid MangaUpdates ID: $id",
                (state as DeepLinkState.Error).errorMessage,
            )
        }

    @Test
    fun `given empty sourceManga list when handling manga deep link then emits Error safely without throwing`() =
        runTest {
            // Arrange
            val host = "mangadex.org"
            val path = "title"
            val id = "00000000-0000-0000-0000-000000000000"
            coEvery { mockMangaDex.searchForManga(id) } returns
                Ok(MangaListPage(hasNextPage = false, sourceManga = emptyList()))

            // Act
            viewModel.handleDeepLink(host, path, id)
            advanceUntilIdle()

            // Assert
            val state = viewModel.deepLinkState.value
            assertTrue(state is DeepLinkState.Error)
            assertEquals(
                "Manga not found",
                (state as DeepLinkState.Error).errorMessage,
            )
        }
}
