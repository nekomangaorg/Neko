package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import org.nekomanga.data.database.repository.ReadingHistoryStat

/** Serializable protobuf record for one daily chapter reading stat bucket. */
@Serializable
data class BackupReadingStat(
    @ProtoNumber(1) val mangaUrl: String,
    @ProtoNumber(2) val mangaTitle: String = "",
    @ProtoNumber(3) val chapterUrl: String,
    @ProtoNumber(4) val chapterNumber: Float = -1f,
    @ProtoNumber(5) val chapterName: String = "",
    @ProtoNumber(6) val scanlator: String? = null,
    @ProtoNumber(7) val readDate: String = "",
    @ProtoNumber(8) val firstReadAt: Long = 0L,
    @ProtoNumber(9) val lastReadAt: Long = 0L,
    @ProtoNumber(10) val timeRead: Long = 0L,
    @ProtoNumber(11) val completed: Boolean = false,
    @ProtoNumber(12) val hiddenFromFeed: Boolean = false,
) {
    fun toReadingHistoryStat(): ReadingHistoryStat {
        return ReadingHistoryStat(
            id = 0L,
            mangaUrl = mangaUrl,
            mangaId = null,
            mangaTitle = mangaTitle,
            chapterUrl = chapterUrl,
            chapterId = null,
            chapterNumber = chapterNumber,
            chapterName = chapterName,
            scanlator = scanlator,
            readDate = readDate,
            firstReadAt = firstReadAt,
            lastReadAt = lastReadAt,
            timeRead = timeRead.coerceAtLeast(0L),
            completed = completed,
            hiddenFromFeed = hiddenFromFeed,
        )
    }
}

fun ReadingHistoryStat.toBackupReadingStat(): BackupReadingStat {
    return BackupReadingStat(
        mangaUrl = mangaUrl,
        mangaTitle = mangaTitle,
        chapterUrl = chapterUrl,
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
