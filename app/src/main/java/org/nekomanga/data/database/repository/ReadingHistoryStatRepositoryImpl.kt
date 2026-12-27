package org.nekomanga.data.database.repository

import org.nekomanga.data.database.dao.DailyReadingStatSummaryTuple
import org.nekomanga.data.database.dao.MangaReadDateBoundsTuple
import org.nekomanga.data.database.dao.MangaReadingStatSummaryTuple
import org.nekomanga.data.database.dao.ReadingHistoryStatDao
import org.nekomanga.data.database.entity.ReadingHistoryStatEntity

class ReadingHistoryStatRepositoryImpl(
    private val readingHistoryStatDao: ReadingHistoryStatDao,
) : ReadingHistoryStatRepository {

    override suspend fun recordReadingSession(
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
        readingHistoryStatDao.upsertDailyRead(
            mangaUrl = mangaUrl,
            mangaId = mangaId,
            mangaTitle = mangaTitle,
            chapterUrl = chapterUrl,
            chapterId = chapterId,
            chapterNumber = chapterNumber,
            chapterName = chapterName,
            scanlator = scanlator,
            readDate = readDate,
            readAt = readAt,
            sessionDurationMs = sessionDurationMs,
            completed = completed,
        )
    }

    override suspend fun getTotalReadDuration(): Long {
        return readingHistoryStatDao.getTotalReadDuration()
    }

    override suspend fun getPerMangaSummaryByUrls(
        mangaUrls: List<String>,
    ): Map<String, MangaReadingStatSummary> {
        val distinctUrls = mangaUrls.distinct()
        if (distinctUrls.isEmpty()) return emptyMap()
        return distinctUrls
            .chunked(SQLITE_BIND_LIMIT)
            .flatMap { chunk -> readingHistoryStatDao.getPerMangaSummaryByUrls(chunk) }
            .associate { it.mangaUrl to it.toModel() }
    }

    override suspend fun getDateBoundsForMangaUrl(mangaUrl: String): MangaReadDateBounds? {
        val bounds = readingHistoryStatDao.getDateBoundsForMangaUrl(mangaUrl) ?: return null
        if (bounds.earliestReadAt == null && bounds.latestReadAt == null) return null
        return bounds.toModel()
    }

    override suspend fun getStatsForMangaUrl(mangaUrl: String): List<ReadingHistoryStat> {
        return readingHistoryStatDao.getStatsForMangaUrl(mangaUrl).map { it.toModel() }
    }

    override suspend fun getDailySummary(
        startDate: String,
        endDate: String,
    ): List<DailyReadingStatSummary> {
        return readingHistoryStatDao.getDailySummary(startDate, endDate).map { it.toModel() }
    }

    override suspend fun deleteAllReadingStats() {
        readingHistoryStatDao.deleteAllReadingStats()
    }

    private fun ReadingHistoryStatEntity.toModel(): ReadingHistoryStat {
        return ReadingHistoryStat(
            id = id,
            mangaUrl = mangaUrl,
            mangaId = mangaId,
            mangaTitle = mangaTitle,
            chapterUrl = chapterUrl,
            chapterId = chapterId,
            chapterNumber = chapterNumber,
            chapterName = chapterName,
            scanlator = scanlator,
            readDate = readDate,
            firstReadAt = firstReadAt,
            lastReadAt = lastReadAt,
            timeRead = timeRead,
            completed = completed,
            hiddenFromFeed = hiddenFromFeed,
        )
    }

    private fun MangaReadingStatSummaryTuple.toModel(): MangaReadingStatSummary {
        return MangaReadingStatSummary(
            mangaUrl = mangaUrl,
            totalTimeRead = totalTimeRead,
            earliestReadAt = earliestReadAt,
            distinctChaptersRead = distinctChaptersRead,
        )
    }

    private fun DailyReadingStatSummaryTuple.toModel(): DailyReadingStatSummary {
        return DailyReadingStatSummary(
            readDate = readDate,
            distinctChaptersOpened = distinctChaptersOpened,
            totalTimeRead = totalTimeRead,
        )
    }

    private fun MangaReadDateBoundsTuple.toModel(): MangaReadDateBounds {
        return MangaReadDateBounds(
            earliestReadAt = earliestReadAt,
            latestReadAt = latestReadAt,
            hasCompletedChapter = hasCompletedChapter,
        )
    }

    companion object {
        private const val SQLITE_BIND_LIMIT = 900
    }
}
