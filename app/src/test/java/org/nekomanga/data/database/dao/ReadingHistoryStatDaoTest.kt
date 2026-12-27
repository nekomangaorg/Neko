package org.nekomanga.data.database.dao

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.entity.ChapterEntity
import org.nekomanga.data.database.entity.HistoryEntity
import org.nekomanga.data.database.entity.MangaEntity
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReadingHistoryStatDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: ReadingHistoryStatDao

    @Before
    fun setup() {
        db =
            Room.inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    AppDatabase::class.java,
                )
                .allowMainThreadQueries()
                .build()
        dao = db.readingHistoryStatDao()
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) {
            db.close()
        }
    }

    @Test
    fun `given same-day flushes when upsertDailyRead then accumulates duration and preserves bounds and names`() =
        runTest {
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
            val rows = dao.getStatsForMangaUrl("/manga/1")
            assertEquals(1, rows.size)
            val row = rows.single()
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
            val row = dao.getByChapterUrlAndDate("/chapter/1", "2026-12-25")
            assertNotNull(row)
            assertEquals("Snapshot Manga", row?.mangaTitle)
            assertEquals("Snapshot Chapter", row?.chapterName)
        }

    @Test
    fun `given next-day flush when upsertDailyRead then inserts second row`() = runTest {
        // Given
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
        val rows = dao.getStatsForMangaUrl("/manga/1").sortedBy { it.readDate }
        assertEquals(2, rows.size)
        assertEquals(4_000L, rows[0].timeRead)
        assertFalse(rows[0].completed)
        assertEquals(6_000L, rows[1].timeRead)
        assertTrue(rows[1].completed)
    }

    @Test
    fun `given negative sessionDurationMs when upsertDailyRead then clamps duration to zero`() =
        runTest {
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
            val row = dao.getStatsForMangaUrl("/manga/1").single()
            assertEquals(0L, row.timeRead)
        }

    @Test
    fun `given non-positive firstReadAt when upsertDailyRead then resolves positive readAt`() =
        runTest {
            // Given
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
            val row = dao.getStatsForMangaUrl("/manga/1").single()
            assertEquals(5_000L, row.firstReadAt)
        }

    @Test
    fun `given uncompleted and completed chapters when getPerMangaSummaryByUrls then counts only distinct completed chapters and sums time`() =
        runTest {
            // Given: 5 uncompleted opens + 2 completed chapters (plus duplicate completed day)
            for (i in 1..5) {
                dao.upsertDailyRead(
                    mangaUrl = "/manga/1",
                    mangaId = 1L,
                    mangaTitle = "Manga 1",
                    chapterUrl = "/chapter/uncompleted-$i",
                    chapterId = i.toLong(),
                    chapterNumber = i.toFloat(),
                    chapterName = "Ch $i",
                    scanlator = null,
                    readDate = "2026-12-20",
                    readAt = (1_000 + i * 100).toLong(),
                    sessionDurationMs = 1_000L,
                    completed = false,
                )
            }
            // Non-positive first_read_at must be ignored when computing earliest positive timestamp
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/chapter/completed-1",
                chapterId = 101L,
                chapterNumber = 10f,
                chapterName = "Ch 10",
                scanlator = null,
                readDate = "2026-12-21",
                readAt = 0L,
                sessionDurationMs = 2_000L,
                completed = true,
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/chapter/completed-1",
                chapterId = 101L,
                chapterNumber = 10f,
                chapterName = "Ch 10",
                scanlator = null,
                readDate = "2026-12-22",
                readAt = 900L,
                sessionDurationMs = 3_000L,
                completed = true,
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/chapter/completed-2",
                chapterId = 102L,
                chapterNumber = 11f,
                chapterName = "Ch 11",
                scanlator = null,
                readDate = "2026-12-22",
                readAt = 5_000L,
                sessionDurationMs = 4_000L,
                completed = true,
            )

            // When
            val summaries = dao.getPerMangaSummaryByUrls(listOf("/manga/1", "/manga/missing"))

            // Then
            assertEquals(1, summaries.size)
            val summary = summaries.single()
            assertEquals("/manga/1", summary.mangaUrl)
            assertEquals(2, summary.distinctChaptersRead)
            assertEquals(14_000L, summary.totalTimeRead)
            assertEquals(900L, summary.earliestReadAt)
        }

    @Test
    fun `given positive and non-positive timestamps when getDateBoundsForMangaUrl then returns positive bounds or nulls`() =
        runTest {
            // Given: no rows yet
            val emptyBounds = dao.getDateBoundsForMangaUrl("/manga/empty")
            assertNull(emptyBounds?.earliestReadAt)
            assertNull(emptyBounds?.latestReadAt)

            // Given: only non-positive timestamps
            dao.upsertDailyRead(
                mangaUrl = "/manga/zero",
                mangaId = 2L,
                mangaTitle = "Zero Manga",
                chapterUrl = "/chapter/zero",
                chapterId = 20L,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-20",
                readAt = 0L,
                sessionDurationMs = 500L,
                completed = false,
            )
            val zeroBounds = dao.getDateBoundsForMangaUrl("/manga/zero")
            assertNull(zeroBounds?.earliestReadAt)
            assertNull(zeroBounds?.latestReadAt)

            // Given: mix of non-positive and positive timestamps
            dao.upsertDailyRead(
                mangaUrl = "/manga/bounds",
                mangaId = 3L,
                mangaTitle = "Bounds Manga",
                chapterUrl = "/chapter/b1",
                chapterId = 30L,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-20",
                readAt = -100L,
                sessionDurationMs = 500L,
                completed = false,
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/bounds",
                mangaId = 3L,
                mangaTitle = "Bounds Manga",
                chapterUrl = "/chapter/b2",
                chapterId = 31L,
                chapterNumber = 2f,
                chapterName = "Ch 2",
                scanlator = null,
                readDate = "2026-12-21",
                readAt = 2_000L,
                sessionDurationMs = 1_000L,
                completed = true,
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/bounds",
                mangaId = 3L,
                mangaTitle = "Bounds Manga",
                chapterUrl = "/chapter/b3",
                chapterId = 32L,
                chapterNumber = 3f,
                chapterName = "Ch 3",
                scanlator = null,
                readDate = "2026-12-22",
                readAt = 8_500L,
                sessionDurationMs = 1_000L,
                completed = true,
            )

            // When
            val bounds = dao.getDateBoundsForMangaUrl("/manga/bounds")

            // Then
            assertEquals(2_000L, bounds?.earliestReadAt)
            assertEquals(8_500L, bounds?.latestReadAt)
            assertTrue(bounds?.hasCompletedChapter == true)
        }

    @Test
    fun `given completed flag transitions when getDateBoundsForMangaUrl then hasCompletedChapter reflects any completed row`() =
        runTest {
            // Given: only uncompleted rows exist
            dao.upsertDailyRead(
                mangaUrl = "/manga/peek",
                mangaId = 4L,
                mangaTitle = "Peek Manga",
                chapterUrl = "/chapter/p1",
                chapterId = 40L,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-20",
                readAt = 3_000L,
                sessionDurationMs = 1_000L,
                completed = false,
            )

            // When
            val uncompletedBounds = dao.getDateBoundsForMangaUrl("/manga/peek")

            // Then
            assertEquals(3_000L, uncompletedBounds?.earliestReadAt)
            assertEquals(3_000L, uncompletedBounds?.latestReadAt)
            assertFalse(uncompletedBounds?.hasCompletedChapter ?: true)

            // Given: a completed row is added
            dao.upsertDailyRead(
                mangaUrl = "/manga/peek",
                mangaId = 4L,
                mangaTitle = "Peek Manga",
                chapterUrl = "/chapter/p2",
                chapterId = 41L,
                chapterNumber = 2f,
                chapterName = "Ch 2",
                scanlator = null,
                readDate = "2026-12-21",
                readAt = 6_000L,
                sessionDurationMs = 2_000L,
                completed = true,
            )

            // When
            val completedBounds = dao.getDateBoundsForMangaUrl("/manga/peek")

            // Then
            assertEquals(3_000L, completedBounds?.earliestReadAt)
            assertEquals(6_000L, completedBounds?.latestReadAt)
            assertTrue(completedBounds?.hasCompletedChapter == true)
        }

    @Test
    fun `given reads across dates when getDailySummary then groups within inclusive bounds`() =
        runTest {
            // Given: before range
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/ch/1",
                chapterId = 1L,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-19",
                readAt = 1_000L,
                sessionDurationMs = 9_999L,
                completed = true,
            )
            // Start boundary: two different chapters
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/ch/2",
                chapterId = 2L,
                chapterNumber = 2f,
                chapterName = "Ch 2",
                scanlator = null,
                readDate = "2026-12-20",
                readAt = 2_000L,
                sessionDurationMs = 3_000L,
                completed = false,
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/ch/3",
                chapterId = 3L,
                chapterNumber = 3f,
                chapterName = "Ch 3",
                scanlator = null,
                readDate = "2026-12-20",
                readAt = 2_500L,
                sessionDurationMs = 4_000L,
                completed = true,
            )
            // End boundary: same chapter flushed twice -> distinctChaptersOpened == 1
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/ch/4",
                chapterId = 4L,
                chapterNumber = 4f,
                chapterName = "Ch 4",
                scanlator = null,
                readDate = "2026-12-22",
                readAt = 3_000L,
                sessionDurationMs = 2_000L,
                completed = false,
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/ch/4",
                chapterId = 4L,
                chapterNumber = 4f,
                chapterName = "Ch 4",
                scanlator = null,
                readDate = "2026-12-22",
                readAt = 3_500L,
                sessionDurationMs = 1_500L,
                completed = true,
            )
            // After range
            dao.upsertDailyRead(
                mangaUrl = "/manga/1",
                mangaId = 1L,
                mangaTitle = "Manga 1",
                chapterUrl = "/ch/5",
                chapterId = 5L,
                chapterNumber = 5f,
                chapterName = "Ch 5",
                scanlator = null,
                readDate = "2026-12-23",
                readAt = 4_000L,
                sessionDurationMs = 8_000L,
                completed = true,
            )

            // When
            val daily = dao.getDailySummary(startDate = "2026-12-20", endDate = "2026-12-22")

            // Then
            assertEquals(2, daily.size)
            assertEquals(DailyReadingStatSummaryTuple("2026-12-20", 2, 7_000L), daily[0])
            assertEquals(DailyReadingStatSummaryTuple("2026-12-22", 1, 3_500L), daily[1])
        }

    @Test
    fun `given chapter or manga deletion when foreign keys cascade then history deletes while reading_history_stats survives`() =
        runTest {
            // Given: manga 1 + chapter 1 + history 1 + stat 1 (chapter deletion test)
            val mangaDao = db.mangaDao()
            val chapterDao = db.chapterDao()
            val historyDao = db.historyDao()

            val manga1Id =
                mangaDao.insertManga(createMangaEntity(url = "/manga/del-ch", title = "Del Ch"))
            val chapter1 =
                createChapterEntity(mangaId = manga1Id, url = "/ch/del-ch-1", name = "Ch 1")
            val chapter1Id = chapterDao.insertChapter(chapter1)
            historyDao.insertHistory(
                HistoryEntity(chapterId = chapter1Id, lastRead = 10_000L, timeRead = 5_000L),
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/del-ch",
                mangaId = manga1Id,
                mangaTitle = "Del Ch",
                chapterUrl = "/ch/del-ch-1",
                chapterId = chapter1Id,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 10_000L,
                sessionDurationMs = 5_000L,
                completed = true,
            )

            // When: delete chapter
            chapterDao.deleteChapter(chapter1.copy(id = chapter1Id))

            // Then: history cascades away, stat survives
            assertNull(historyDao.getHistoryByChapterId(chapter1Id))
            assertEquals(1, dao.getStatsForMangaUrl("/manga/del-ch").size)

            // Given: manga 2 + chapter 2 + history 2 + stat 2 (manga deletion test)
            val manga2 = createMangaEntity(url = "/manga/del-mg", title = "Del Mg")
            val manga2Id = mangaDao.insertManga(manga2)
            val chapter2Id =
                chapterDao.insertChapter(
                    createChapterEntity(mangaId = manga2Id, url = "/ch/del-mg-1", name = "Ch 1"),
                )
            historyDao.insertHistory(
                HistoryEntity(chapterId = chapter2Id, lastRead = 20_000L, timeRead = 7_000L),
            )
            dao.upsertDailyRead(
                mangaUrl = "/manga/del-mg",
                mangaId = manga2Id,
                mangaTitle = "Del Mg",
                chapterUrl = "/ch/del-mg-1",
                chapterId = chapter2Id,
                chapterNumber = 1f,
                chapterName = "Ch 1",
                scanlator = null,
                readDate = "2026-12-25",
                readAt = 20_000L,
                sessionDurationMs = 7_000L,
                completed = true,
            )

            // When: delete manga
            mangaDao.deleteManga(manga2.copy(id = manga2Id))

            // Then: history and chapter cascade away, stat survives
            assertNull(historyDao.getHistoryByChapterId(chapter2Id))
            assertNull(chapterDao.getChapterById(chapter2Id))
            assertEquals(1, dao.getStatsForMangaUrl("/manga/del-mg").size)
        }

    private fun createMangaEntity(url: String, title: String): MangaEntity {
        return MangaEntity(
            source = 1L,
            url = url,
            artist = null,
            author = null,
            description = null,
            genre = null,
            title = title,
            status = 0,
            thumbnailUrl = null,
            favorite = true,
            lastUpdate = null,
            nextUpdate = null,
            dateAdded = null,
            initialized = true,
            viewerFlags = 0,
            chapterFlags = 0,
            langFlag = null,
            followStatus = FollowStatus.UNFOLLOWED,
            anilistId = null,
            kitsuId = null,
            myAnimeListId = null,
            mangaUpdatesId = null,
            animePlanetId = null,
            otherUrls = null,
            filteredScanlators = null,
            missingChapters = null,
            rating = null,
            users = null,
            threadId = null,
            repliesCount = null,
            mergeMangaUrl = null,
            lastVolumeNumber = null,
            lastChapterNumber = null,
            mergeMangaImageUrl = null,
            altTitles = null,
            userCover = null,
            userTitle = null,
            filteredLanguage = null,
            dynamicCover = null,
        )
    }

    private fun createChapterEntity(mangaId: Long, url: String, name: String): ChapterEntity {
        return ChapterEntity(
            mangaId = mangaId,
            url = url,
            name = name,
            chapterTxt = "",
            chapterTitle = "",
            vol = "",
            scanlator = null,
            uploader = null,
            isUnavailable = false,
            read = true,
            bookmark = false,
            lastPageRead = 0,
            pagesLeft = 0,
            chapterNumber = 1f,
            sourceOrder = 0,
            smartOrder = 0,
            dateFetch = 0L,
            dateUpload = 0L,
            mangadexChapterId = null,
            language = null,
        )
    }
}
