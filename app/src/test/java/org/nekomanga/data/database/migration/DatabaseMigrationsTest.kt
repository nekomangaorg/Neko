package org.nekomanga.data.database.migration

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseMigrationsTest {

    @Test
    fun `given MIGRATION_46_47 when migrate then creates table, five indices, and safe backfill sql`() {
        // Given
        val db: SupportSQLiteDatabase = mockk()
        val executedSql = mutableListOf<String>()
        every { db.execSQL(capture(executedSql)) } just runs

        // When
        val migration = DatabaseMigrations.MIGRATION_46_47
        migration.migrate(db)

        // Then
        assertEquals(46, migration.startVersion)
        assertEquals(47, migration.endVersion)
        assertEquals(7, executedSql.size)

        val createTableSql = executedSql[0]
        assertTrue(createTableSql.contains("CREATE TABLE IF NOT EXISTS `reading_history_stats`"))
        assertTrue(createTableSql.contains("`hidden_from_feed` INTEGER NOT NULL DEFAULT 0"))
        assertTrue(createTableSql.contains("`chapter_url` TEXT NOT NULL"))
        assertTrue(createTableSql.contains("`read_date` TEXT NOT NULL"))

        val indexSqls = executedSql.subList(1, 6)
        assertTrue(
            indexSqls.any {
                it.contains(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_reading_history_stats_chapter_url_read_date`",
                )
            },
        )
        assertTrue(
            indexSqls.any { it.contains("`index_reading_history_stats_manga_url`") },
        )
        assertTrue(
            indexSqls.any { it.contains("`index_reading_history_stats_manga_id`") },
        )
        assertTrue(
            indexSqls.any { it.contains("`index_reading_history_stats_read_date`") },
        )
        assertTrue(
            indexSqls.any { it.contains("`index_reading_history_stats_last_read_at`") },
        )

        val backfillSql = executedSql[6]
        assertTrue(backfillSql.contains("INSERT OR IGNORE INTO `reading_history_stats`"))
        assertTrue(
            backfillSql.contains(
                "SUM(CASE WHEN history.time_read > 0 THEN history.time_read ELSE 0 END)",
            ),
        )
        assertTrue(backfillSql.contains("WHERE history.last_read > 0"))
        assertTrue(
            backfillSql.contains(
                "date(datetime(history.last_read / 1000, 'unixepoch', 'localtime')) IS NOT NULL",
            ),
        )
        assertTrue(
            backfillSql.contains(
                "GROUP BY chapters.url, date(datetime(history.last_read / 1000, 'unixepoch', 'localtime'))",
            ),
        )
        assertTrue(backfillSql.contains("COALESCE(NULLIF(manga.user_title, ''), manga.title)"))
    }
}
