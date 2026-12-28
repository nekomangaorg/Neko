package org.nekomanga.data.database.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {
    val MIGRATION_45_46 =
        object : Migration(45, 46) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 0. Clean up any leftover temporary tables from previous failed migrations
                dropTempTables(db)

                // 1. Copy all data into temporary tables (strips constraints)
                backupDataToTempTables(db)

                // 2. Safely drop old tables in the correct order to respect Foreign Keys
                dropOldTables(db)

                // 3. Create the new tables with the updated Room schemas
                createNewTables(db)

                // 4. Restore the data, applying transformations/COALESCE where needed
                restoreDataFromTempTables(db)

                // 5. Create indices required by Room
                createIndices(db)

                // 6. Clean up temporary tables
                dropTempTables(db)
            }
        }

    val MIGRATION_46_47 =
        object : Migration(46, 47) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reading_history_stats` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `manga_url` TEXT NOT NULL,
                        `manga_id` INTEGER,
                        `manga_title` TEXT NOT NULL,
                        `chapter_url` TEXT NOT NULL,
                        `chapter_id` INTEGER,
                        `chapter_number` REAL NOT NULL,
                        `chapter_name` TEXT NOT NULL,
                        `scanlator` TEXT,
                        `read_date` TEXT NOT NULL,
                        `first_read_at` INTEGER NOT NULL,
                        `last_read_at` INTEGER NOT NULL,
                        `time_read` INTEGER NOT NULL,
                        `completed` INTEGER NOT NULL,
                        `hidden_from_feed` INTEGER NOT NULL DEFAULT 0
                    )
                    """
                        .trimIndent(),
                )

                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_reading_history_stats_chapter_url_read_date` ON `reading_history_stats` (`chapter_url`, `read_date`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_stats_manga_url` ON `reading_history_stats` (`manga_url`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_stats_manga_id` ON `reading_history_stats` (`manga_id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_stats_read_date` ON `reading_history_stats` (`read_date`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reading_history_stats_last_read_at` ON `reading_history_stats` (`last_read_at`)",
                )

                // Group by (chapter_url, read_date) so duplicate chapter URLs merge without
                // violating the unique index.
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `reading_history_stats` (
                        `manga_url`,
                        `manga_id`,
                        `manga_title`,
                        `chapter_url`,
                        `chapter_id`,
                        `chapter_number`,
                        `chapter_name`,
                        `scanlator`,
                        `read_date`,
                        `first_read_at`,
                        `last_read_at`,
                        `time_read`,
                        `completed`,
                        `hidden_from_feed`
                    )
                    SELECT
                        manga.url,
                        manga.id,
                        COALESCE(NULLIF(manga.user_title, ''), manga.title),
                        chapters.url,
                        chapters.id,
                        chapters.chapter_number,
                        chapters.name,
                        chapters.scanlator,
                        date(datetime(history.last_read / 1000, 'unixepoch', 'localtime')) AS read_date,
                        MIN(history.last_read),
                        MAX(history.last_read),
                        SUM(CASE WHEN history.time_read > 0 THEN history.time_read ELSE 0 END),
                        MAX(chapters.read),
                        0
                    FROM history
                    JOIN chapters ON history.chapter_id = chapters.id
                    JOIN manga ON chapters.manga_id = manga.id
                    WHERE history.last_read > 0
                      AND date(datetime(history.last_read / 1000, 'unixepoch', 'localtime')) IS NOT NULL
                    GROUP BY chapters.url, date(datetime(history.last_read / 1000, 'unixepoch', 'localtime'))
                    """
                        .trimIndent(),
                )
            }
        }

    val MIGRATION_47_48 =
        object : Migration(47, 48) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE manga ADD COLUMN manga_year INTEGER")
            }
        }

    private fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
        db.query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(tableName))
            .use { cursor ->
                return cursor.count > 0
            }
    }

    private fun backupTable(db: SupportSQLiteDatabase, originalName: String, tempName: String) {
        if (tableExists(db, originalName)) {
            db.execSQL("CREATE TABLE `$tempName` AS SELECT * FROM `$originalName`")
        }
    }

    private fun restoreTable(db: SupportSQLiteDatabase, tempName: String, restoreSql: String) {
        if (tableExists(db, tempName)) {
            db.execSQL(restoreSql)
        }
    }

    private fun backupDataToTempTables(db: SupportSQLiteDatabase) {
        backupTable(db, "mangas", "temp_mangas")
        backupTable(db, "chapters", "temp_chapters")
        backupTable(db, "history", "temp_history")
        backupTable(db, "categories", "temp_categories")
        backupTable(db, "mangas_categories", "temp_mangas_categories")
        backupTable(db, "manga_aggregate", "temp_manga_aggregate")
        backupTable(db, "manga_sync", "temp_manga_sync")
        backupTable(db, "artwork", "temp_artwork")
        backupTable(db, "browse_filter", "temp_browse_filter")
        backupTable(db, "manga_related", "temp_manga_related")
        backupTable(db, "scanlator_group", "temp_scanlator_group")
        backupTable(db, "uploader", "temp_uploader")
        backupTable(db, "merge_manga", "temp_merge_manga")
    }

    private fun dropOldTables(db: SupportSQLiteDatabase) {
        // Child tables MUST be dropped before Parent tables
        db.execSQL("DROP TABLE IF EXISTS `history`") // Child of chapters
        db.execSQL("DROP TABLE IF EXISTS `artwork`") // Child of mangas
        db.execSQL("DROP TABLE IF EXISTS `manga_sync`") // Child of mangas
        db.execSQL("DROP TABLE IF EXISTS `manga_aggregate`") // Child of mangas
        db.execSQL("DROP TABLE IF EXISTS `mangas_categories`") // Child of mangas & categories
        db.execSQL("DROP TABLE IF EXISTS `chapters`") // Child of mangas

        // Parent tables and standalone tables
        db.execSQL("DROP TABLE IF EXISTS `mangas`")
        db.execSQL("DROP TABLE IF EXISTS `categories`")
        db.execSQL("DROP TABLE IF EXISTS `browse_filter`")
        db.execSQL("DROP TABLE IF EXISTS `manga_related`")
        db.execSQL("DROP TABLE IF EXISTS `scanlator_group`")
        db.execSQL("DROP TABLE IF EXISTS `uploader`")
        db.execSQL("DROP TABLE IF EXISTS `merge_manga`")
    }

    private fun createNewTables(db: SupportSQLiteDatabase) {
        // 1. Manga (Parent)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `manga` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `source` INTEGER NOT NULL, `url` TEXT NOT NULL,
                `artist` TEXT, `author` TEXT, `description` TEXT, `genre` TEXT, `title` TEXT NOT NULL, `status` INTEGER NOT NULL,
                `thumbnail_url` TEXT, `favorite` INTEGER NOT NULL, `last_update` INTEGER, `next_update` INTEGER,
                `date_added` INTEGER, `initialized` INTEGER NOT NULL, `viewer` INTEGER NOT NULL, `chapter_flags` INTEGER NOT NULL,
                `lang_flag` TEXT, `follow_status` INTEGER NOT NULL, `anilist_id` TEXT, `kitsu_id` TEXT, `my_anime_list_id` TEXT,
                `manga_updates_id` TEXT, `anime_planet_id` TEXT, `other_urls` TEXT, `scanlator_filter_flag` TEXT, `missing_chapters` TEXT,
                `rating` TEXT, `users` TEXT, `thread_id` TEXT, `replies_count` TEXT, `merge_manga_url` TEXT, `manga_last_volume` INTEGER,
                `manga_last_chapter` INTEGER, `merge_manga_image_url` TEXT, `alt_titles` TEXT, `user_cover` TEXT, `user_title` TEXT,
                `language_filter_flag` TEXT, `dynamic_cover` TEXT
            )
            """
                .trimIndent(),
        )

        // 2. Categories (Parent)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `categories` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `sort` INTEGER NOT NULL,
                `flags` INTEGER NOT NULL, `manga_order` TEXT NOT NULL
            )
            """
                .trimIndent(),
        )

        // 3. Chapters (Child of Manga)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `chapters` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `manga_id` INTEGER NOT NULL, `url` TEXT NOT NULL,
                `name` TEXT NOT NULL, `chapter_txt` TEXT NOT NULL, `chapter_title` TEXT NOT NULL, `vol` TEXT NOT NULL,
                `scanlator` TEXT, `uploader` TEXT, `unavailable` INTEGER NOT NULL, `read` INTEGER NOT NULL, `bookmark` INTEGER NOT NULL,
                `last_page_read` INTEGER NOT NULL, `pages_left` INTEGER NOT NULL, `chapter_number` REAL NOT NULL,
                `source_order` INTEGER NOT NULL, `smart_order` INTEGER NOT NULL, `date_fetch` INTEGER NOT NULL,
                `date_upload` INTEGER NOT NULL, `mangadex_chapter_id` TEXT, `language` TEXT,
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 4. History (Child of Chapters)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `chapter_id` INTEGER NOT NULL, `last_read` INTEGER NOT NULL, `time_read` INTEGER NOT NULL,
                FOREIGN KEY(`chapter_id`) REFERENCES `chapters`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 5. Manga Categories (Child of Manga & Categories)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `manga_categories` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `manga_id` INTEGER NOT NULL, `category_id` INTEGER NOT NULL,
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 6. Manga Aggregate (Child of Manga)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `manga_aggregate` (
                `manga_id` INTEGER NOT NULL, `volumes` TEXT NOT NULL, PRIMARY KEY(`manga_id`),
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 7. Track (Child of Manga)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `track` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `manga_id` INTEGER NOT NULL, `track_service_id` INTEGER NOT NULL,
                `media_id` INTEGER NOT NULL, `library_id` INTEGER, `title` TEXT NOT NULL, `last_chapter_read` REAL NOT NULL,
                `total_chapters` INTEGER NOT NULL, `status` INTEGER NOT NULL, `score` REAL NOT NULL, `tracking_url` TEXT NOT NULL,
                `start_date` INTEGER NOT NULL, `finish_date` INTEGER NOT NULL,
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 8. Artwork (Child of Manga)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `artwork` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `manga_id` INTEGER NOT NULL, `file_name` TEXT NOT NULL,
                `volume` TEXT NOT NULL, `locale` TEXT NOT NULL, `description` TEXT NOT NULL,
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 9. Merge Manga (Child of Manga)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `merge_manga` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `manga_id` INTEGER NOT NULL,
                `cover_url` TEXT NOT NULL, `title` TEXT NOT NULL, `url` TEXT NOT NULL, `merge_type` INTEGER NOT NULL,
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )

        // 10. Independent tables
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `browse_filter` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `filters` TEXT NOT NULL, `is_default` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `manga_similar` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `manga_id` TEXT NOT NULL, `matched_ids` TEXT NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanlator_group` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `uuid` TEXT NOT NULL, `description` TEXT)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `uploader` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `username` TEXT NOT NULL, `uuid` TEXT NOT NULL)",
        )
    }

    private fun restoreDataFromTempTables(db: SupportSQLiteDatabase) {
        // Insert order matters for Foreign Keys: Parents first, then children

        restoreTable(
            db,
            "temp_mangas",
            """
            INSERT INTO `manga` (
                `id`, `source`, `url`, `artist`, `author`, `description`, `genre`, `title`, `status`, `thumbnail_url`,
                `favorite`, `last_update`, `next_update`, `date_added`, `initialized`, `viewer`, `chapter_flags`,
                `lang_flag`, `follow_status`, `anilist_id`, `kitsu_id`, `my_anime_list_id`, `manga_updates_id`,
                `anime_planet_id`, `other_urls`, `scanlator_filter_flag`, `missing_chapters`, `rating`, `users`,
                `thread_id`, `replies_count`, `merge_manga_url`, `manga_last_volume`, `manga_last_chapter`,
                `merge_manga_image_url`, `alt_titles`, `user_cover`, `user_title`, `language_filter_flag`, `dynamic_cover`
            )
            SELECT
                `_id`, COALESCE(`source`, 0), COALESCE(`url`, ''), `artist`, `author`, `description`, `genre`, COALESCE(`title`, ''),
                COALESCE(`status`, 0), `thumbnail_url`, COALESCE(`favorite`, 0), `last_update`, `next_update`, `date_added`,
                COALESCE(`initialized`, 0), COALESCE(`viewer`, 0), COALESCE(`chapter_flags`, 0), `lang_flag`, COALESCE(`follow_status`, 0),
                `anilist_id`, `kitsu_id`, `my_anime_list_id`, `manga_updates_id`, `anime_planet_id`, `other_urls`, `scanlator_filter_flag`,
                `missing_chapters`, `rating`, `users`, `thread_id`, `replies_count`, `merge_manga_url`, `manga_last_volume`,
                `manga_last_chapter`, `merge_manga_image_url`, `alt_titles`, `user_cover`, `user_title`, `language_filter_flag`, `dynamic_cover`
            FROM `temp_mangas`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_categories",
            """
            INSERT INTO `categories` (`id`, `name`, `sort`, `flags`, `manga_order`)
            SELECT `_id`, `name`, `sort`, `flags`, COALESCE(`manga_order`, '')
            FROM `temp_categories`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_chapters",
            """
            INSERT INTO `chapters` (
                `id`, `manga_id`, `url`, `name`, `chapter_txt`, `chapter_title`, `vol`, `scanlator`, `uploader`,
                `unavailable`, `read`, `bookmark`, `last_page_read`, `pages_left`, `chapter_number`, `source_order`,
                `smart_order`, `date_fetch`, `date_upload`, `mangadex_chapter_id`, `language`
            )
            SELECT
                `_id`, COALESCE(`manga_id`, 0), COALESCE(`url`, ''), COALESCE(`name`, ''), COALESCE(`chapter_txt`, ''),
                COALESCE(`chapter_title`, ''), COALESCE(`vol`, ''), `scanlator`, `uploader`, COALESCE(`unavailable`, 0),
                COALESCE(`read`, 0), COALESCE(`bookmark`, 0), COALESCE(`last_page_read`, 0), COALESCE(`pages_left`, 0),
                COALESCE(`chapter_number`, 0.0), COALESCE(`source_order`, 0), COALESCE(`smart_order`, 0), COALESCE(`date_fetch`, 0),
                COALESCE(`date_upload`, 0), `mangadex_chapter_id`, `language`
            FROM `temp_chapters`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_history",
            """
            INSERT INTO `history` (`id`, `chapter_id`, `last_read`, `time_read`)
            SELECT `history_id`, `history_chapter_id`, COALESCE(`history_last_read`, 0), COALESCE(`history_time_read`, 0)
            FROM `temp_history`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_mangas_categories",
            """
            INSERT INTO `manga_categories` (`id`, `manga_id`, `category_id`)
            SELECT `_id`, `manga_id`, `category_id`
            FROM `temp_mangas_categories`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_manga_aggregate",
            """
            INSERT INTO `manga_aggregate` (`manga_id`, `volumes`)
            SELECT `manga_id`, COALESCE(`volumes`, '')
            FROM `temp_manga_aggregate`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_manga_sync",
            """
            INSERT INTO `track` (
                `id`, `manga_id`, `track_service_id`, `media_id`, `library_id`, `title`, `last_chapter_read`,
                `total_chapters`, `status`, `score`, `tracking_url`, `start_date`, `finish_date`
            )
            SELECT
                `_id`, COALESCE(`manga_id`, 0), COALESCE(`sync_id`, 0), COALESCE(`remote_id`, 0), `library_id`, COALESCE(`title`, ''),
                COALESCE(`last_chapter_read`, 0.0), COALESCE(`total_chapters`, 0), COALESCE(`status`, 0), COALESCE(`score`, 0.0),
                COALESCE(`remote_url`, ''), COALESCE(`start_date`, 0), COALESCE(`finish_date`, 0)
            FROM `temp_manga_sync`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_artwork",
            """
            INSERT INTO `artwork` (`id`, `manga_id`, `file_name`, `volume`, `locale`, `description`)
            SELECT `_id`, `manga_id`, `filename`, `volume`, `locale`, `description`
            FROM `temp_artwork`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_merge_manga",
            """
            INSERT INTO `merge_manga` (`id`, `manga_id`, `cover_url`, `title`, `url`, `merge_type`)
            SELECT `_id`, COALESCE(`manga_id`, 0), COALESCE(`cover_url`, ''), COALESCE(`title`, ''), COALESCE(`url`, ''), COALESCE(`mergeType`, 0)
            FROM `temp_merge_manga`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_browse_filter",
            """
            INSERT INTO `browse_filter` (`id`, `name`, `filters`, `is_default`)
            SELECT `_id`, `name`, `filters`, `is_default`
            FROM `temp_browse_filter`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_manga_related",
            """
            INSERT INTO `manga_similar` (`id`, `manga_id`, `matched_ids`)
            SELECT `_id`, COALESCE(`manga_id`, ''), COALESCE(`matched_ids`, '')
            FROM `temp_manga_related`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_scanlator_group",
            """
            INSERT INTO `scanlator_group` (`id`, `name`, `uuid`, `description`)
            SELECT `_id`, COALESCE(`name`, ''), COALESCE(`uuid`, ''), `description`
            FROM `temp_scanlator_group`
            """
                .trimIndent(),
        )

        restoreTable(
            db,
            "temp_uploader",
            """
            INSERT INTO `uploader` (`id`, `username`, `uuid`)
            SELECT `_id`, COALESCE(`username`, ''), COALESCE(`uuid`, '')
            FROM `temp_uploader`
            """
                .trimIndent(),
        )
    }

    private fun createIndices(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_artwork_manga_id` ON `artwork` (`manga_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_favorite` ON `manga` (`favorite`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_url` ON `manga` (`url`)")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_manga_categories_manga_id` ON `manga_categories` (`manga_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_manga_categories_category_id` ON `manga_categories` (`category_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_manga_similar_manga_id` ON `manga_similar` (`manga_id`)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_track_manga_id` ON `track` (`manga_id`)")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_track_manga_id_track_service_id` ON `track` (`manga_id`, `track_service_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_merge_manga_manga_id` ON `merge_manga` (`manga_id`)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_scanlator_group_uuid` ON `scanlator_group` (`uuid`)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_uploader_uuid` ON `uploader` (`uuid`)")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_history_chapter_id` ON `history` (`chapter_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_chapters_manga_id` ON `chapters` (`manga_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_chapters_manga_id_read` ON `chapters` (`manga_id`, `read`)",
        )
    }

    private fun dropTempTables(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `temp_mangas`")
        db.execSQL("DROP TABLE IF EXISTS `temp_chapters`")
        db.execSQL("DROP TABLE IF EXISTS `temp_history`")
        db.execSQL("DROP TABLE IF EXISTS `temp_categories`")
        db.execSQL("DROP TABLE IF EXISTS `temp_mangas_categories`")
        db.execSQL("DROP TABLE IF EXISTS `temp_manga_aggregate`")
        db.execSQL("DROP TABLE IF EXISTS `temp_manga_sync`")
        db.execSQL("DROP TABLE IF EXISTS `temp_artwork`")
        db.execSQL("DROP TABLE IF EXISTS `temp_merge_manga`")
        db.execSQL("DROP TABLE IF EXISTS `temp_browse_filter`")
        db.execSQL("DROP TABLE IF EXISTS `temp_manga_related`")
        db.execSQL("DROP TABLE IF EXISTS `temp_scanlator_group`")
        db.execSQL("DROP TABLE IF EXISTS `temp_uploader`")
    }
}
