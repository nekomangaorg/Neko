package org.nekomanga.data.database.migration

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DatabaseMigrationsTest {

    private lateinit var openHelper: SupportSQLiteOpenHelper
    private lateinit var db: SupportSQLiteDatabase

    @Before
    fun setup() {
        val config =
            SupportSQLiteOpenHelper.Configuration.builder(
                    ApplicationProvider.getApplicationContext(),
                )
                .name(null)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(46) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            createV46Tables(db)
                        }

                        override fun onUpgrade(
                            db: SupportSQLiteDatabase,
                            oldVersion: Int,
                            newVersion: Int,
                        ) = Unit
                    },
                )
                .build()
        openHelper = FrameworkSQLiteOpenHelperFactory().create(config)
        db = openHelper.writableDatabase
    }

    @After
    fun tearDown() {
        if (::openHelper.isInitialized) {
            openHelper.close()
        }
    }

    @Test
    fun `given MIGRATION_46_47 when migrate then creates table, five indices, and backfills safely`() {
        // Given
        val zone = ZoneId.systemDefault()
        val date1 = LocalDate.of(2025, 6, 15)
        val date2 = LocalDate.of(2025, 6, 16)
        val date3 = LocalDate.of(2025, 6, 17)
        val date4 = LocalDate.of(2025, 6, 18)

        val tsDate1 = date1.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        val tsDate2 = date2.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val tsDate3Morning = date3.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val tsDate3Evening = date3.atTime(21, 30).atZone(zone).toInstant().toEpochMilli()
        val tsDate4 = date4.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()

        // Manga 1: blank user_title -> falls back to manga.title
        insertManga(id = 1L, url = "/manga/1", title = "Original Title", userTitle = "")
        // Manga 2: non-blank user_title -> uses user_title
        insertManga(id = 2L, url = "/manga/2", title = "Raw Title", userTitle = "Custom Title")

        // Chapters
        insertChapter(
            id = 10L,
            mangaId = 1L,
            url = "/chapter/10",
            name = "Chapter 10",
            chapterNumber = 10f,
            scanlator = "Group A",
            read = true,
        )
        insertChapter(
            id = 20L,
            mangaId = 2L,
            url = "/chapter/20",
            name = "Chapter 20",
            chapterNumber = 20f,
            scanlator = null,
            read = false,
        )
        // Duplicate chapter URL on same date (two chapter rows sharing /chapter/dup)
        insertChapter(
            id = 30L,
            mangaId = 1L,
            url = "/chapter/dup",
            name = "Chapter Dup",
            chapterNumber = 30f,
            scanlator = "Group B",
            read = false,
        )
        insertChapter(
            id = 31L,
            mangaId = 1L,
            url = "/chapter/dup",
            name = "Chapter Dup",
            chapterNumber = 30f,
            scanlator = "Group B",
            read = true,
        )
        // Chapters for invalid / edge history rows
        insertChapter(
            id = 40L,
            mangaId = 1L,
            url = "/chapter/zero",
            name = "Chapter Zero",
            chapterNumber = 40f,
            scanlator = null,
            read = true,
        )
        insertChapter(
            id = 41L,
            mangaId = 1L,
            url = "/chapter/neg-ts",
            name = "Chapter Neg Ts",
            chapterNumber = 41f,
            scanlator = null,
            read = true,
        )
        insertChapter(
            id = 42L,
            mangaId = 1L,
            url = "/chapter/neg-dur",
            name = "Chapter Neg Dur",
            chapterNumber = 42f,
            scanlator = null,
            read = false,
        )
        insertChapter(
            id = 43L,
            mangaId = 1L,
            url = "/chapter/corrupt-ts",
            name = "Chapter Corrupt",
            chapterNumber = 43f,
            scanlator = null,
            read = true,
        )

        // History rows
        insertHistory(id = 1L, chapterId = 10L, lastRead = tsDate1, timeRead = 12_000L)
        insertHistory(id = 2L, chapterId = 20L, lastRead = tsDate2, timeRead = 5_000L)
        insertHistory(id = 3L, chapterId = 30L, lastRead = tsDate3Morning, timeRead = 4_000L)
        insertHistory(id = 4L, chapterId = 31L, lastRead = tsDate3Evening, timeRead = 8_000L)
        insertHistory(id = 5L, chapterId = 40L, lastRead = 0L, timeRead = 1_000L)
        insertHistory(id = 6L, chapterId = 41L, lastRead = -5_000L, timeRead = 1_000L)
        insertHistory(id = 7L, chapterId = 42L, lastRead = tsDate4, timeRead = -3_500L)
        insertHistory(id = 8L, chapterId = 43L, lastRead = Long.MAX_VALUE, timeRead = 9_000L)

        // When
        val migration = DatabaseMigrations.MIGRATION_46_47
        migration.migrate(db)

        // Then: verify table and 5 indices in sqlite_master
        assertEquals(46, migration.startVersion)
        assertEquals(47, migration.endVersion)

        val tables = querySqliteMaster(type = "table")
        assertTrue(tables.contains("reading_history_stats"))

        val indices = querySqliteMaster(type = "index")
        val expectedIndices =
            listOf(
                "index_reading_history_stats_chapter_url_read_date",
                "index_reading_history_stats_manga_url",
                "index_reading_history_stats_manga_id",
                "index_reading_history_stats_read_date",
                "index_reading_history_stats_last_read_at",
            )
        expectedIndices.forEach { expectedIndex ->
            assertTrue("Missing index $expectedIndex", indices.contains(expectedIndex))
        }

        // Verify PRAGMA table_info(reading_history_stats) matches 47.json
        val expectedColumns =
            listOf(
                ColumnInfo(name = "id", type = "INTEGER", notNull = 1, defaultValue = null, pk = 1),
                ColumnInfo(
                    name = "manga_url",
                    type = "TEXT",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "manga_id",
                    type = "INTEGER",
                    notNull = 0,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "manga_title",
                    type = "TEXT",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "chapter_url",
                    type = "TEXT",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "chapter_id",
                    type = "INTEGER",
                    notNull = 0,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "chapter_number",
                    type = "REAL",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "chapter_name",
                    type = "TEXT",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "scanlator",
                    type = "TEXT",
                    notNull = 0,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "read_date",
                    type = "TEXT",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "first_read_at",
                    type = "INTEGER",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "last_read_at",
                    type = "INTEGER",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "time_read",
                    type = "INTEGER",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "completed",
                    type = "INTEGER",
                    notNull = 1,
                    defaultValue = null,
                    pk = 0,
                ),
                ColumnInfo(
                    name = "hidden_from_feed",
                    type = "INTEGER",
                    notNull = 1,
                    defaultValue = "0",
                    pk = 0,
                ),
            )
        assertEquals(expectedColumns, queryTableInfo("reading_history_stats"))

        // Verify PRAGMA index_list and PRAGMA index_info for all 5 indices
        val expectedIndexDetails =
            mapOf(
                "index_reading_history_stats_chapter_url_read_date" to
                    IndexDetails(unique = 1, columns = listOf("chapter_url", "read_date")),
                "index_reading_history_stats_manga_url" to
                    IndexDetails(unique = 0, columns = listOf("manga_url")),
                "index_reading_history_stats_manga_id" to
                    IndexDetails(unique = 0, columns = listOf("manga_id")),
                "index_reading_history_stats_read_date" to
                    IndexDetails(unique = 0, columns = listOf("read_date")),
                "index_reading_history_stats_last_read_at" to
                    IndexDetails(unique = 0, columns = listOf("last_read_at")),
            )
        assertEquals(expectedIndexDetails, queryIndexDetails("reading_history_stats"))

        // Verify migrated rows
        val rows = queryMigratedRows()
        assertEquals(4, rows.size)

        val ch10 = rows.getValue("/chapter/10")
        assertEquals("/manga/1", ch10.mangaUrl)
        assertEquals(1L, ch10.mangaId)
        assertEquals("Original Title", ch10.mangaTitle)
        assertEquals(10L, ch10.chapterId)
        assertEquals(10f, ch10.chapterNumber)
        assertEquals("Chapter 10", ch10.chapterName)
        assertEquals("Group A", ch10.scanlator)
        assertEquals(date1.toString(), ch10.readDate)
        assertEquals(tsDate1, ch10.firstReadAt)
        assertEquals(tsDate1, ch10.lastReadAt)
        assertEquals(12_000L, ch10.timeRead)
        assertEquals(1, ch10.completed)
        assertEquals(0, ch10.hiddenFromFeed)

        val ch20 = rows.getValue("/chapter/20")
        assertEquals("/manga/2", ch20.mangaUrl)
        assertEquals(2L, ch20.mangaId)
        assertEquals("Custom Title", ch20.mangaTitle)
        assertEquals(20L, ch20.chapterId)
        assertEquals(20f, ch20.chapterNumber)
        assertEquals("Chapter 20", ch20.chapterName)
        assertEquals(null, ch20.scanlator)
        assertEquals(date2.toString(), ch20.readDate)
        assertEquals(tsDate2, ch20.firstReadAt)
        assertEquals(tsDate2, ch20.lastReadAt)
        assertEquals(5_000L, ch20.timeRead)
        assertEquals(0, ch20.completed)
        assertEquals(0, ch20.hiddenFromFeed)

        val chDup = rows.getValue("/chapter/dup")
        assertEquals("/manga/1", chDup.mangaUrl)
        assertEquals(date3.toString(), chDup.readDate)
        assertEquals(tsDate3Morning, chDup.firstReadAt)
        assertEquals(tsDate3Evening, chDup.lastReadAt)
        assertEquals(12_000L, chDup.timeRead)
        assertEquals(1, chDup.completed)
        assertEquals(0, chDup.hiddenFromFeed)

        val chNegDur = rows.getValue("/chapter/neg-dur")
        assertEquals("/manga/1", chNegDur.mangaUrl)
        assertEquals(date4.toString(), chNegDur.readDate)
        assertEquals(tsDate4, chNegDur.firstReadAt)
        assertEquals(tsDate4, chNegDur.lastReadAt)
        assertEquals(0L, chNegDur.timeRead)
        assertEquals(0, chNegDur.completed)
        assertEquals(0, chNegDur.hiddenFromFeed)
    }

    @Test
    fun `given MIGRATION_47_48 when migrate then adds nullable manga_year column, preserves existing rows, and allows updates`() {
        // Given: populated v47 database (v46 + MIGRATION_46_47)
        insertManga(id = 1L, url = "/manga/1", title = "Berserk", userTitle = null)
        insertManga(id = 2L, url = "/manga/2", title = "Monster", userTitle = "My Monster")
        DatabaseMigrations.MIGRATION_46_47.migrate(db)

        // When
        val migration = DatabaseMigrations.MIGRATION_47_48
        migration.migrate(db)

        // Then: migration version bounds and PRAGMA table_info(manga)
        assertEquals(47, migration.startVersion)
        assertEquals(48, migration.endVersion)

        val mangaColumns = queryTableInfo("manga")
        val yearColumn = mangaColumns.firstOrNull { it.name == "manga_year" }
        assertEquals(
            ColumnInfo(
                name = "manga_year",
                type = "INTEGER",
                notNull = 0,
                defaultValue = null,
                pk = 0,
            ),
            yearColumn,
        )

        // Existing rows preserve data with manga_year IS NULL
        db.query(
                "SELECT id, source, url, title, status, favorite, initialized, viewer, chapter_flags, follow_status, user_title, manga_year FROM manga ORDER BY id",
            )
            .use { cursor ->
                assertTrue(cursor.moveToNext())
                assertEquals(1L, cursor.getLong(0))
                assertEquals(1L, cursor.getLong(1))
                assertEquals("/manga/1", cursor.getString(2))
                assertEquals("Berserk", cursor.getString(3))
                assertEquals(0, cursor.getInt(4))
                assertEquals(1, cursor.getInt(5))
                assertEquals(1, cursor.getInt(6))
                assertEquals(0, cursor.getInt(7))
                assertEquals(0, cursor.getInt(8))
                assertEquals(0, cursor.getInt(9))
                assertTrue(cursor.isNull(10))
                assertTrue(cursor.isNull(11))

                assertTrue(cursor.moveToNext())
                assertEquals(2L, cursor.getLong(0))
                assertEquals(1L, cursor.getLong(1))
                assertEquals("/manga/2", cursor.getString(2))
                assertEquals("Monster", cursor.getString(3))
                assertEquals(0, cursor.getInt(4))
                assertEquals(1, cursor.getInt(5))
                assertEquals(1, cursor.getInt(6))
                assertEquals(0, cursor.getInt(7))
                assertEquals(0, cursor.getInt(8))
                assertEquals(0, cursor.getInt(9))
                assertEquals("My Monster", cursor.getString(10))
                assertTrue(cursor.isNull(11))

                assertFalse(cursor.moveToNext())
            }

        // Subsequent updates and reads of non-null manga_year succeed while other rows remain NULL
        db.execSQL("UPDATE manga SET manga_year = ? WHERE id = ?", arrayOf<Any>(1989, 1L))
        db.query("SELECT id, manga_year FROM manga ORDER BY id").use { cursor ->
            assertTrue(cursor.moveToNext())
            assertEquals(1L, cursor.getLong(0))
            assertEquals(1989, cursor.getInt(1))

            assertTrue(cursor.moveToNext())
            assertEquals(2L, cursor.getLong(0))
            assertTrue(cursor.isNull(1))

            assertFalse(cursor.moveToNext())
        }
    }

    private fun createV46Tables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `manga` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `source` INTEGER NOT NULL,
                `url` TEXT NOT NULL,
                `artist` TEXT,
                `author` TEXT,
                `description` TEXT,
                `genre` TEXT,
                `title` TEXT NOT NULL,
                `status` INTEGER NOT NULL,
                `thumbnail_url` TEXT,
                `favorite` INTEGER NOT NULL,
                `last_update` INTEGER,
                `next_update` INTEGER,
                `date_added` INTEGER,
                `initialized` INTEGER NOT NULL,
                `viewer` INTEGER NOT NULL,
                `chapter_flags` INTEGER NOT NULL,
                `lang_flag` TEXT,
                `follow_status` INTEGER NOT NULL,
                `anilist_id` TEXT,
                `kitsu_id` TEXT,
                `my_anime_list_id` TEXT,
                `manga_updates_id` TEXT,
                `anime_planet_id` TEXT,
                `other_urls` TEXT,
                `scanlator_filter_flag` TEXT,
                `missing_chapters` TEXT,
                `rating` TEXT,
                `users` TEXT,
                `thread_id` TEXT,
                `replies_count` TEXT,
                `merge_manga_url` TEXT,
                `manga_last_volume` INTEGER,
                `manga_last_chapter` INTEGER,
                `merge_manga_image_url` TEXT,
                `alt_titles` TEXT,
                `user_cover` TEXT,
                `user_title` TEXT,
                `language_filter_flag` TEXT,
                `dynamic_cover` TEXT
            )
            """
                .trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_favorite` ON `manga` (`favorite`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_manga_url` ON `manga` (`url`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `chapters` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `manga_id` INTEGER NOT NULL,
                `url` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `chapter_txt` TEXT NOT NULL,
                `chapter_title` TEXT NOT NULL,
                `vol` TEXT NOT NULL,
                `scanlator` TEXT,
                `uploader` TEXT,
                `unavailable` INTEGER NOT NULL,
                `read` INTEGER NOT NULL,
                `bookmark` INTEGER NOT NULL,
                `last_page_read` INTEGER NOT NULL,
                `pages_left` INTEGER NOT NULL,
                `chapter_number` REAL NOT NULL,
                `source_order` INTEGER NOT NULL,
                `smart_order` INTEGER NOT NULL,
                `date_fetch` INTEGER NOT NULL,
                `date_upload` INTEGER NOT NULL,
                `mangadex_chapter_id` TEXT,
                `language` TEXT,
                FOREIGN KEY(`manga_id`) REFERENCES `manga`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_chapters_manga_id` ON `chapters` (`manga_id`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_chapters_manga_id_read` ON `chapters` (`manga_id`, `read`)",
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `chapter_id` INTEGER NOT NULL,
                `last_read` INTEGER NOT NULL,
                `time_read` INTEGER NOT NULL,
                FOREIGN KEY(`chapter_id`) REFERENCES `chapters`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """
                .trimIndent(),
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_history_chapter_id` ON `history` (`chapter_id`)",
        )
    }

    private fun insertManga(id: Long, url: String, title: String, userTitle: String?) {
        db.execSQL(
            """
            INSERT INTO `manga` (
                `id`, `source`, `url`, `title`, `status`, `favorite`, `initialized`,
                `viewer`, `chapter_flags`, `follow_status`, `user_title`
            ) VALUES (?, 1, ?, ?, 0, 1, 1, 0, 0, 0, ?)
            """
                .trimIndent(),
            arrayOf<Any?>(id, url, title, userTitle),
        )
    }

    private fun insertChapter(
        id: Long,
        mangaId: Long,
        url: String,
        name: String,
        chapterNumber: Float,
        scanlator: String?,
        read: Boolean,
    ) {
        db.execSQL(
            """
            INSERT INTO `chapters` (
                `id`, `manga_id`, `url`, `name`, `chapter_txt`, `chapter_title`, `vol`,
                `scanlator`, `unavailable`, `read`, `bookmark`, `last_page_read`, `pages_left`,
                `chapter_number`, `source_order`, `smart_order`, `date_fetch`, `date_upload`
            ) VALUES (?, ?, ?, ?, '', '', '', ?, 0, ?, 0, 0, 0, ?, 0, 0, 0, 0)
            """
                .trimIndent(),
            arrayOf<Any?>(id, mangaId, url, name, scanlator, if (read) 1 else 0, chapterNumber),
        )
    }

    private fun insertHistory(id: Long, chapterId: Long, lastRead: Long, timeRead: Long) {
        db.execSQL(
            "INSERT INTO `history` (`id`, `chapter_id`, `last_read`, `time_read`) VALUES (?, ?, ?, ?)",
            arrayOf<Any>(id, chapterId, lastRead, timeRead),
        )
    }

    private fun querySqliteMaster(type: String): Set<String> {
        val names = mutableSetOf<String>()
        db.query(
                "SELECT name FROM sqlite_master WHERE type = ?",
                arrayOf(type),
            )
            .use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    names.add(cursor.getString(nameIndex))
                }
            }
        return names
    }

    private fun queryTableInfo(tableName: String): List<ColumnInfo> {
        val columns = mutableListOf<ColumnInfo>()
        db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val typeIdx = cursor.getColumnIndexOrThrow("type")
            val notNullIdx = cursor.getColumnIndexOrThrow("notnull")
            val defaultIdx = cursor.getColumnIndexOrThrow("dflt_value")
            val pkIdx = cursor.getColumnIndexOrThrow("pk")
            while (cursor.moveToNext()) {
                columns.add(
                    ColumnInfo(
                        name = cursor.getString(nameIdx),
                        type = cursor.getString(typeIdx),
                        notNull = cursor.getInt(notNullIdx),
                        defaultValue =
                            if (cursor.isNull(defaultIdx)) null else cursor.getString(defaultIdx),
                        pk = cursor.getInt(pkIdx),
                    ),
                )
            }
        }
        return columns
    }

    private fun queryIndexDetails(tableName: String): Map<String, IndexDetails> {
        val result = mutableMapOf<String, IndexDetails>()
        db.query("PRAGMA index_list(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            val uniqueIdx = cursor.getColumnIndexOrThrow("unique")
            while (cursor.moveToNext()) {
                val indexName = cursor.getString(nameIdx)
                val unique = cursor.getInt(uniqueIdx)
                val columns = mutableListOf<String>()
                db.query("PRAGMA index_info(`$indexName`)").use { infoCursor ->
                    val colNameIdx = infoCursor.getColumnIndexOrThrow("name")
                    while (infoCursor.moveToNext()) {
                        columns.add(infoCursor.getString(colNameIdx))
                    }
                }
                result[indexName] = IndexDetails(unique = unique, columns = columns)
            }
        }
        return result
    }

    private data class ColumnInfo(
        val name: String,
        val type: String,
        val notNull: Int,
        val defaultValue: String?,
        val pk: Int,
    )

    private data class IndexDetails(
        val unique: Int,
        val columns: List<String>,
    )

    private fun queryMigratedRows(): Map<String, MigratedRow> {
        val result = mutableMapOf<String, MigratedRow>()
        db.query(
                """
                SELECT manga_url, manga_id, manga_title, chapter_url, chapter_id,
                       chapter_number, chapter_name, scanlator, read_date,
                       first_read_at, last_read_at, time_read, completed, hidden_from_feed
                FROM reading_history_stats
                """
                    .trimIndent(),
            )
            .use { cursor ->
                while (cursor.moveToNext()) {
                    val row =
                        MigratedRow(
                            mangaUrl = cursor.getString(0),
                            mangaId = if (cursor.isNull(1)) null else cursor.getLong(1),
                            mangaTitle = cursor.getString(2),
                            chapterUrl = cursor.getString(3),
                            chapterId = if (cursor.isNull(4)) null else cursor.getLong(4),
                            chapterNumber = cursor.getFloat(5),
                            chapterName = cursor.getString(6),
                            scanlator = if (cursor.isNull(7)) null else cursor.getString(7),
                            readDate = cursor.getString(8),
                            firstReadAt = cursor.getLong(9),
                            lastReadAt = cursor.getLong(10),
                            timeRead = cursor.getLong(11),
                            completed = cursor.getInt(12),
                            hiddenFromFeed = cursor.getInt(13),
                        )
                    check(!result.containsKey(row.chapterUrl)) {
                        "Duplicate chapter_url in migrated rows: ${row.chapterUrl}"
                    }
                    result[row.chapterUrl] = row
                }
            }
        return result
    }

    private data class MigratedRow(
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
        val completed: Int,
        val hiddenFromFeed: Int,
    )
}
