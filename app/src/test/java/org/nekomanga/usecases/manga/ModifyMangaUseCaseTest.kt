package org.nekomanga.usecases.manga

import android.content.Context
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.runs
import io.mockk.unmockkConstructor
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.testing.InjektResetExtension
import org.nekomanga.testing.MainDispatcherExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(MainDispatcherExtension::class, InjektResetExtension::class)
class ModifyMangaUseCaseTest {

    private lateinit var mockMangaRepository: MangaRepository
    private lateinit var preferences: PreferencesHelper
    private lateinit var downloadManager: DownloadManager
    private lateinit var storageManager: StorageManager
    private lateinit var modifyMangaUseCase: ModifyMangaUseCase

    @BeforeEach
    fun setup() {
        mockMangaRepository = mockk()
        preferences = mockk()
        downloadManager = mockk()
        storageManager = mockk()

        modifyMangaUseCase =
            ModifyMangaUseCase(mockMangaRepository, preferences, downloadManager, storageManager)

        mockkConstructor(DownloadProvider::class)

        // Setup Injekt for DownloadProvider implicit dependencies
        Injekt.addSingleton<StorageManager>(storageManager)
        val mockSourceManager = mockk<SourceManager>()
        val mockMangaDex = mockk<MangaDex>()
        every { mockSourceManager.mangaDex } returns mockMangaDex
        Injekt.addSingleton<SourceManager>(mockSourceManager)
    }

    @AfterEach
    fun tearDown() {
        unmockkConstructor(DownloadProvider::class)
    }

    @Test
    fun `given alt title different from previous when setting alt title then changes are saved and directories renamed`() =
        runTest {
            // Arrange
            val mangaId = 1L
            val oldTitle = "Old Title"
            val newTitle = "New Title"

            val mockManga = mockk<Manga>(relaxed = true)
            every { mockManga.title } returns oldTitle
            every { mockManga.user_title } returns null

            coEvery { mockMangaRepository.getMangaById(mangaId) } returns mockManga

            coEvery { mockMangaRepository.updateManga(mockManga) } just runs

            val mockContext = mockk<Context>()
            every { preferences.context } returns mockContext

            every { anyConstructed<DownloadProvider>().renameMangaFolder(any(), any()) } returns
                Unit
            every { downloadManager.updateDownloadCacheForManga(mockManga) } returns Unit
            every { storageManager.renamePagesAndCoverDirectory(any(), any()) } returns Unit

            // Act
            val result = modifyMangaUseCase.setAltTitle(mangaId, newTitle)

            // Assert
            assertNotNull(result)
            verify(exactly = 1) { mockManga.user_title = newTitle }
            verify(exactly = 1) {
                anyConstructed<DownloadProvider>().renameMangaFolder(oldTitle, newTitle)
            }
            verify(exactly = 1) { downloadManager.updateDownloadCacheForManga(mockManga) }
            verify(exactly = 1) { storageManager.renamePagesAndCoverDirectory(oldTitle, newTitle) }
        }
}
