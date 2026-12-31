package org.nekomanga.data.database.repository

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.dao.DailyReadingStatSummaryTuple
import org.nekomanga.data.database.dao.MangaReadDateBoundsTuple
import org.nekomanga.data.database.dao.MangaReadingStatSummaryTuple
import org.nekomanga.data.database.dao.ReadingHistoryStatDao
import org.nekomanga.data.database.dao.ReadingHistoryStatFeedRow
import org.nekomanga.data.database.entity.ReadingHistoryStatEntity

class ReadingHistoryStatRepositoryImplTest {

    private val dao: ReadingHistoryStatDao = mockk()
    private val repository = ReadingHistoryStatRepositoryImpl(dao)

    @Test
    fun `given empty url list when getPerMangaSummaryByUrls then returns emptyMap without calling dao`() =
        runTest {
            // When
            val result = repository.getPerMangaSummaryByUrls(emptyList())

            // Then
            assertEquals(emptyMap<String, MangaReadingStatSummary>(), result)
            coVerify(exactly = 0) { dao.getPerMangaSummaryByUrls(any()) }
        }

    @Test
    fun `given over 999 urls with duplicates when getPerMangaSummaryByUrls then deduplicates and chunks at 900`() =
        runTest {
            // Given
            val uniqueUrls = (1..2000).map { "/manga/$it" }
            val inputWithDuplicates = uniqueUrls + uniqueUrls.take(500)
            val capturedChunks = mutableListOf<List<String>>()
            coEvery { dao.getPerMangaSummaryByUrls(capture(capturedChunks)) } answers
                {
                    firstArg<List<String>>().mapIndexed { index, url ->
                        MangaReadingStatSummaryTuple(
                            mangaUrl = url,
                            totalTimeRead = (index + 1) * 1000L,
                            earliestReadAt = 10_000L + index,
                            distinctChaptersRead = index + 1,
                        )
                    }
                }

            // When
            val result = repository.getPerMangaSummaryByUrls(inputWithDuplicates)

            // Then
            assertEquals(2000, result.size)
            assertEquals(listOf(900, 900, 200), capturedChunks.map { it.size })
            assertEquals(2000, capturedChunks.flatten().distinct().size)
            assertEquals(1000L, result["/manga/1"]?.totalTimeRead)
            assertEquals(200 * 1000L, result["/manga/2000"]?.totalTimeRead)
        }

    @Test
    fun `given session parameters when recordReadingSession then delegates to dao upsertDailyRead`() =
        runTest {
            // Given
            coEvery {
                dao.upsertDailyRead(
                    mangaUrl = any(),
                    mangaId = any(),
                    mangaTitle = any(),
                    chapterUrl = any(),
                    chapterId = any(),
                    chapterNumber = any(),
                    chapterName = any(),
                    scanlator = any(),
                    readDate = any(),
                    readAt = any(),
                    sessionDurationMs = any(),
                    completed = any(),
                )
            } just runs

            // When
            repository.recordReadingSession(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Test Manga",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1.5f,
                chapterName = "Ch. 1.5",
                scanlator = "Group",
                readDate = "2026-12-25",
                readAt = 123_456L,
                sessionDurationMs = 5_000L,
                completed = true,
            )

            // Then
            coVerify(exactly = 1) {
                dao.upsertDailyRead(
                    mangaUrl = "/manga/1",
                    mangaId = 1L,
                    mangaTitle = "Test Manga",
                    chapterUrl = "/chapter/1",
                    chapterId = 10L,
                    chapterNumber = 1.5f,
                    chapterName = "Ch. 1.5",
                    scanlator = "Group",
                    readDate = "2026-12-25",
                    readAt = 123_456L,
                    sessionDurationMs = 5_000L,
                    completed = true,
                )
            }
        }

    @Test
    fun `when getTotalReadDuration then returns dao total`() = runTest {
        // Given
        coEvery { dao.getTotalReadDuration() } returns 98_765L

        // When
        val result = repository.getTotalReadDuration()

        // Then
        assertEquals(98_765L, result)
    }

