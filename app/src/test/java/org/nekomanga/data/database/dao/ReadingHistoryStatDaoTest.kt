package org.nekomanga.data.database.dao

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nekomanga.data.database.entity.ReadingHistoryStatEntity

class ReadingHistoryStatDaoTest {

    private class FakeReadingHistoryStatDao : ReadingHistoryStatDao {
        val rows = mutableListOf<ReadingHistoryStatEntity>()
        private var nextId = 1L

        override suspend fun getByChapterUrlAndDate(
            chapterUrl: String,
            readDate: String,
        ): ReadingHistoryStatEntity? {
            return rows.firstOrNull { it.chapterUrl == chapterUrl && it.readDate == readDate }
        }

        override suspend fun insert(stat: ReadingHistoryStatEntity): Long {
            val duplicate = rows.any {
                it.chapterUrl == stat.chapterUrl && it.readDate == stat.readDate
            }
            require(!duplicate) {
                "Duplicate (chapter_url, read_date): (${stat.chapterUrl}, ${stat.readDate})"
            }
            val inserted = stat.copy(id = nextId++)
            rows.add(inserted)
            return inserted.id
        }

        override suspend fun update(stat: ReadingHistoryStatEntity) {
            val index = rows.indexOfFirst { it.id == stat.id }
            require(index >= 0) { "Row not found for id=${stat.id}" }
            rows[index] = stat
        }

        override suspend fun getTotalReadDuration(): Long = rows.sumOf { it.timeRead }

        override suspend fun getPerMangaSummaryByUrls(
            mangaUrls: List<String>,
        ): List<MangaReadingStatSummaryTuple> = emptyList()

        override suspend fun getDateBoundsForMangaUrl(
            mangaUrl: String,
        ): MangaReadDateBoundsTuple? = null

        override suspend fun getStatsForMangaUrl(
            mangaUrl: String,
        ): List<ReadingHistoryStatEntity> = rows.filter { it.mangaUrl == mangaUrl }

        override suspend fun getDailySummary(
            startDate: String,
            endDate: String,
        ): List<DailyReadingStatSummaryTuple> = emptyList()

        override suspend fun deleteAllReadingStats() {
            rows.clear()
        }
    }

    @Test
    fun `given same-day flushes when upsertDailyRead then accumulates duration and preserves bounds and names`() =
        runTest {
            // Given
            val dao = FakeReadingHistoryStatDao()

            // When: first flush
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Original Title",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Chapter 1",
                scanlator = "Group A",
                readDate = "2026-12-25",
                readAt = 2_000L,
                sessionDurationMs = 5_000L,
                completed = false,
            )
            // Second flush on same day with earlier readAt, blank names, null ids, and
            // completed=true
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = null,
                mangaTitle = "   ",
                chapterUrl = "/chapter/1",
                chapterId = null,
                chapterNumber = 1f,
                chapterName = "",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 1_500L,
                sessionDurationMs = 3_000L,
                completed = true,
            )
            // Third flush with later readAt and completed=false (must stay true)
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Updated Title",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Chapter 1",
                scanlator = "Group A",
                readDate = "2026-12-25",
                readAt = 4_000L,
                sessionDurationMs = 2_000L,
                completed = false,
            )

            // Then
            assertEquals(1, dao.rows.size)
            val row = dao.rows.single()
            assertEquals(10_000L, row.timeRead)
            assertEquals(1_500L, row.firstReadAt)
            assertEquals(4_000L, row.lastReadAt)
            assertTrue(row.completed)
            assertFalse(row.hiddenFromFeed)
            assertEquals("Updated Title", row.mangaTitle)
            assertEquals("Chapter 1", row.chapterName)
            assertEquals(1L, row.mangaId)
            assertEquals(10L, row.chapterId)
            assertEquals("Group A", row.scanlator)
        }

    @Test
    fun `given blank names on update after non-blank insert when upsertDailyRead then preserves non-blank snapshot names`() =
        runTest {
            // Given
            val dao = FakeReadingHistoryStatDao()
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Snapshot Manga",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Snapshot Chapter",
                scanlator = "Group A",
                readDate = "2026-12-25",
                readAt = 1_000L,
                sessionDurationMs = 1_000L,
                completed = false,
            )

            // When
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = null,
                mangaTitle = "",
                chapterUrl = "/chapter/1",
                chapterId = null,
                chapterNumber = 1f,
                chapterName = "  ",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 2_000L,
                sessionDurationMs = 1_000L,
                completed = false,
            )

            // Then
            val row = dao.rows.single()
            assertEquals("Snapshot Manga", row.mangaTitle)
            assertEquals("Snapshot Chapter", row.chapterName)
        }

    @Test
    fun `given next-day flush when upsertDailyRead then inserts second row`() = runTest {
        // Given
        val dao = FakeReadingHistoryStatDao()
        dao.upsertDailyRead(
            mangaUrl = "/manga/1",
            mangaId = 1L,
            mangaTitle = "Manga",
            chapterUrl = "/chapter/1",
            chapterId = 10L,
            chapterNumber = 1f,
            chapterName = "Ch. 1",
            scanlator = null,
            readDate = "2026-12-25",
            readAt = 1_000L,
            sessionDurationMs = 4_000L,
            completed = false,
        )

        // When
        dao.upsertDailyRead(
            mangaUrl = "/manga/1",
            mangaId = 1L,
            mangaTitle = "Manga",
            chapterUrl = "/chapter/1",
            chapterId = 10L,
            chapterNumber = 1f,
            chapterName = "Ch. 1",
            scanlator = null,
            readDate = "2026-12-26",
            readAt = 90_000L,
            sessionDurationMs = 6_000L,
            completed = true,
        )

        // Then
        assertEquals(2, dao.rows.size)
        assertEquals(4_000L, dao.rows[0].timeRead)
        assertFalse(dao.rows[0].completed)
        assertEquals(6_000L, dao.rows[1].timeRead)
        assertTrue(dao.rows[1].completed)
    }

    @Test
    fun `given negative sessionDurationMs when upsertDailyRead then clamps duration to zero`() =
        runTest {
            // Given
            val dao = FakeReadingHistoryStatDao()

            // When: negative duration on insert
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Ch. 1",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 1_000L,
                sessionDurationMs = -5_000L,
                completed = false,
            )
            // Negative duration on update
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Ch. 1",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 2_000L,
                sessionDurationMs = -2_000L,
                completed = false,
            )

            // Then
            assertEquals(0L, dao.rows.single().timeRead)
        }

    @Test
    fun `given non-positive firstReadAt when upsertDailyRead then resolves positive readAt`() =
        runTest {
            // Given
            val dao = FakeReadingHistoryStatDao()
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Ch. 1",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 0L,
                sessionDurationMs = 1_000L,
                completed = false,
            )

            // When
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 1f,
                chapterName = "Ch. 1",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 5_000L,
                sessionDurationMs = 1_000L,
                completed = false,
            )

            // Then
            assertEquals(5_000L, dao.rows.single().firstReadAt)
        }
}
