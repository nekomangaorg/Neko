package org.nekomanga.data.database.repository

import org.nekomanga.data.database.dao.DailyReadingStatSummaryTuple
import org.nekomanga.data.database.dao.MangaReadDateBoundsTuple
import org.nekomanga.data.database.dao.MangaReadingStatSummaryTuple
import org.nekomanga.data.database.dao.ReadingHistoryStatDao
import org.nekomanga.data.database.dao.ReadingHistoryStatFeedRow
import org.nekomanga.data.database.entity.ReadingHistoryStatEntity
import org.nekomanga.data.database.mapper.toChapter
import org.nekomanga.data.database.mapper.toManga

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

    override suspend fun getAllStats(): List<ReadingHistoryStat> {
        return readingHistoryStatDao.getAllStats().map { it.toModel() }
    }

    override suspend fun upsertRestoredStats(stats: List<ReadingHistoryStat>) {
        if (stats.isEmpty()) return
        stats.chunked(UPSERT_CHUNK_SIZE).forEach { chunk ->
            readingHistoryStatDao.upsertRestoredStats(chunk.map { it.toEntity() })
        }
    }

    override suspend fun hideAllFromFeed() {
        readingHistoryStatDao.hideAllFromFeed()
    }

    override suspend fun hideMangaFromFeed(mangaUrl: String) {
        readingHistoryStatDao.hideMangaFromFeed(mangaUrl)
    }

    override suspend fun hideChapterFromFeed(chapterUrl: String) {
        readingHistoryStatDao.hideChapterFromFeed(chapterUrl)
    }

    override suspend fun getFeedHistoryUngrouped(
        search: String,
        offset: Int,
        limit: Int,
    ): List<ReadingHistoryStatFeedItem> {
        return readingHistoryStatDao
            .getFeedHistoryUngrouped(
                search = escapeLikeQuery(search),
                offset = offset,
                limit = limit,
            )
            .map { it.toModel() }
    }

    override suspend fun getFeedRecentMangaUrls(
        search: String,
        offset: Int,
        limit: Int,
    ): List<String> {
        return readingHistoryStatDao.getFeedRecentMangaUrls(
            search = escapeLikeQuery(search),
            offset = offset,
            limit = limit,
        )
    }

    override suspend fun getFeedHistoryForMangaUrls(
        mangaUrls: List<String>,
    ): List<ReadingHistoryStatFeedItem> {
        val distinctUrls = mangaUrls.distinct()
        if (distinctUrls.isEmpty()) return emptyList()
        val rows =
            if (distinctUrls.size <= SQLITE_BIND_LIMIT) {
                readingHistoryStatDao.getFeedHistoryForMangaUrls(distinctUrls)
            } else {
                distinctUrls
                    .chunked(SQLITE_BIND_LIMIT)
                    .flatMap { chunk -> readingHistoryStatDao.getFeedHistoryForMangaUrls(chunk) }
                    .sortedByDescending { it.stat.lastReadAt }
            }
        return rows.map { it.toModel() }
    }

    private fun escapeLikeQuery(query: String): String {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    }

    private fun ReadingHistoryStat.toEntity(): ReadingHistoryStatEntity {
        return ReadingHistoryStatEntity(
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

    private fun ReadingHistoryStatFeedRow.toModel(): ReadingHistoryStatFeedItem {
        return ReadingHistoryStatFeedItem(
            stat = stat.toModel(),
            manga = manga?.toManga(),
            chapter = chapter?.toChapter(),
        )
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
        private const val UPSERT_CHUNK_SIZE = 500
    }
}
