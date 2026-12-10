package eu.kanade.tachiyomi.ui.manga

import android.app.Application
import com.github.michaelbull.result.Err
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.merged.komga.Komga
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.domain.manga.toMangaItem
import org.nekomanga.domain.network.ResultError
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class MangaUpdateCoordinatorTest {

    private val mangaDex: MangaDex = mockk()
    private val komga: Komga = mockk()

    @Before
    fun setup() {
        val sourceManager: SourceManager = mockk()
        every { sourceManager.mangaDex } returns mangaDex
        every { sourceManager.komga } returns komga
        val mergeMangaRepository: MergeMangaRepository = mockk()
        coEvery { mergeMangaRepository.getMergeMangaList(MANGA_ID) } returns
            listOf(
                MergeMangaImpl(mangaId = MANGA_ID, url = KOMGA_URL, mergeType = MergeType.Komga),
            )

        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(sourceManager)
        Injekt.addSingleton(mergeMangaRepository)
        Injekt.addSingleton(mockk<ChapterRepository>())
        Injekt.addSingleton(mockk<MangaMappings>(relaxed = true))
        Injekt.addSingleton<Application>(mockk(relaxed = true))
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given the Komga fetch fails when the manga updates then the error's merge type is Komga`() =
        runTest {
            // The MangaDex requests never finish, so the Komga error is the only result.
            coEvery { mangaDex.checkIfUp() } returns true
            coEvery { mangaDex.getMangaDetails(any(), any()) } coAnswers { awaitCancellation() }
            coEvery { mangaDex.fetchChapterList(any()) } coAnswers { awaitCancellation() }
            every { komga.name } returns "Komga"
            coEvery { komga.fetchChapters(KOMGA_URL) } returns Err(ResultError.Generic("timeout"))
            val manga =
                Manga.create("/title/$MANGA_UUID", "Title").apply { id = MANGA_ID }.toMangaItem()

            val error =
                MangaUpdateCoordinator().update(manga, isMerging = false).first()
                    as MangaResult.Error

            assertEquals("Failed to fetch from Komga: timeout", error.text)
            assertEquals(MergeType.Komga, error.mergeType)
        }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val KOMGA_URL = "/api/v1/series/1"
    }
}
