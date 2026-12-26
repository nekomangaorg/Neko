package org.nekomanga.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Stores daily chapter-read buckets for durable reading statistics.
 *
 * This table has no foreign keys so deleting a chapter or manga never cascades here.
 */
@Entity(
    tableName = "reading_history_stats",
    indices =
        [
            Index(value = ["chapter_url", "read_date"], unique = true),
            Index(value = ["manga_url"]),
            Index(value = ["manga_id"]),
            Index(value = ["read_date"]),
            Index(value = ["last_read_at"]),
        ],
)
data class ReadingHistoryStatEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0L,
    @ColumnInfo(name = "manga_url") val mangaUrl: String,
    @ColumnInfo(name = "manga_id") val mangaId: Long?,
    @ColumnInfo(name = "manga_title") val mangaTitle: String,
    @ColumnInfo(name = "chapter_url") val chapterUrl: String,
    @ColumnInfo(name = "chapter_id") val chapterId: Long?,
    @ColumnInfo(name = "chapter_number") val chapterNumber: Float,
    @ColumnInfo(name = "chapter_name") val chapterName: String,
    @ColumnInfo(name = "scanlator") val scanlator: String?,
    @ColumnInfo(name = "read_date") val readDate: String,
    @ColumnInfo(name = "first_read_at") val firstReadAt: Long,
    @ColumnInfo(name = "last_read_at") val lastReadAt: Long,
    @ColumnInfo(name = "time_read") val timeRead: Long,
    @ColumnInfo(name = "completed") val completed: Boolean,
    @ColumnInfo(name = "hidden_from_feed", defaultValue = "0") val hiddenFromFeed: Boolean = false,
)
