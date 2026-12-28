package org.nekomanga.data.repository

import androidx.compose.ui.state.ToggleableState
import com.github.michaelbull.result.Err
import com.github.michaelbull.result.Ok
import com.github.michaelbull.result.get
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.ScanlatorGroupImpl
import eu.kanade.tachiyomi.data.database.models.UploaderImpl
import eu.kanade.tachiyomi.source.model.MangaListPage
import eu.kanade.tachiyomi.source.model.MangaTag
import eu.kanade.tachiyomi.source.model.ResultListPage
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.source.online.handlers.ListResults
import eu.kanade.tachiyomi.ui.source.latest.DisplayScreenType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.ScanlatorGroupRepository
import org.nekomanga.data.database.repository.UploaderRepository
import org.nekomanga.domain.DisplayResult
import org.nekomanga.domain.SourceResult
import org.nekomanga.domain.display.DisplayPageQuery
import org.nekomanga.domain.display.DisplayPageResult
import org.nekomanga.domain.filter.DexFilters
import org.nekomanga.domain.filter.Filter
import org.nekomanga.domain.manga.MangaContentRating
import org.nekomanga.domain.manga.SourceManga
import org.nekomanga.domain.network.ResultError
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.presentation.components.UiText
import tachiyomi.core.preference.Preference

class DisplayRepositoryImplTest {

    private lateinit var mangaDex: MangaDex
    private lateinit var mangaRepository: MangaRepository
    private lateinit var scanlatorGroupRepository: ScanlatorGroupRepository
    private lateinit var uploaderRepository: UploaderRepository
    private lateinit var mangaDexPreferences: MangaDexPreferences
    private lateinit var repository: DisplayRepositoryImpl

    private val sourceId = 1L

    private fun <T> mockPreference(value: T): Preference<T> {
        val pref = mockk<Preference<T>>()
        every { pref.get() } returns value
        return pref
    }

    private fun setupBlockedEntities(
        groupNames: Set<String> = emptySet(),
        groups: List<ScanlatorGroupImpl> = emptyList(),
        uploaderNames: Set<String> = emptySet(),
        uploaders: List<UploaderImpl> = emptyList(),
    ) {
        every { mangaDexPreferences.blockedGroups() } returns mockPreference(groupNames)
        every { mangaDexPreferences.blockedUploaders() } returns mockPreference(uploaderNames)
        coEvery { scanlatorGroupRepository.getScanlatorGroupsByNames(any()) } returns groups
        coEvery { uploaderRepository.getUploadersByNames(any()) } returns uploaders
    }

    private fun stubMangaResolution(url: String, title: String, id: Long): SourceManga {
        val sourceManga =
            SourceManga(
                url = url,
                currentThumbnail = "https://thumb/$id.jpg",
                title = title,
            )
        val dbManga =
            Manga.create(url, title, sourceId).apply {
                this.id = id
                this.thumbnail_url = "https://thumb/$id.jpg"
            }
        coEvery { mangaRepository.getMangaByUrls(listOf(url)) } returns listOf(dbManga)
        return sourceManga
    }

    @Before
    fun setup() {
        mangaDex = mockk()
        mangaRepository = mockk()
        scanlatorGroupRepository = mockk()
        uploaderRepository = mockk()
        mangaDexPreferences = mockk()

        every { mangaDex.id } returns sourceId
        every { mangaDexPreferences.visibleContentRatings() } returns
            mockPreference(setOf(MangaContentRating.Safe.key, MangaContentRating.Suggestive.key))
        every { mangaDexPreferences.showContentRatingFilter() } returns mockPreference(true)

        repository =
            DisplayRepositoryImpl(
                mangaDex = mangaDex,
                mangaRepository = mangaRepository,
                scanlatorGroupRepository = scanlatorGroupRepository,
                uploaderRepository = uploaderRepository,
                mangaDexPreferences = mangaDexPreferences,
            )
    }

