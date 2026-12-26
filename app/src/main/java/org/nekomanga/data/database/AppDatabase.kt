package org.nekomanga.data.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import org.nekomanga.data.database.dao.ArtworkDao
import org.nekomanga.data.database.dao.BrowseFilterDao
import org.nekomanga.data.database.dao.CategoryDao
import org.nekomanga.data.database.dao.ChapterDao
import org.nekomanga.data.database.dao.HistoryDao
import org.nekomanga.data.database.dao.LibraryDao
import org.nekomanga.data.database.dao.MangaAggregateDao
import org.nekomanga.data.database.dao.MangaCategoryDao
import org.nekomanga.data.database.dao.MangaDao
import org.nekomanga.data.database.dao.MergeMangaDao
import org.nekomanga.data.database.dao.ReadingHistoryStatDao
import org.nekomanga.data.database.dao.ScanlatorGroupDao
import org.nekomanga.data.database.dao.SimilarDao
import org.nekomanga.data.database.dao.TrackDao
import org.nekomanga.data.database.dao.UploaderDao
import org.nekomanga.data.database.entity.ArtworkEntity
import org.nekomanga.data.database.entity.BrowseFilterEntity
import org.nekomanga.data.database.entity.CategoryEntity
import org.nekomanga.data.database.entity.ChapterEntity
import org.nekomanga.data.database.entity.HistoryEntity
import org.nekomanga.data.database.entity.MangaAggregateEntity
import org.nekomanga.data.database.entity.MangaCategoryEntity
import org.nekomanga.data.database.entity.MangaEntity
import org.nekomanga.data.database.entity.MangaSimilarEntity
import org.nekomanga.data.database.entity.MergeMangaEntity
import org.nekomanga.data.database.entity.ReadingHistoryStatEntity
import org.nekomanga.data.database.entity.ScanlatorGroupEntity
import org.nekomanga.data.database.entity.TrackEntity
import org.nekomanga.data.database.entity.UploaderEntity
import org.nekomanga.data.database.utils.FollowStatusConverter
import org.nekomanga.data.database.utils.MergeTypeConverter

@Database(
    entities =
        [
            MangaEntity::class,
            ChapterEntity::class,
            ArtworkEntity::class,
            BrowseFilterEntity::class,
            CategoryEntity::class,
            MangaCategoryEntity::class,
            HistoryEntity::class,
            TrackEntity::class,
            MangaAggregateEntity::class,
            ScanlatorGroupEntity::class,
            MangaSimilarEntity::class,
            UploaderEntity::class,
            MergeMangaEntity::class,
            ReadingHistoryStatEntity::class,
        ],
    version = 47,
    exportSchema = true,
)
@TypeConverters(MergeTypeConverter::class, FollowStatusConverter::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun artworkDao(): ArtworkDao

    abstract fun browseFilterDao(): BrowseFilterDao

    abstract fun categoryDao(): CategoryDao

    abstract fun chapterDao(): ChapterDao

    abstract fun historyDao(): HistoryDao

    abstract fun libraryDao(): LibraryDao

    abstract fun mangaAggregateDao(): MangaAggregateDao

    abstract fun mangaCategoryDao(): MangaCategoryDao

    abstract fun mangaDao(): MangaDao

    abstract fun mergeMangaDao(): MergeMangaDao

    abstract fun readingHistoryStatDao(): ReadingHistoryStatDao

    abstract fun scanlatorGroupDao(): ScanlatorGroupDao

    abstract fun similarDao(): SimilarDao

    abstract fun trackDao(): TrackDao

    abstract fun uploaderDao(): UploaderDao

    companion object {
        const val DATABASE_NAME = "tachiyomi.db"
    }
}
