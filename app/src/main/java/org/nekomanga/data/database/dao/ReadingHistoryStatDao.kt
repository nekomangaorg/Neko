package org.nekomanga.data.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import org.nekomanga.data.database.entity.ReadingHistoryStatEntity

data class MangaReadingStatSummaryTuple(
    @ColumnInfo(name = "manga_url") val mangaUrl: String,
    @ColumnInfo(name = "total_time_read") val totalTimeRead: Long,
    @ColumnInfo(name = "earliest_read_at") val earliestReadAt: Long?,
    @ColumnInfo(name = "distinct_chapters_read") val distinctChaptersRead: Int,
)

/**
 * Daily reading summary row.
 *
 * [distinctChaptersOpened] counts every chapter opened on [readDate], regardless of completion. By
 * contrast, [MangaReadingStatSummaryTuple.distinctChaptersRead] counts only completed chapters
 * (`completed = 1`).
 */
data class DailyReadingStatSummaryTuple(
    @ColumnInfo(name = "read_date") val readDate: String,
    @ColumnInfo(name = "distinct_chapters_opened") val distinctChaptersOpened: Int,
    @ColumnInfo(name = "total_time_read") val totalTimeRead: Long,
)

data class MangaReadDateBoundsTuple(
    @ColumnInfo(name = "earliest_read_at") val earliestReadAt: Long?,
    @ColumnInfo(name = "latest_read_at") val latestReadAt: Long?,
    @ColumnInfo(name = "has_completed_chapter") val hasCompletedChapter: Boolean,
)

@Dao
interface ReadingHistoryStatDao {

    @Query(
        """
        SELECT * FROM reading_history_stats
        WHERE chapter_url = :chapterUrl AND read_date = :readDate
        LIMIT 1
        """,
    )
    suspend fun getByChapterUrlAndDate(
        chapterUrl: String,
        readDate: String,
    ): ReadingHistoryStatEntity?

    @Insert suspend fun insert(stat: ReadingHistoryStatEntity): Long

    @Update suspend fun update(stat: ReadingHistoryStatEntity)

    /**
     * Inserts or updates one daily chapter bucket inside a transaction.
     *
     * Uses read-modify-write instead of SQLite 3.24+ UPSERT syntax so all supported Android API
     * levels behave identically.
     */
    @Transaction
    suspend fun upsertDailyRead(
        mangaUrl: String,
        mangaId: Long?,
        mangaTitle: String,
        chapterUrl: String,
        chapterId: Long?,
        chapterNumber: Float,
        chapterName: String,
        scanlator: String?,
        readDate: String,
        readAt: Long,
        sessionDurationMs: Long,
        completed: Boolean,
    ) {
        val safeDuration = sessionDurationMs.coerceAtLeast(0L)
        val existing = getByChapterUrlAndDate(chapterUrl, readDate)
        if (existing == null) {
            insert(
                ReadingHistoryStatEntity(
                    mangaUrl = mangaUrl,
                    mangaId = mangaId,
                    mangaTitle = mangaTitle,
                    chapterUrl = chapterUrl,
                    chapterId = chapterId,
                    chapterNumber = chapterNumber,
                    chapterName = chapterName,
                    scanlator = scanlator,
                    readDate = readDate,
                    firstReadAt = readAt,
                    lastReadAt = readAt,
                    timeRead = safeDuration,
                    completed = completed,
                    hiddenFromFeed = false,
                ),
            )
        } else {
            val resolvedFirstReadAt =
                when {
                    existing.firstReadAt <= 0L -> readAt
                    readAt <= 0L -> existing.firstReadAt
                    else -> minOf(existing.firstReadAt, readAt)
                }
            update(
                existing.copy(
                    mangaUrl = mangaUrl,
                    mangaId = mangaId ?: existing.mangaId,
                    mangaTitle = mangaTitle.ifBlank { existing.mangaTitle },
                    chapterId = chapterId ?: existing.chapterId,
                    chapterNumber = chapterNumber,
                    chapterName = chapterName.ifBlank { existing.chapterName },
                    scanlator = scanlator ?: existing.scanlator,
                    firstReadAt = resolvedFirstReadAt,
                    lastReadAt = maxOf(existing.lastReadAt, readAt),
                    timeRead = existing.timeRead + safeDuration,
                    completed = existing.completed || completed,
                    hiddenFromFeed = false,
                ),
            )
        }
    }

    @Query("SELECT COALESCE(SUM(time_read), 0) FROM reading_history_stats")
    suspend fun getTotalReadDuration(): Long

    @Query(
        """
        SELECT manga_url,
               COALESCE(SUM(time_read), 0) AS total_time_read,
               MIN(CASE WHEN first_read_at > 0 THEN first_read_at END) AS earliest_read_at,
               COUNT(DISTINCT CASE WHEN completed = 1 THEN chapter_url END) AS distinct_chapters_read
        FROM reading_history_stats
        WHERE manga_url IN (:mangaUrls)
        GROUP BY manga_url
        """,
    )
    suspend fun getPerMangaSummaryByUrls(
        mangaUrls: List<String>,
    ): List<MangaReadingStatSummaryTuple>

    @Query(
        """
        SELECT MIN(CASE WHEN first_read_at > 0 THEN first_read_at END) AS earliest_read_at,
               MAX(CASE WHEN last_read_at > 0 THEN last_read_at END) AS latest_read_at,
               COALESCE(MAX(CASE WHEN completed = 1 THEN 1 ELSE 0 END), 0) AS has_completed_chapter
        FROM reading_history_stats
        WHERE manga_url = :mangaUrl
        """,
    )
    suspend fun getDateBoundsForMangaUrl(mangaUrl: String): MangaReadDateBoundsTuple?

    @Query(
        """
        SELECT * FROM reading_history_stats
        WHERE manga_url = :mangaUrl
        ORDER BY last_read_at DESC
        """,
    )
    suspend fun getStatsForMangaUrl(mangaUrl: String): List<ReadingHistoryStatEntity>

    @Query(
        """
        SELECT read_date,
               COUNT(DISTINCT chapter_url) AS distinct_chapters_opened,
               COALESCE(SUM(time_read), 0) AS total_time_read
        FROM reading_history_stats
        WHERE read_date >= :startDate AND read_date <= :endDate
        GROUP BY read_date
        ORDER BY read_date ASC
        """,
    )
    suspend fun getDailySummary(
        startDate: String,
        endDate: String,
    ): List<DailyReadingStatSummaryTuple>

    @Query("DELETE FROM reading_history_stats") suspend fun deleteAllReadingStats()
}
