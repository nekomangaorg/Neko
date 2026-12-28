package org.nekomanga.data.repository

import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MangaSimilar
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.handlers.SimilarHandler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.SimilarRepository
import org.nekomanga.domain.manga.SourceManga
import org.nekomanga.domain.similar.SimilarMangaGroupType

class SimilarMangaRepositoryImplTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var similarHandler: SimilarHandler
    private lateinit var mangaRepository: MangaRepository
    private lateinit var similarRepository: SimilarRepository
    private lateinit var sourceManager: SourceManager
    private lateinit var mangaDex: MangaDex
    private lateinit var similarRepo: SimilarMangaRepositoryImpl

    private val dexId = "test-uuid-1234"
    private val sourceId = 1L

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        similarHandler = mockk()
        mangaRepository = mockk()
        similarRepository = mockk()
        sourceManager = mockk()
        mangaDex = mockk()

        every { sourceManager.mangaDex } returns mangaDex
        every { mangaDex.id } returns sourceId

        similarRepo =
            SimilarMangaRepositoryImpl(
                similarHandler = similarHandler,
                mangaRepository = mangaRepository,
                similarRepository = similarRepository,
                sourceManager = sourceManager,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `given empty recommendations from all sources when fetchSimilar called then returns empty list without querying manga`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb
            coEvery { similarHandler.fetchRelated(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertTrue(result.isEmpty())
            coVerify(exactly = 0) { mangaRepository.getMangaByUrls(any()) }
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given recommendations across multiple sources when fetchSimilar called then fetches raw lists in parallel and batch queries manga repository once`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val relatedManga =
                listOf(
                    SourceManga(
                        url = "/manga/related-1",
                        currentThumbnail = "https://thumb/1.jpg",
                        title = "Related 1",
                        displayText = "prequel",
                    ),
                )
            val recommendedManga =
                listOf(
                    SourceManga(
                        url = "/manga/rec-1",
                        currentThumbnail = "https://thumb/2.jpg",
                        title = "Rec 1",
                        displayText = "95% match",
                    ),
                    SourceManga(
                        url = "/manga/rec-2",
                        currentThumbnail = "https://thumb/3.jpg",
                        title = "Rec 2",
                        displayText = "88% match",
                    ),
                )

            coEvery { similarHandler.fetchRelated(dexId, false) } returns relatedManga
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns recommendedManga
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            val dbManga1 =
                Manga.create("/manga/related-1", "Related 1", sourceId).apply {
                    id = 101L
                    thumbnail_url = "https://thumb/1.jpg"
                }
            val dbManga2 =
                Manga.create("/manga/rec-1", "Rec 1", sourceId).apply {
                    id = 102L
                    thumbnail_url = "https://thumb/2.jpg"
                }
            val dbManga3 =
                Manga.create("/manga/rec-2", "Rec 2", sourceId).apply {
                    id = 103L
                    thumbnail_url = "https://thumb/3.jpg"
                }

            coEvery {
                mangaRepository.getMangaByUrls(
                    listOf("/manga/related-1", "/manga/rec-1", "/manga/rec-2"),
                )
            } returns listOf(dbManga1, dbManga2, dbManga3)

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(2, result.size)
            assertEquals(SimilarMangaGroupType.Related, result[0].type)
            assertEquals(1, result[0].manga.size)
            assertEquals(101L, result[0].manga[0].mangaId)
            assertEquals("Related 1", result[0].manga[0].originalTitle)

            assertEquals(SimilarMangaGroupType.Recommended, result[1].type)
            assertEquals(2, result[1].manga.size)
            assertEquals(102L, result[1].manga[0].mangaId)
            assertEquals(103L, result[1].manga[1].mangaId)

            // Verify exactly 1 batch query was made for all recommendations across categories
            coVerify(exactly = 1) { mangaRepository.getMangaByUrls(any()) }
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given new manga not present in database when fetchSimilar called then executes single batch insert`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val similarManga =
                listOf(
                    SourceManga(
                        url = "/manga/new-1",
                        currentThumbnail = "https://thumb/new1.jpg",
                        title = "New Manga 1",
                        displayText = "99.00% match",
                    ),
                )

            coEvery { similarHandler.fetchRelated(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns similarManga
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            // Database does not have it yet
            coEvery { mangaRepository.getMangaByUrls(listOf("/manga/new-1")) } returns emptyList()
            coEvery { mangaRepository.insertMangaList(any()) } returns listOf(201L)

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(1, result.size)
            assertEquals(SimilarMangaGroupType.Similar, result[0].type)
            assertEquals(1, result[0].manga.size)
            assertEquals(201L, result[0].manga[0].mangaId)
            assertEquals("New Manga 1", result[0].manga[0].originalTitle)

            coVerify(exactly = 1) { mangaRepository.getMangaByUrls(listOf("/manga/new-1")) }
            coVerify(exactly = 1) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given two rows for one url when fetchSimilar called then shows the library entry`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val similarManga =
                listOf(
                    SourceManga(
                        url = "/manga/dup-1",
                        currentThumbnail = "https://thumb/dup1.jpg",
                        title = "Doubled Manga",
                        displayText = "90.00% match",
                    ),
                )

            coEvery { similarHandler.fetchRelated(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns similarManga
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            // A library entry with a lost source and a newer copy of it, in the order SQLite
            // answers through the url index
            val libraryEntry =
                Manga.create("/manga/dup-1", "Doubled Manga", -1L).apply {
                    id = 301L
                    favorite = true
                }
            val copy = Manga.create("/manga/dup-1", "Doubled Manga", sourceId).apply { id = 302L }
            coEvery { mangaRepository.getMangaByUrls(listOf("/manga/dup-1")) } returns
                listOf(libraryEntry, copy)

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(301L, result.single().manga.single().mangaId)
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given a library entry stored with the other url form when fetchSimilar called then shows it instead of adding a copy`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val uuid = "00000000-0000-4000-8000-000000000002"
            val similarManga =
                listOf(
                    SourceManga(
                        url = "/title/$uuid",
                        currentThumbnail = "https://thumb/old.jpg",
                        title = "Old Form Manga",
                        displayText = "90.00% match",
                    ),
                )

            coEvery { similarHandler.fetchRelated(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns similarManga
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            // The repository also returns rows stored with the other url form
            val libraryEntry =
                Manga.create("/manga/$uuid", "Old Form Manga", sourceId).apply {
                    id = 401L
                    favorite = true
                }
            coEvery { mangaRepository.getMangaByUrls(listOf("/title/$uuid")) } returns
                listOf(libraryEntry)
            coEvery { mangaRepository.insertMangaList(any()) } returns listOf(402L)

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(401L, result.single().manga.single().mangaId)
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given one new title listed under both url forms when fetchSimilar called then adds one row`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val uuid = "00000000-0000-4000-8000-000000000003"
            coEvery { similarHandler.fetchRelated(dexId, false) } returns
                listOf(SourceManga(url = "/title/$uuid", currentThumbnail = "", title = "Twice"))
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                listOf(SourceManga(url = "/manga/$uuid", currentThumbnail = "", title = "Twice"))

            coEvery { mangaRepository.getMangaByUrls(any()) } returns emptyList()
            val inserted = slot<List<Manga>>()
            coEvery { mangaRepository.insertMangaList(capture(inserted)) } answers
                {
                    inserted.captured.indices.map { 501L + it }
                }

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(1, inserted.captured.size)
            assertEquals(listOf(501L, 501L), result.map { it.manga.single().mangaId })
        }

    @Test
    fun `given a source throws RuntimeException when fetchSimilar called then gracefully returns results from other sources`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val malManga =
                listOf(
                    SourceManga(
                        url = "/manga/mal-1",
                        currentThumbnail = "https://thumb/mal.jpg",
                        title = "MAL Manga",
                        displayText = "500 user votes",
                    ),
                )

            coEvery { similarHandler.fetchRelated(dexId, false) } throws
                RuntimeException("Network error")
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns malManga

            val dbManga =
                Manga.create("/manga/mal-1", "MAL Manga", sourceId).apply {
                    id = 301L
                    thumbnail_url = "https://thumb/mal.jpg"
                }
            coEvery { mangaRepository.getMangaByUrls(listOf("/manga/mal-1")) } returns
                listOf(dbManga)

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(1, result.size)
            assertEquals(SimilarMangaGroupType.MyAnimeList, result[0].type)
            assertEquals(1, result[0].manga.size)
            assertEquals(301L, result[0].manga[0].mangaId)
        }

    @Test(expected = CancellationException::class)
    fun `given a source throws CancellationException when fetchSimilar called then rethrows CancellationException`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            coEvery { similarHandler.fetchRelated(dexId, false) } throws
                CancellationException("Coroutine cancelled")
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            // Act
            similarRepo.fetchSimilar(dexId, forceRefresh = false)
        }

    @Test
    fun `given null cached similar entry when fetchSimilar called with forceRefresh false then passes actualRefresh true to all handlers`() =
        runTest {
            // Arrange
            coEvery { similarRepository.getSimilar(dexId) } returns null
            coEvery { similarHandler.fetchRelated(dexId, true) } returns emptyList()
            coEvery { similarHandler.fetchRecommended(dexId, true) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, true) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, true) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, true) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, true) } returns emptyList()

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertTrue(result.isEmpty())
            coVerify(exactly = 1) { similarHandler.fetchRelated(dexId, true) }
            coVerify(exactly = 1) { similarHandler.fetchRecommended(dexId, true) }
            coVerify(exactly = 1) { similarHandler.fetchSimilar(dexId, true) }
            coVerify(exactly = 1) { similarHandler.fetchSimilarExternalMUManga(dexId, true) }
            coVerify(exactly = 1) { similarHandler.fetchAnilist(dexId, true) }
            coVerify(exactly = 1) { similarHandler.fetchSimilarExternalMalManga(dexId, true) }
        }

    @Test
    fun `given existing cached similar entry when fetchSimilar called with forceRefresh false then passes actualRefresh false to all handlers`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb
            coEvery { similarHandler.fetchRelated(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            // Act
            similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            coVerify(exactly = 1) { similarHandler.fetchRelated(dexId, false) }
            coVerify(exactly = 1) { similarHandler.fetchRecommended(dexId, false) }
            coVerify(exactly = 1) { similarHandler.fetchSimilar(dexId, false) }
            coVerify(exactly = 1) { similarHandler.fetchSimilarExternalMUManga(dexId, false) }
            coVerify(exactly = 1) { similarHandler.fetchAnilist(dexId, false) }
            coVerify(exactly = 1) { similarHandler.fetchSimilarExternalMalManga(dexId, false) }
        }

    @Test
    fun `given existing manga with blank title when fetchSimilar called with non-blank title then backfills title and calls updateMangaList`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val uuid = "00000000-0000-4000-8000-000000000004"
            val sourceManga =
                SourceManga(
                    url = "/manga/$uuid",
                    currentThumbnail = "https://thumb/backfill.jpg",
                    title = "Backfilled Title",
                    displayText = "95% match",
                )

            coEvery { similarHandler.fetchRelated(dexId, false) } returns listOf(sourceManga)
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            val existingBlankManga =
                Manga.create("/manga/$uuid", "", sourceId).apply {
                    id = 601L
                    thumbnail_url = "https://thumb/backfill.jpg"
                }
            coEvery { mangaRepository.getMangaByUrls(listOf("/manga/$uuid")) } returns
                listOf(existingBlankManga)
            val updatedSlot = slot<List<Manga>>()
            coEvery { mangaRepository.updateMangaList(capture(updatedSlot)) } returns Unit

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(1, updatedSlot.captured.size)
            assertEquals(601L, updatedSlot.captured.single().id)
            assertEquals("Backfilled Title", updatedSlot.captured.single().title)
            assertEquals("Backfilled Title", result.single().manga.single().originalTitle)
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
            coVerify(exactly = 1) { mangaRepository.updateMangaList(any()) }
        }

    @Test
    fun `given newly created manga with blank title repeated with non-blank title when fetchSimilar called then is not redundantly added to updateMangaList`() =
        runTest {
            // Arrange
            val mockSimilarDb = mockk<MangaSimilar>()
            coEvery { similarRepository.getSimilar(dexId) } returns mockSimilarDb

            val uuid = "00000000-0000-4000-8000-000000000005"
            coEvery { similarHandler.fetchRelated(dexId, false) } returns
                listOf(
                    SourceManga(
                        url = "/manga/$uuid",
                        currentThumbnail = "https://thumb/new.jpg",
                        title = "",
                    ),
                )
            coEvery { similarHandler.fetchRecommended(dexId, false) } returns
                listOf(
                    SourceManga(
                        url = "/manga/$uuid",
                        currentThumbnail = "https://thumb/new.jpg",
                        title = "Non-Blank Title",
                    ),
                )
            coEvery { similarHandler.fetchSimilar(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMUManga(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchAnilist(dexId, false) } returns emptyList()
            coEvery { similarHandler.fetchSimilarExternalMalManga(dexId, false) } returns
                emptyList()

            coEvery { mangaRepository.getMangaByUrls(listOf("/manga/$uuid")) } returns emptyList()
            val insertedSlot = slot<List<Manga>>()
            coEvery { mangaRepository.insertMangaList(capture(insertedSlot)) } returns listOf(701L)

            // Act
            val result = similarRepo.fetchSimilar(dexId, forceRefresh = false)

            // Assert
            assertEquals(1, insertedSlot.captured.size)
            assertEquals(2, result.size)
            assertEquals(701L, result[0].manga.single().mangaId)
            assertEquals(701L, result[1].manga.single().mangaId)
            coVerify(exactly = 1) { mangaRepository.insertMangaList(any()) }
            coVerify(exactly = 0) { mangaRepository.updateMangaList(any()) }
        }
}