    @Test
    fun `given dao returns null or empty bounds when getDateBoundsForMangaUrl then returns null`() =
        runTest {
            // Given
            coEvery { dao.getDateBoundsForMangaUrl("/missing") } returns null
            coEvery { dao.getDateBoundsForMangaUrl("/empty") } returns
                MangaReadDateBoundsTuple(
                    earliestReadAt = null,
                    latestReadAt = null,
                    hasCompletedChapter = false,
                )

            // When & Then
            assertNull(repository.getDateBoundsForMangaUrl("/missing"))
            assertNull(repository.getDateBoundsForMangaUrl("/empty"))
        }

    @Test
    fun `given dao returns bounds when getDateBoundsForMangaUrl then maps to MangaReadDateBounds`() =
        runTest {
            // Given
            coEvery { dao.getDateBoundsForMangaUrl("/manga/1") } returns
                MangaReadDateBoundsTuple(
                    earliestReadAt = 100L,
                    latestReadAt = 500L,
                    hasCompletedChapter = true,
                )

            // When
            val result = repository.getDateBoundsForMangaUrl("/manga/1")

            // Then
            assertEquals(
                MangaReadDateBounds(
                    earliestReadAt = 100L,
                    latestReadAt = 500L,
                    hasCompletedChapter = true,
                ),
                result,
            )
        }

    @Test
    fun `given entities when getStatsForMangaUrl then maps entities to domain models`() = runTest {
        // Given
        val entity =
            ReadingHistoryStatEntity(
                id = 7L,
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Title",
                chapterUrl = "/chapter/1",
                chapterId = 11L,
                chapterNumber = 2f,
                chapterName = "Ch. 2",
                scanlator = "Scan",
                readDate = "2026-12-25",
                firstReadAt = 100L,
                lastReadAt = 200L,
                timeRead = 3000L,
                completed = true,
                hiddenFromFeed = false,
            )
        coEvery { dao.getStatsForMangaUrl("/manga/1") } returns listOf(entity)

        // When
        val result = repository.getStatsForMangaUrl("/manga/1")

        // Then
        assertEquals(
            listOf(
                ReadingHistoryStat(
                    id = 7L,
                    mangaUrl = "/manga/1",
                    mangaId = 1L,
                    mangaTitle = "Title",
                    chapterUrl = "/chapter/1",
                    chapterId = 11L,
                    chapterNumber = 2f,
                    chapterName = "Ch. 2",
                    scanlator = "Scan",
                    readDate = "2026-12-25",
                    firstReadAt = 100L,
                    lastReadAt = 200L,
                    timeRead = 3000L,
                    completed = true,
                    hiddenFromFeed = false,
                ),
            ),
            result,
        )
    }

    @Test
    fun `given tuples when getDailySummary then maps tuples to domain models`() = runTest {
        // Given
        val startDate = slot<String>()
        val endDate = slot<String>()
        coEvery { dao.getDailySummary(capture(startDate), capture(endDate)) } returns
            listOf(
                DailyReadingStatSummaryTuple(
                    readDate = "2026-12-25",
                    distinctChaptersOpened = 4,
                    totalTimeRead = 12_000L,
                ),
            )

        // When
        val result = repository.getDailySummary("2026-12-01", "2026-12-31")

        // Then
        assertEquals("2026-12-01", startDate.captured)
        assertEquals("2026-12-31", endDate.captured)
        assertEquals(
            listOf(
                DailyReadingStatSummary(
                    readDate = "2026-12-25",
                    distinctChaptersOpened = 4,
                    totalTimeRead = 12_000L,
                ),
            ),
            result,
        )
    }

    @Test
    fun `when deleteAllReadingStats then delegates to dao`() = runTest {
        // Given
        coEvery { dao.deleteAllReadingStats() } just runs

        // When
        repository.deleteAllReadingStats()

        // Then
        coVerify(exactly = 1) { dao.deleteAllReadingStats() }
    }

    @Test
    fun `when getAllStats then maps entities from dao`() = runTest {
        val entity =
            ReadingHistoryStatEntity(
                id = 1L,
                mangaUrl = "/m/1",
                mangaId = 1L,
                mangaTitle = "M1",
                chapterUrl = "/c/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-27",
                firstReadAt = 100L,
                lastReadAt = 200L,
                timeRead = 300L,
                completed = true,
                hiddenFromFeed = false,
            )
        coEvery { dao.getAllStats() } returns listOf(entity)

        val result = repository.getAllStats()

        assertEquals(1, result.size)
        assertEquals("/c/1", result.single().chapterUrl)
    }

