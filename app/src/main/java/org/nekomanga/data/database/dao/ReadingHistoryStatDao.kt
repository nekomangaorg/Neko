package org.nekomanga.data.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import org.nekomanga.data.database.entity.ChapterEntity
import org.nekomanga.data.database.entity.MangaEntity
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

/** Projection row joining a reading stat with optional live manga and chapter entities. */
data class ReadingHistoryStatFeedRow(
    @Embedded(prefix = "stat_") val stat: ReadingHistoryStatEntity,
    @Embedded(prefix = "manga_") val manga: MangaEntity?,
    @Embedded(prefix = "chapter_") val chapter: ChapterEntity?,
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

    @Query("SELECT * FROM reading_history_stats ORDER BY last_read_at DESC")
    suspend fun getAllStats(): List<ReadingHistoryStatEntity>

    /**
     * Inserts or merges restored reading stats idempotently inside a transaction.
     *
     * Skips rows with a blank manga URL, chapter URL, or read date.
     */
    @Transaction
    suspend fun upsertRestoredStats(stats: List<ReadingHistoryStatEntity>) {
        stats.forEach { incoming ->
            if (
                incoming.mangaUrl.isBlank() ||
                    incoming.chapterUrl.isBlank() ||
                    incoming.readDate.isBlank()
            ) {
                return@forEach
            }
            val safeFirstReadAt = incoming.firstReadAt.coerceAtLeast(0L)
            val safeLastReadAt = incoming.lastReadAt.coerceAtLeast(0L)
            val safeTimeRead = incoming.timeRead.coerceAtLeast(0L)
            val existing = getByChapterUrlAndDate(incoming.chapterUrl, incoming.readDate)
            if (existing == null) {
                insert(
                    incoming.copy(
                        id = 0L,
                        firstReadAt = safeFirstReadAt,
                        lastReadAt = safeLastReadAt,
                        timeRead = safeTimeRead,
                    ),
                )
            } else {
                val resolvedFirstReadAt =
                    when {
                        existing.firstReadAt <= 0L -> safeFirstReadAt
                        safeFirstReadAt <= 0L -> existing.firstReadAt
                        else -> minOf(existing.firstReadAt, safeFirstReadAt)
                    }
                val resolvedChapterNumber =
                    if (incoming.chapterNumber >= 0f) {
                        incoming.chapterNumber
                    } else {
                        existing.chapterNumber
                    }
                update(
                    existing.copy(
                        mangaUrl = incoming.mangaUrl.ifBlank { existing.mangaUrl },
                        mangaId = incoming.mangaId ?: existing.mangaId,
                        mangaTitle = incoming.mangaTitle.ifBlank { existing.mangaTitle },
                        chapterId = incoming.chapterId ?: existing.chapterId,
                        chapterNumber = resolvedChapterNumber,
                        chapterName = incoming.chapterName.ifBlank { existing.chapterName },
                        scanlator = incoming.scanlator ?: existing.scanlator,
                        firstReadAt = resolvedFirstReadAt,
                        lastReadAt = maxOf(existing.lastReadAt, safeLastReadAt),
                        timeRead = maxOf(existing.timeRead, safeTimeRead),
                        completed = existing.completed || incoming.completed,
                        hiddenFromFeed = existing.hiddenFromFeed && incoming.hiddenFromFeed,
                    ),
                )
            }
        }
    }

    @Query("UPDATE reading_history_stats SET hidden_from_feed = 1 WHERE hidden_from_feed = 0")
    suspend fun hideAllFromFeed()

    @Query("UPDATE reading_history_stats SET hidden_from_feed = 1 WHERE manga_url = :mangaUrl")
    suspend fun hideMangaFromFeed(mangaUrl: String)

    @Query("UPDATE reading_history_stats SET hidden_from_feed = 1 WHERE chapter_url = :chapterUrl")
    suspend fun hideChapterFromFeed(chapterUrl: String)

    @Query(
        """
        SELECT s.id AS stat_id, s.manga_url AS stat_manga_url, s.manga_id AS stat_manga_id,
               s.manga_title AS stat_manga_title, s.chapter_url AS stat_chapter_url,
               s.chapter_id AS stat_chapter_id, s.chapter_number AS stat_chapter_number,
               s.chapter_name AS stat_chapter_name, s.scanlator AS stat_scanlator,
               s.read_date AS stat_read_date, s.first_read_at AS stat_first_read_at,
               s.last_read_at AS stat_last_read_at, s.time_read AS stat_time_read,
               s.completed AS stat_completed, s.hidden_from_feed AS stat_hidden_from_feed,
               m.id AS manga_id, m.source AS manga_source, m.url AS manga_url,
               m.artist AS manga_artist, m.author AS manga_author,
               m.description AS manga_description, m.genre AS manga_genre,
               m.title AS manga_title, m.status AS manga_status,
               m.thumbnail_url AS manga_thumbnail_url, m.favorite AS manga_favorite,
               m.last_update AS manga_last_update, m.next_update AS manga_next_update,
               m.date_added AS manga_date_added, m.initialized AS manga_initialized,
               m.viewer AS manga_viewer, m.chapter_flags AS manga_chapter_flags,
               m.lang_flag AS manga_lang_flag, m.follow_status AS manga_follow_status,
               m.anilist_id AS manga_anilist_id, m.kitsu_id AS manga_kitsu_id,
               m.my_anime_list_id AS manga_my_anime_list_id,
               m.manga_updates_id AS manga_manga_updates_id,
               m.anime_planet_id AS manga_anime_planet_id, m.other_urls AS manga_other_urls,
               m.scanlator_filter_flag AS manga_scanlator_filter_flag,
               m.missing_chapters AS manga_missing_chapters, m.rating AS manga_rating,
               m.users AS manga_users, m.thread_id AS manga_thread_id,
               m.replies_count AS manga_replies_count, m.merge_manga_url AS manga_merge_manga_url,
               m.manga_last_volume AS manga_manga_last_volume,
               m.manga_last_chapter AS manga_manga_last_chapter,
               m.merge_manga_image_url AS manga_merge_manga_image_url,
               m.alt_titles AS manga_alt_titles, m.user_cover AS manga_user_cover,
               m.user_title AS manga_user_title,
               m.language_filter_flag AS manga_language_filter_flag,
               m.dynamic_cover AS manga_dynamic_cover,
               c.id AS chapter_id, c.manga_id AS chapter_manga_id, c.url AS chapter_url,
               c.name AS chapter_name, c.chapter_txt AS chapter_chapter_txt,
               c.chapter_title AS chapter_chapter_title, c.vol AS chapter_vol,
               c.scanlator AS chapter_scanlator, c.uploader AS chapter_uploader,
               c.unavailable AS chapter_unavailable, c.read AS chapter_read,
               c.bookmark AS chapter_bookmark, c.last_page_read AS chapter_last_page_read,
               c.pages_left AS chapter_pages_left, c.chapter_number AS chapter_chapter_number,
               c.source_order AS chapter_source_order, c.smart_order AS chapter_smart_order,
               c.date_fetch AS chapter_date_fetch, c.date_upload AS chapter_date_upload,
               c.mangadex_chapter_id AS chapter_mangadex_chapter_id,
               c.language AS chapter_language
        FROM reading_history_stats s
        LEFT JOIN manga m ON m.id = (
            SELECT m2.id FROM manga m2
            WHERE m2.url = s.manga_url
            ORDER BY m2.favorite DESC, m2.id ASC
            LIMIT 1
        )
        LEFT JOIN chapters c ON c.id = (
            SELECT c2.id FROM chapters c2
            WHERE c2.manga_id = m.id AND c2.url = s.chapter_url
            ORDER BY c2.id ASC
            LIMIT 1
        )
        WHERE s.hidden_from_feed = 0
          AND s.last_read_at > 0
          AND (:search = '' OR LOWER(COALESCE(m.user_title, '')) LIKE '%' || LOWER(:search) || '%' ESCAPE '\' OR LOWER(COALESCE(m.title, '')) LIKE '%' || LOWER(:search) || '%' ESCAPE '\' OR LOWER(s.manga_title) LIKE '%' || LOWER(:search) || '%' ESCAPE '\')
        ORDER BY s.last_read_at DESC, s.id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getFeedHistoryUngrouped(
        search: String,
        offset: Int,
        limit: Int,
    ): List<ReadingHistoryStatFeedRow>

    @Query(
        """
        SELECT s.manga_url
        FROM reading_history_stats s
        LEFT JOIN manga m ON m.id = (
            SELECT m2.id FROM manga m2
            WHERE m2.url = s.manga_url
            ORDER BY m2.favorite DESC, m2.id ASC
            LIMIT 1
        )
        WHERE s.hidden_from_feed = 0
          AND s.last_read_at > 0
          AND (:search = '' OR LOWER(COALESCE(m.user_title, '')) LIKE '%' || LOWER(:search) || '%' ESCAPE '\' OR LOWER(COALESCE(m.title, '')) LIKE '%' || LOWER(:search) || '%' ESCAPE '\' OR LOWER(s.manga_title) LIKE '%' || LOWER(:search) || '%' ESCAPE '\')
        GROUP BY s.manga_url
        ORDER BY MAX(s.last_read_at) DESC, s.manga_url ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getFeedRecentMangaUrls(
        search: String,
        offset: Int,
        limit: Int,
    ): List<String>

    @Query(
        """
        SELECT s.id AS stat_id, s.manga_url AS stat_manga_url, s.manga_id AS stat_manga_id,
               s.manga_title AS stat_manga_title, s.chapter_url AS stat_chapter_url,
               s.chapter_id AS stat_chapter_id, s.chapter_number AS stat_chapter_number,
               s.chapter_name AS stat_chapter_name, s.scanlator AS stat_scanlator,
               s.read_date AS stat_read_date, s.first_read_at AS stat_first_read_at,
               s.last_read_at AS stat_last_read_at, s.time_read AS stat_time_read,
               s.completed AS stat_completed, s.hidden_from_feed AS stat_hidden_from_feed,
               m.id AS manga_id, m.source AS manga_source, m.url AS manga_url,
               m.artist AS manga_artist, m.author AS manga_author,
               m.description AS manga_description, m.genre AS manga_genre,
               m.title AS manga_title, m.status AS manga_status,
               m.thumbnail_url AS manga_thumbnail_url, m.favorite AS manga_favorite,
               m.last_update AS manga_last_update, m.next_update AS manga_next_update,
               m.date_added AS manga_date_added, m.initialized AS manga_initialized,
               m.viewer AS manga_viewer, m.chapter_flags AS manga_chapter_flags,
               m.lang_flag AS manga_lang_flag, m.follow_status AS manga_follow_status,
               m.anilist_id AS manga_anilist_id, m.kitsu_id AS manga_kitsu_id,
               m.my_anime_list_id AS manga_my_anime_list_id,
               m.manga_updates_id AS manga_manga_updates_id,
               m.anime_planet_id AS manga_anime_planet_id, m.other_urls AS manga_other_urls,
               m.scanlator_filter_flag AS manga_scanlator_filter_flag,
               m.missing_chapters AS manga_missing_chapters, m.rating AS manga_rating,
               m.users AS manga_users, m.thread_id AS manga_thread_id,
               m.replies_count AS manga_replies_count, m.merge_manga_url AS manga_merge_manga_url,
               m.manga_last_volume AS manga_manga_last_volume,
               m.manga_last_chapter AS manga_manga_last_chapter,
               m.merge_manga_image_url AS manga_merge_manga_image_url,
               m.alt_titles AS manga_alt_titles, m.user_cover AS manga_user_cover,
               m.user_title AS manga_user_title,
               m.language_filter_flag AS manga_language_filter_flag,
               m.dynamic_cover AS manga_dynamic_cover,
               c.id AS chapter_id, c.manga_id AS chapter_manga_id, c.url AS chapter_url,
               c.name AS chapter_name, c.chapter_txt AS chapter_chapter_txt,
               c.chapter_title AS chapter_chapter_title, c.vol AS chapter_vol,
               c.scanlator AS chapter_scanlator, c.uploader AS chapter_uploader,
               c.unavailable AS chapter_unavailable, c.read AS chapter_read,
               c.bookmark AS chapter_bookmark, c.last_page_read AS chapter_last_page_read,
               c.pages_left AS chapter_pages_left, c.chapter_number AS chapter_chapter_number,
               c.source_order AS chapter_source_order, c.smart_order AS chapter_smart_order,
               c.date_fetch AS chapter_date_fetch, c.date_upload AS chapter_date_upload,
               c.mangadex_chapter_id AS chapter_mangadex_chapter_id,
               c.language AS chapter_language
        FROM reading_history_stats s
        LEFT JOIN manga m ON m.id = (
            SELECT m2.id FROM manga m2
            WHERE m2.url = s.manga_url
            ORDER BY m2.favorite DESC, m2.id ASC
            LIMIT 1
        )
        LEFT JOIN chapters c ON c.id = (
            SELECT c2.id FROM chapters c2
            WHERE c2.manga_id = m.id AND c2.url = s.chapter_url
            ORDER BY c2.id ASC
            LIMIT 1
        )
        WHERE s.hidden_from_feed = 0
          AND s.last_read_at > 0
          AND s.manga_url IN (:mangaUrls)
        ORDER BY s.last_read_at DESC, s.id DESC
        """,
    )
    suspend fun getFeedHistoryForMangaUrls(
        mangaUrls: List<String>,
    ): List<ReadingHistoryStatFeedRow>
}