    @Test
    fun `given LatestChapters query when getPage called then passes blocked group and uploader UUIDs to mangaDex`() =
        runTest {
            // Given
            val blockedGroups =
                listOf(
                    ScanlatorGroupImpl(
                        name = "BadGroup",
                        uuid = "group-uuid-1",
                        description = null,
                    ),
                )
            val blockedUploaders =
                listOf(
                    UploaderImpl(username = "BadUploader", uuid = "uploader-uuid-1"),
                )
            setupBlockedEntities(
                groupNames = setOf("BadGroup"),
                groups = blockedGroups,
                uploaderNames = setOf("BadUploader"),
                uploaders = blockedUploaders,
            )
            val sourceManga = stubMangaResolution("/manga/latest-1", "Latest Manga", 101L)
            coEvery {
                mangaDex.latestChapters(1, listOf("group-uuid-1"), listOf("uploader-uuid-1"))
            } returns Ok(MangaListPage(hasNextPage = true, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.LatestChapters)

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertTrue(page.hasNextPage)
            assertEquals(1, page.displayManga.size)
            assertEquals(101L, page.displayManga.single().mangaId)
            coVerify(exactly = 1) {
                mangaDex.latestChapters(1, listOf("group-uuid-1"), listOf("uploader-uuid-1"))
            }
        }

    @Test
    fun `given FeedUpdates query when getPage called then passes blocked group and uploader UUIDs to mangaDex`() =
        runTest {
            // Given
            val blockedGroups =
                listOf(
                    ScanlatorGroupImpl(
                        name = "SpamGroup",
                        uuid = "group-uuid-2",
                        description = null,
                    ),
                )
            val blockedUploaders =
                listOf(
                    UploaderImpl(username = "SpamUploader", uuid = "uploader-uuid-2"),
                )
            setupBlockedEntities(
                groupNames = setOf("SpamGroup"),
                groups = blockedGroups,
                uploaderNames = setOf("SpamUploader"),
                uploaders = blockedUploaders,
            )
            val sourceManga = stubMangaResolution("/manga/feed-1", "Feed Manga", 102L)
            coEvery {
                mangaDex.feedUpdates(2, listOf("group-uuid-2"), listOf("uploader-uuid-2"))
            } returns Ok(MangaListPage(hasNextPage = false, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(2, DisplayPageQuery.FeedUpdates)

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertFalse(page.hasNextPage)
            assertEquals(102L, page.displayManga.single().mangaId)
            coVerify(exactly = 1) {
                mangaDex.feedUpdates(2, listOf("group-uuid-2"), listOf("uploader-uuid-2"))
            }
        }

    @Test
    fun `given RecentlyAdded query when getPage called then delegates to recentlyAdded`() =
        runTest {
            // Given
            val sourceManga = stubMangaResolution("/manga/recent-1", "Recent Manga", 103L)
            coEvery { mangaDex.recentlyAdded(1) } returns
                Ok(MangaListPage(hasNextPage = true, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.RecentlyAdded)

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertTrue(page.hasNextPage)
            assertEquals(103L, page.displayManga.single().mangaId)
            coVerify(exactly = 1) { mangaDex.recentlyAdded(1) }
        }

    @Test
    fun `given PopularNewTitles query when getPage called then delegates to popularNewTitles`() =
        runTest {
            // Given
            val sourceManga = stubMangaResolution("/manga/popular-1", "Popular Manga", 104L)
            coEvery { mangaDex.popularNewTitles(1) } returns
                Ok(MangaListPage(hasNextPage = true, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.PopularNewTitles)

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertTrue(page.hasNextPage)
            assertEquals(104L, page.displayManga.single().mangaId)
            coVerify(exactly = 1) { mangaDex.popularNewTitles(1) }
        }

    @Test
    fun `given MangaList query when getPage called then delegates to fetchAllList with listUuid`() =
        runTest {
            // Given
            val listUuid = "list-uuid-abc"
            val sourceManga = stubMangaResolution("/manga/list-1", "List Manga", 105L)
            coEvery { mangaDex.fetchAllList(listUuid) } returns
                Ok(
                    ListResults(
                        displayScreenType =
                            DisplayScreenType.List(
                                title = UiText.String("My List"),
                                listUUID = listUuid,
                            ),
                        sourceManga = listOf(sourceManga),
                        hasNextPage = false,
                    ),
                )

            // When
            val result = repository.getPage(1, DisplayPageQuery.MangaList(listUuid))

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertFalse(page.hasNextPage)
            assertEquals(105L, page.displayManga.single().mangaId)
            coVerify(exactly = 1) { mangaDex.fetchAllList(listUuid) }
        }

    @Test
    fun `given AuthorByName query when getPage called then delegates to searchForAuthor and maps displayResult`() =
        runTest {
            // Given
            val authorName = "Naoki Urasawa"
            val sourceResult =
                SourceResult(
                    title = authorName,
                    information = "15 titles",
                    uuid = "author-uuid-1",
                )
            coEvery { mangaDex.searchForAuthor(authorName) } returns
                Ok(ResultListPage(hasNextPage = false, results = listOf(sourceResult)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.AuthorByName(authorName))

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertEquals(
                listOf(
                    DisplayResult(
                        title = authorName,
                        information = "15 titles",
                        uuid = "author-uuid-1",
                    ),
                ),
                page.displayResult,
            )
            coVerify(exactly = 1) { mangaDex.searchForAuthor(authorName) }
            coVerify(exactly = 0) { mangaRepository.getMangaByUrls(any()) }
        }

    @Test
    fun `given AuthorByUuid query when getPage called then searches with authorId filter and content ratings`() =
        runTest {
            // Given
            val authorUuid = "author-uuid-999"
            val sourceManga = stubMangaResolution("/manga/author-1", "Author Manga", 106L)
            val filtersSlot = slot<DexFilters>()
            coEvery { mangaDex.search(1, capture(filtersSlot)) } returns
                Ok(MangaListPage(hasNextPage = true, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.AuthorByUuid(authorUuid))

            // Then
            assertTrue(result.isOk)
            assertEquals(Filter.AuthorId(authorUuid), filtersSlot.captured.authorId)
            assertEquals(106L, result.get()!!.displayManga.single().mangaId)
        }

    @Test
    fun `given GroupByName query when getPage called then delegates to searchForGroup and maps displayResult`() =
        runTest {
            // Given
            val groupName = "ScanGroup"
            val sourceResult =
                SourceResult(
                    title = groupName,
                    information = "Active",
                    uuid = "group-uuid-1",
                )
            coEvery { mangaDex.searchForGroup(groupName) } returns
                Ok(ResultListPage(hasNextPage = false, results = listOf(sourceResult)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.GroupByName(groupName))

            // Then
            assertTrue(result.isOk)
            val page = result.get()!!
            assertEquals(
                listOf(
                    DisplayResult(
                        title = groupName,
                        information = "Active",
                        uuid = "group-uuid-1",
                    ),
                ),
                page.displayResult,
            )
            coVerify(exactly = 1) { mangaDex.searchForGroup(groupName) }
            coVerify(exactly = 0) { mangaRepository.getMangaByUrls(any()) }
        }

    @Test
    fun `given GroupByUuid query when getPage called then searches with groupId filter and content ratings`() =
        runTest {
            // Given
            val groupUuid = "group-uuid-888"
            val sourceManga = stubMangaResolution("/manga/group-1", "Group Manga", 107L)
            val filtersSlot = slot<DexFilters>()
            coEvery { mangaDex.search(1, capture(filtersSlot)) } returns
                Ok(MangaListPage(hasNextPage = false, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.GroupByUuid(groupUuid))

            // Then
            assertTrue(result.isOk)
            assertEquals(Filter.GroupId(groupUuid), filtersSlot.captured.groupId)
            assertEquals(107L, result.get()!!.displayManga.single().mangaId)
        }

    @Test
    fun `given Tag query with Content rating safe prefix when getPage called then enables only Safe content rating`() =
        runTest {
            // Given
            val sourceManga = stubMangaResolution("/manga/safe-1", "Safe Manga", 108L)
            val filtersSlot = slot<DexFilters>()
            coEvery { mangaDex.search(1, capture(filtersSlot)) } returns
                Ok(MangaListPage(hasNextPage = false, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.Tag("Content rating: safe"))

            // Then
            assertTrue(result.isOk)
            val ratings = filtersSlot.captured.contentRatings
            assertTrue(ratings.first { it.rating == MangaContentRating.Safe }.state)
            assertTrue(ratings.filter { it.rating != MangaContentRating.Safe }.none { it.state })
            assertTrue(filtersSlot.captured.tags.all { it.state == ToggleableState.Off })
        }

    @Test
    fun `given Tag query with case-insensitive genre tag when getPage called then marks matching tag as ToggleableState On`() =
        runTest {
            // Given
            val sourceManga = stubMangaResolution("/manga/action-1", "Action Manga", 109L)
            val filtersSlot = slot<DexFilters>()
            coEvery { mangaDex.search(1, capture(filtersSlot)) } returns
                Ok(MangaListPage(hasNextPage = false, sourceManga = listOf(sourceManga)))

            // When
            val result = repository.getPage(1, DisplayPageQuery.Tag("aCtIoN"))

            // Then
            assertTrue(result.isOk)
            val actionTag = filtersSlot.captured.tags.first { it.tag == MangaTag.ACTION }
            assertEquals(ToggleableState.On, actionTag.state)
            assertTrue(
                filtersSlot.captured.tags
                    .filter { it.tag != MangaTag.ACTION }
                    .all { it.state == ToggleableState.Off },
            )
        }

    @Test
    fun `given ResultError Generic from mangaDex when getPage called then returns error untouched without touching mangaRepository`() =
        runTest {
            // Given
            val error = ResultError.Generic(errorString = "Something went wrong")
            coEvery { mangaDex.recentlyAdded(1) } returns Err(error)

            // When
            val result = repository.getPage(1, DisplayPageQuery.RecentlyAdded)

            // Then
            assertEquals(Err(error), result)
            coVerify(exactly = 0) { mangaRepository.getMangaByUrls(any()) }
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given ResultError HttpError from mangaDex when getPage called then returns error untouched without touching mangaRepository`() =
        runTest {
            // Given
            val error = ResultError.HttpError(httpCode = 503, message = "Service Unavailable")
            coEvery { mangaDex.popularNewTitles(1) } returns Err(error)

            // When
            val result = repository.getPage(1, DisplayPageQuery.PopularNewTitles)

            // Then
            assertEquals(Err(error), result)
            coVerify(exactly = 0) { mangaRepository.getMangaByUrls(any()) }
            coVerify(exactly = 0) { mangaRepository.insertMangaList(any()) }
        }

    @Test
    fun `given empty sourceManga list when getPage called then returns Ok with empty displayManga and hasNextPage false`() =
        runTest {
            // Given
            coEvery { mangaDex.recentlyAdded(1) } returns
                Ok(MangaListPage(hasNextPage = false, sourceManga = emptyList()))

            // When
            val result = repository.getPage(1, DisplayPageQuery.RecentlyAdded)

            // Then
            assertEquals(
                Ok(DisplayPageResult(hasNextPage = false, displayManga = emptyList())),
                result,
            )
            coVerify(exactly = 0) { mangaRepository.getMangaByUrls(any()) }
        }
}
