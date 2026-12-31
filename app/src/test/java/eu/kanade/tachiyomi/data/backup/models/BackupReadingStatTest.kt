package eu.kanade.tachiyomi.data.backup.models

import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.nekomanga.data.database.repository.ReadingHistoryStat

class BackupReadingStatTest {

    private val protoBuf = ProtoBuf

    @Test
    fun `given BackupReadingStat when serialized and deserialized then round-trips all fields`() {
        // Given
        val stat =
            BackupReadingStat(
                mangaUrl = "/title/uuid-1",
                mangaTitle = "Test Manga",
                chapterUrl = "/chapter/uuid-10",
                chapterNumber = 12.5f,
                chapterName = "Ch. 12.5",
                scanlator = "Scan Group",
                readDate = "2026-12-27",
                firstReadAt = 1_000L,
                lastReadAt = 5_000L,
                timeRead = 4_000L,
                completed = true,
                hiddenFromFeed = true,
            )

        // When
        val bytes = protoBuf.encodeToByteArray(BackupReadingStat.serializer(), stat)
        val decoded = protoBuf.decodeFromByteArray(BackupReadingStat.serializer(), bytes)

        // Then
        assertEquals(stat, decoded)
    }

    @Test
    fun `given Backup without reading stats when decoded then backupReadingStats defaults to empty`() {
        // Given: legacy backup serialized without field 900
        val legacyBackup =
            Backup(
                backupManga = listOf(BackupManga(source = 1L, url = "/title/1", title = "Legacy")),
                backupCategories = emptyList(),
            )
        val bytes = protoBuf.encodeToByteArray(Backup.serializer(), legacyBackup)

        // When
        val decoded = protoBuf.decodeFromByteArray(Backup.serializer(), bytes)

        // Then
        assertTrue(decoded.backupReadingStats.isEmpty())
        assertEquals(1, decoded.backupManga.size)
    }

    @Test
    fun `given Backup with backupReadingStats at ProtoNumber 900 when round-tripped then preserves stats`() {
        // Given
        val stat =
            BackupReadingStat(
                mangaUrl = "/title/orphan",
                mangaTitle = "Orphan Manga",
                chapterUrl = "/chapter/orphan-1",
                chapterNumber = 1f,
                chapterName = "Ch. 1",
                scanlator = null,
                readDate = "2026-12-27",
                firstReadAt = 100L,
                lastReadAt = 200L,
                timeRead = 500L,
                completed = false,
                hiddenFromFeed = false,
            )
        val backup =
            Backup(
                backupManga = listOf(BackupManga(source = 1L, url = "/title/1", title = "Live")),
                backupCategories = emptyList(),
                backupReadingStats = listOf(stat),
            )

        // When
        val bytes = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        val decoded = protoBuf.decodeFromByteArray(Backup.serializer(), bytes)

        // Then
        assertEquals(listOf(stat), decoded.backupReadingStats)
    }

    @Test
    fun `given negative timeRead when toReadingHistoryStat then clamps to zero`() {
        // Given
        val backupStat =
            BackupReadingStat(
                mangaUrl = "/title/1",
                mangaTitle = "Title",
                chapterUrl = "/chapter/1",
                readDate = "2026-12-27",
                timeRead = -500L,
            )

        // When
        val domain = backupStat.toReadingHistoryStat()

        // Then
        assertEquals(0L, domain.timeRead)
    }

    @Test
    fun `given ReadingHistoryStat when toBackupReadingStat then maps all fields`() {
        // Given
        val domain =
            ReadingHistoryStat(
                id = 42L,
                mangaUrl = "/title/1",
                mangaId = 1L,
                mangaTitle = "Title",
                chapterUrl = "/chapter/1",
                chapterId = 10L,
                chapterNumber = 3.5f,
                chapterName = "Ch. 3.5",
                scanlator = "Group",
                readDate = "2026-12-27",
                firstReadAt = 100L,
                lastReadAt = 200L,
                timeRead = 300L,
                completed = true,
                hiddenFromFeed = true,
            )

        // When
        val backupStat = domain.toBackupReadingStat()

        // Then
        assertEquals("/title/1", backupStat.mangaUrl)
        assertEquals("Title", backupStat.mangaTitle)
        assertEquals("/chapter/1", backupStat.chapterUrl)
        assertEquals(3.5f, backupStat.chapterNumber)
        assertEquals("Ch. 3.5", backupStat.chapterName)
        assertEquals("Group", backupStat.scanlator)
        assertEquals("2026-12-27", backupStat.readDate)
        assertEquals(100L, backupStat.firstReadAt)
        assertEquals(200L, backupStat.lastReadAt)
        assertEquals(300L, backupStat.timeRead)
        assertEquals(true, backupStat.completed)
        assertEquals(true, backupStat.hiddenFromFeed)
    }
}