    @Test
    fun `given empty and large lists when upsertRestoredStats then skips empty and chunks at 500`() =
        runTest {
            repository.upsertRestoredStats(emptyList())
            coVerify(exactly = 0) { dao.upsertRestoredStats(any()) }

            val capturedChunks = mutableListOf<List<ReadingHistoryStatEntity>>()
            coEvery { dao.upsertRestoredStats(capture(capturedChunks)) } just runs
            val largeList =
                (1..1200).map { i ->
                    ReadingHistoryStat(
                        id = 0L,
                        mangaUrl = "/m/$i",
                        mangaId = null,
                        mangaTitle = "M$i",
                        chapterUrl = "/c/$i",
                        chapterId = null,
                        chapterNumber = 1f,
                        chapterName = "C$i",
                        scanlator = null,
                        readDate = "2026-12-27",
                        firstReadAt = 100L,
                        lastReadAt = 200L,
                        timeRead = 300L,
                        completed = true,
                        hiddenFromFeed = false,
                    )
                }

            repository.upsertRestoredStats(largeList)

            assertEquals(listOf(500, 500, 200), capturedChunks.map { it.size })
        }

    @Test
    fun `when hide helpers called then delegate to dao`() = runTest {
        coEvery { dao.hideAllFromFeed() } just runs
        coEvery { dao.hideMangaFromFeed("/m/1") } just runs
        coEvery { dao.hideChapterFromFeed("/c/1") } just runs

        repository.hideAllFromFeed()
        repository.hideMangaFromFeed("/m/1")
        repository.hideChapterFromFeed("/c/1")

        coVerify(exactly = 1) { dao.hideAllFromFeed() }
        coVerify(exactly = 1) { dao.hideMangaFromFeed("/m/1") }
        coVerify(exactly = 1) { dao.hideChapterFromFeed("/c/1") }
    }

    @Test
    fun `given wildcard characters in search when querying feed then trims and escapes like wildcards`() =
        runTest {
            val capturedUngroupedSearch = slot<String>()
            val capturedRecentSearch = slot<String>()
            coEvery {
                dao.getFeedHistoryUngrouped(capture(capturedUngroupedSearch), 0, 25)
            } returns emptyList()
            coEvery {
                dao.getFeedRecentMangaUrls(capture(capturedRecentSearch), 0, 25)
            } returns emptyList()

            repository.getFeedHistoryUngrouped("  100%_\\test  ", 0, 25)
            repository.getFeedRecentMangaUrls("  a_b%c\\d  ", 0, 25)

            assertEquals("100\\%\\_\\\\test", capturedUngroupedSearch.captured)
            assertEquals("a\\_b\\%c\\\\d", capturedRecentSearch.captured)
        }

    @Test
    fun `given over 900 mangaUrls when getFeedHistoryForMangaUrls then chunks at 900 and sorts descending by lastReadAt`() =
        runTest {
            assertEquals(
                emptyList<ReadingHistoryStatFeedItem>(),
                repository.getFeedHistoryForMangaUrls(emptyList()),
            )

            val urls = (1..1000).map { "/m/$it" }
            val capturedChunks = mutableListOf<List<String>>()
            coEvery { dao.getFeedHistoryForMangaUrls(capture(capturedChunks)) } answers
                {
                    firstArg<List<String>>().take(1).mapIndexed { _, url ->
                        ReadingHistoryStatFeedRow(
                            stat =
                                ReadingHistoryStatEntity(
                                    id = 1L,
                                    mangaUrl = url,
                                    mangaId = null,
                                    mangaTitle = url,
                                    chapterUrl = "/c$url",
                                    chapterId = null,
                                    chapterNumber = 1f,
                                    chapterName = "Ch",
                                    scanlator = null,
                                    readDate = "2026-12-27",
                                    firstReadAt = 10L,
                                    lastReadAt = if (url == "/m/1") 100L else 500L,
                                    timeRead = 50L,
                                    completed = true,
                                    hiddenFromFeed = false,
                                ),
                            manga = null,
                            chapter = null,
                        )
                    }
                }

            val result = repository.getFeedHistoryForMangaUrls(urls + "/m/1")

            assertEquals(listOf(900, 100), capturedChunks.map { it.size })
            assertEquals(listOf(500L, 100L), result.map { it.stat.lastReadAt })
        }
}
