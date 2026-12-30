package eu.kanade.tachiyomi.ui.manga

import android.app.Application
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.merged.komga.Komga
import eu.kanade.tachiyomi.util.chapter.syncChaptersWithSource
import eu.kanade.tachiyomi.util.manga.MangaMappings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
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

        coEvery { mangaDex.checkIfUp() } returns true
        coEvery { mangaDex.getMangaDetails(any(), any()) } coAnswers { awaitCancellation() }
        every { komga.name } returns "Komga"
    }

    @After
    fun tearDown() {
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given the Komga fetch fails when the manga updates then the error's merge type is Komga`() =
        runTest {
            coEvery { mangaDex.fetchChapterList(any()) } coAnswers { awaitCancellation() }
            coEvery { komga.fetchChapters(KOMGA_URL) } returns Err(ResultError.Generic("timeout"))

            val error = firstError()

            assertEquals("Failed to fetch from Komga: timeout", error.text)
            assertEquals(MergeType.Komga, error.mergeType)
        }

    @Test
    fun `given the MangaDex chapter fetch fails when the manga updates then the error has no merge type`() =
        runTest {
            coEvery { mangaDex.fetchChapterList(any()) } returns Err(ResultError.Generic("timeout"))
            coEvery { komga.fetchChapters(KOMGA_URL) } coAnswers { awaitCancellation() }

            val error = firstError()

            assertEquals("MangaDex chapter fetch failed: timeout", error.text)
            assertNull(error.mergeType)
        }

    @Test
    fun `given a chapter 5 in each volume when the manga updates then only the last one gets the end mark`() =
        runTest {
            coEvery { mangaDex.fetchChapterList(any()) } returns Ok(emptyList())
            coEvery { komga.fetchChapters(KOMGA_URL) } returns
                Ok(listOf("1", "2").map { mergedChapter(volume = it) to false })

            val names = syncedNames(lastVolume = 2, lastChapter = 5)

            assertEquals(listOf("Vol.1 Ch.5", "Vol.2 Ch.5 [END]"), names)
        }

    /** The first result of an update. The other requests never finish, so it is the error. */
    private suspend fun firstError(): MangaResult.Error {
        val manga =
            Manga.create("/title/$MANGA_UUID", "Title").apply { id = MANGA_ID }.toMangaItem()
        return MangaUpdateCoordinator().update(manga, isMerging = false).first()
            as MangaResult.Error
    }

    /** The names of the chapters that an update hands to the sync. */
    private suspend fun syncedNames(lastVolume: Int, lastChapter: Int): List<String> {
        Injekt.addSingleton(mockk<AppDatabase>())
        Injekt.addSingleton(mockk<MangaRepository>())
        val chapters = slot<List<SChapter>>()
        val manga =
            Manga.create("/title/$MANGA_UUID", "Title").apply {
                id = MANGA_ID
                last_volume_number = lastVolume
                last_chapter_number = lastChapter
            }
        mockkStatic(::syncChaptersWithSource) {
            coEvery {
                syncChaptersWithSource(any(), any(), any(), capture(chapters), any(), any(), any())
            } returns (emptyList<Chapter>() to emptyList())
            MangaUpdateCoordinator().update(manga.toMangaItem(), isMerging = false).first()
        }
        return chapters.captured.map { it.name }
    }

    private fun mergedChapter(volume: String) =
        SChapter.create().apply {
            url = "/chapter/$volume"
            name = "Vol.$volume Ch.5"
            vol = volume
            chapter_txt = "Ch.5"
            chapter_number = 5f
            scanlator = "Komga"
        }

    private companion object {
        const val MANGA_ID = 1L
        const val MANGA_UUID = "7b1f3c2a-4d5e-4f60-8a1b-2c3d4e5f6a7b"
        const val KOMGA_URL = "/api/v1/series/1"
    }
}
