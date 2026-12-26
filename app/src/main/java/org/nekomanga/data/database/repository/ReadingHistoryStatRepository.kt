package org.nekomanga.data.database.repository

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

data class MangaReadingStatSummary(
    val mangaUrl: String,
    val totalTimeRead: Long,
    val earliestReadAt: Long?,
    val distinctChaptersRead: Int,
)

data class DailyReadingStatSummary(
    val readDate: String,
    val distinctChaptersRead: Int,
    val totalTimeRead: Long,
)

data class MangaReadDateBounds(
    val earliestReadAt: Long?,
    val latestReadAt: Long?,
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
}
