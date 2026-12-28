package org.nekomanga.data.database.repository

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga

data class ReadingHistoryStat(
    val id: Long,
    val mangaUrl: String,
    val mangaId: Long?,
    val mangaTitle: String,
    val chapterUrl: String,
    val chapterId: Long?,
    val chapterNumber: Float,
    val chapterName: String,
    val scanlator: String?,
    val readDate: String,
    val firstReadAt: Long,
    val lastReadAt: Long,
    val timeRead: Long,
    val completed: Boolean,
    val hiddenFromFeed: Boolean,
)

/**
 * Per-manga reading summary.
 *
 * [distinctChaptersRead] counts distinct chapters marked as completed (`completed = 1`).
 */
data class MangaReadingStatSummary(
    val mangaUrl: String,
    val totalTimeRead: Long,
    val earliestReadAt: Long?,
    val distinctChaptersRead: Int,
)

/**
 * Daily reading summary across all manga.
 *
 * [distinctChaptersOpened] counts any chapter opened on [readDate], regardless of completion. By
 * contrast, [MangaReadingStatSummary.distinctChaptersRead] counts only completed chapters
 * (`completed = 1`).
 */
data class DailyReadingStatSummary(
    val readDate: String,
    val distinctChaptersOpened: Int,
    val totalTimeRead: Long,
)

data class MangaReadDateBounds(
    val earliestReadAt: Long?,
    val latestReadAt: Long?,
    val hasCompletedChapter: Boolean = false,
) {
    companion object {
        val EMPTY =
            MangaReadDateBounds(
                earliestReadAt = null,
                latestReadAt = null,
                hasCompletedChapter = false,
            )
    }
}

/**
 * History Feed row combining a durable reading stat with optional live manga and chapter models.
 */
data class ReadingHistoryStatFeedItem(
    val stat: ReadingHistoryStat,
    val manga: Manga?,
    val chapter: Chapter?,
)

interface ReadingHistoryStatRepository {

    suspend fun recordReadingSession(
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
    )

    suspend fun getTotalReadDuration(): Long

    suspend fun getPerMangaSummaryByUrls(
        mangaUrls: List<String>,
    ): Map<String, MangaReadingStatSummary>

    suspend fun getDateBoundsForMangaUrl(mangaUrl: String): MangaReadDateBounds?

    suspend fun getStatsForMangaUrl(mangaUrl: String): List<ReadingHistoryStat>

    suspend fun getDailySummary(startDate: String, endDate: String): List<DailyReadingStatSummary>

    suspend fun deleteAllReadingStats()

    suspend fun getAllStats(): List<ReadingHistoryStat>

    suspend fun upsertRestoredStats(stats: List<ReadingHistoryStat>)

    suspend fun hideAllFromFeed()

    suspend fun hideMangaFromFeed(mangaUrl: String)

    suspend fun hideChapterFromFeed(chapterUrl: String)

    suspend fun getFeedHistoryUngrouped(
        search: String,
        offset: Int,
        limit: Int,
    ): List<ReadingHistoryStatFeedItem>

    suspend fun getFeedRecentMangaUrls(
        search: String,
        offset: Int,
        limit: Int,
    ): List<String>

    suspend fun getFeedHistoryForMangaUrls(
        mangaUrls: List<String>,
    ): List<ReadingHistoryStatFeedItem>
}
