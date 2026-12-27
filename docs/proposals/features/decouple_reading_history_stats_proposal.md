# Technical Proposal: Decoupled Reading History for Statistics

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.1 Analytics & Statistics  
**Implementation State:** 🔴 Completely New Feature (Phase 1 & Phase 2 Planned)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko stores chapter reading history in [`HistoryEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/HistoryEntity.kt) (`history` table). This table has a foreign key to [`ChapterEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/ChapterEntity.kt) (`chapters` table) with `ON DELETE CASCADE`. The `chapters` table has a foreign key to [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt) (`manga` table) with `ON DELETE CASCADE`.
>
> When MangaDex removes a chapter or re-uploads it with a new UUID, [`ChapterSourceSync.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/chapter/ChapterSourceSync.kt) deletes the old row from `chapters`. SQLite cascades the delete into `history`. Clearing non-library manga in [`AdvancedSettingsViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/setting/AdvancedSettingsViewModel.kt) also cascades through `chapters` into `history`.
>
> **What This Proposal Adds:**
> This proposal adds a decoupled Room table (`reading_history_stats`) for durable reading statistics. It stores daily chapter-read buckets without cascade foreign keys. Deleting chapters or manga does not delete statistical history.

---

## 1. Executive Summary & Problem Statement

When a source removes a chapter, Neko deletes the row from the `chapters` table. SQLite then deletes the linked row in the `history` table. This cascade creates gaps in reading statistics:

- **Total read duration drops**: [`StatsViewModel.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/stats/StatsViewModel.kt) runs `SELECT SUM(time_read) FROM history`. Deleted chapters immediately subtract their reading time.
- **Start year and per-manga duration shift**: `StatsViewModel` joins `history` through `chapters` to compute each manga's `startYear` and `readDuration`. Removing early chapters moves `startYear` forward or clears it.
- **Read chapter count drops**: [`LibraryDao.kt`](../../../app/src/main/java/org/nekomanga/data/database/dao/LibraryDao.kt) counts `chapters WHERE read = 1`. Removed chapters vanish from the total.
- **Tracker reading dates degrade**: [`TrackService.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/track/TrackService.kt) reads `history` to infer start and completion dates.

### Separation of Responsibilities

This proposal keeps three concerns strictly separate:

| Table | Responsibility | Affected by Chapter Delete? |
| :--- | :--- | :--- |
| `chapters` (`read` column) | Controls read and unread status in the chapter list view and library badges. | Yes (source of truth for available chapters) |
| `history` | Controls the History Feed, Recents screen, and active resume state. | Yes (cascades when live chapter is deleted) |
| `reading_history_stats` *(New)* | Stores durable reading history for statistics and analytics only. | **No** (no cascade foreign keys) |

`reading_history_stats` never controls the read or unread state in the chapter list view.

### Key Design Decisions

1. **Daily Chapter-Read Buckets**: Store at most one row per `(chapter_url, read_date)`. Pausing and resuming a chapter on the same day updates one row. Re-reading the chapter on another day creates a new row. This design supports current lifetime stats and future features ([Reading Activity Heatmap](reading_activity_heatmap_proposal.md) and [Neko Wrapped](neko_wrapped_year_in_review_proposal.md)).
2. **Reader-Opened Chapters Only**: Only [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt) writes to `reading_history_stats`. Manual "Mark as Read" actions (`MarkChapters`) stay on `chapters.read` and do not write to `reading_history_stats`.
3. **Backup Format Deferred (Phase 2)**: Phase 1 ships the Room schema, migration, and stats queries. Adding `.tachibk` protobuf fields is deferred to Phase 2 so the schema stabilizes before locking in permanent `@ProtoNumber` wire tags.

---

## 2. Architectural Design

```mermaid
graph TD
    Reader[ReaderViewModel.saveChapterHistory] -->|Active resume & feed| HistoryTable[(history)]
    Reader -->|Durable daily bucket| StatsTable[(reading_history_stats)]

    ChapterSync[ChapterSourceSync.deleteChapters] -->|CASCADE delete| ChaptersTable[(chapters)]
    ChaptersTable -->|CASCADE delete| HistoryTable
    ChaptersTable -.->|No cascade| StatsTable

    StatsTable --> StatsRepo[ReadingHistoryStatRepository]
    StatsRepo --> StatsVM[StatsViewModel]
    StatsRepo --> TrackSvc[TrackService Fallback]
    StatsRepo -.->|Future| Heatmap[Reading Activity Heatmap]
    StatsRepo -.->|Future| Wrapped[Neko Wrapped]
```

---

## 3. Database & Data Layer Specifications

### 3.1 New Room Entity: `ReadingHistoryStatEntity`

Create `org.nekomanga.data.database.entity.ReadingHistoryStatEntity` with table name `reading_history_stats`. Do not attach `ForeignKey` cascade rules.

```kotlin
package org.nekomanga.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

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
    @ColumnInfo(name = "read_date") val readDate: String, // Local calendar date: YYYY-MM-DD
    @ColumnInfo(name = "first_read_at") val firstReadAt: Long,
    @ColumnInfo(name = "last_read_at") val lastReadAt: Long,
    @ColumnInfo(name = "time_read") val timeRead: Long,
    @ColumnInfo(name = "completed") val completed: Boolean,
    @ColumnInfo(name = "hidden_from_feed", defaultValue = "0") val hiddenFromFeed: Boolean = false,
)
```

#### Column Notes

- **`manga_url` and `chapter_url`**: Stable natural identifiers (for example, `/title/<uuid>` and `/chapter/<uuid>`). They survive row deletions and manga re-adds.
- **`manga_id` and `chapter_id`**: Optional nullable references for convenience. They do not use `ForeignKey` constraints, so deleting a manga or chapter never deletes or blocks this table.
- **`manga_title`, `chapter_number`, `chapter_name`, `scanlator`**: Immutable snapshots captured when the user reads the chapter. They keep historical drill-downs readable after a chapter disappears.
- **`read_date`**: Local calendar date in `YYYY-MM-DD` format. Together with `chapter_url`, it forms the unique bucket key.
- **`first_read_at` and `last_read_at`**: Epoch timestamps in milliseconds. `first_read_at` stays fixed for the bucket. `last_read_at` updates on later flushes during the same day.
- **`time_read`**: Accumulated reading duration in milliseconds for that chapter on that date.
- **`completed`**: Marks whether the user reached the end of the chapter during reading.
- **`hidden_from_feed`**: Defaults to `false` (`0`). Pre-added in Phase 1 so Phase 2 History Feed hiding does not require another Room migration.

### 3.2 Room Migration (`46 -> 47`)

Per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md):

1. Increment `AppDatabase` version from `46` to `47`.
2. Register `ReadingHistoryStatEntity::class` in `AppDatabase`.
3. Add `Migration(46, 47)` in [`DatabaseMigrations.kt`](../../../app/src/main/java/org/nekomanga/data/database/migration/DatabaseMigrations.kt):
   - Create the `reading_history_stats` table and its five indices.
   - Backfill existing rows from `history JOIN chapters ON history.chapter_id = chapters.id JOIN manga ON chapters.manga_id = manga.id WHERE history.last_read > 0`.
   - Derive `read_date` with `date(datetime(history.last_read / 1000, 'unixepoch', 'localtime'))`.
   - Set `first_read_at = history.last_read`, `last_read_at = history.last_read`, `time_read = history.time_read`, `completed = chapters.read`, and `hidden_from_feed = 0`.
4. Commit the exported schema JSON at `app/schemas/org.nekomanga.data.database.AppDatabase/47.json`.

### 3.3 DAO & Repository Design

Create `ReadingHistoryStatDao` and `ReadingHistoryStatRepository` (`ReadingHistoryStatRepositoryImpl`) wired through Injekt with constructor defaults.

Core DAO operations:

- **`upsertDailyRead(...)`**: Insert a new `(chapter_url, read_date)` row, or on conflict update `last_read_at = MAX(last_read_at, :readAt)`, `time_read = time_read + :sessionDurationMs`, `completed = completed OR :completed`, and refresh snapshot fields if needed.
- **`getTotalReadDuration(): Long`**: `SELECT COALESCE(SUM(time_read), 0) FROM reading_history_stats`.
- **`getPerMangaSummaryByUrls(mangaUrls: List<String>)`**: Return `manga_url`, `SUM(time_read)`, `MIN(first_read_at)`, and `COUNT(DISTINCT chapter_url)` grouped by `manga_url` (chunked at 900 parameters for SQLite bind limits).
- **`getStatsForMangaUrl(mangaUrl: String)`**: Return rows for a single manga (used by tracker date fallback).
- **`getDailySummary(startDate: String, endDate: String)`**: Aggregate `COUNT(DISTINCT chapter_url)` and `SUM(time_read)` grouped by `read_date` (ready for Heatmap and Neko Wrapped).
- **`deleteAllReadingStats()`**: Explicit clear action for user privacy settings.

---

## 4. Write & Read Path Integration

### 4.1 Write Path: Reader Only

Update `ReaderViewModel.saveChapterHistory()` in [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt):

1. Check `securityPreferences.incognitoMode().get()`. If incognito mode is active, skip both `history` and `reading_history_stats`.
2. Keep the existing write to `historyRepository.upsertHistory(history)` unchanged.
3. Compute `readDate` from `readAt` using the device's local timezone (`LocalDate.now()`).
4. Call `readingHistoryStatRepository.recordReadingSession(...)` with the current manga snapshot, chapter snapshot, `readDate`, `readAt`, `sessionReadDuration`, and `readerChapter.chapter.read`.

Do **not** write to `reading_history_stats` from `MarkChapters` or `MarkPreviousChaptersUseCase`. Manual read toggles remain scoped to `chapters.read`.

### 4.2 Deletion Immunity

- **`ChapterSourceSync.kt`**: Deleting chapters in `chapterRepository.deleteChapters(toDelete)` leaves `reading_history_stats` intact.
- **`AdvancedSettingsViewModel.clearDatabase()`**: Deleting non-library manga leaves `reading_history_stats` intact.
- **`HistoryRepository.deleteAllHistory()`**: Clearing the History Feed leaves `reading_history_stats` intact.
- **Optional User Control**: Add a separate "Clear reading statistics" option in Advanced Settings so users can wipe statistical history intentionally without conflating it with History Feed cleanup.

### 4.3 Read Paths: Stats & Trackers

1. **[`StatsViewModel.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/stats/StatsViewModel.kt)**:
   - Replace `historyRepository.getTotalReadDuration()` with `readingHistoryStatRepository.getTotalReadDuration()`.
   - In `getDetailState()`, fetch per-manga stat summaries by `manga.url` instead of joining `history` through `chapters`.
   - Compute per-manga `readDuration` from `SUM(time_read)` and `startYear` from `MIN(first_read_at)`.
   - For per-manga `readChapters`, use `maxOf(libraryManga.read, statSummary.distinctChaptersRead)` so deleting a chapter you read in Neko does not reduce your read chapter count, while manually marked live chapters still count.
2. **[`TrackService.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/track/TrackService.kt)**:
   - In `getStartDate()` and `getCompletedDate()`, fall back to `readingHistoryStatRepository` when live `history` rows are missing for that manga.

---

## 5. Phase 2: Backup, Restore & History Feed Dummy Entries (Deferred)

### 5.1 Backup & Restore (`.tachibk` Protobuf)

Per [Protobuf Backup Serialization and Wire Compatibility](../../adr/2021-03-03-protobuf-backup-serialization.md), `@ProtoNumber` tags are a permanent wire contract and cannot be reused or renumbered.

Phase 1 intentionally omits changes to [`Backup.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/Backup.kt) so the Room schema can stabilize in production first. Phase 2 adds `.tachibk` backup and restore support strictly for `reading_history_stats`.

#### 5.1.1 Protobuf Schema Extensions

Create `BackupReadingStat` in `eu.kanade.tachiyomi.data.backup.models`:

```kotlin
@Serializable
data class BackupReadingStat(
    @ProtoNumber(1) val mangaUrl: String,
    @ProtoNumber(2) val mangaTitle: String = "",
    @ProtoNumber(3) val chapterUrl: String,
    @ProtoNumber(4) val chapterNumber: Float = 0f,
    @ProtoNumber(5) val chapterName: String = "",
    @ProtoNumber(6) val scanlator: String? = null,
    @ProtoNumber(7) val readDate: String,
    @ProtoNumber(8) val firstReadAt: Long = 0L,
    @ProtoNumber(9) val lastReadAt: Long = 0L,
    @ProtoNumber(10) val timeRead: Long = 0L,
    @ProtoNumber(11) val completed: Boolean = false,
    @ProtoNumber(12) val hiddenFromFeed: Boolean = false,
)
```

Extend [`Backup.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/Backup.kt) with a Neko-range top-level field (leaving existing `@ProtoNumber(1)` and `@ProtoNumber(2)` untouched):

```kotlin
@Serializable
data class Backup(
    @ProtoNumber(1) val backupManga: List<BackupManga>,
    @ProtoNumber(2) var backupCategories: List<BackupCategory> = emptyList(),
    @ProtoNumber(900) val backupReadingStats: List<BackupReadingStat> = emptyList(),
)
```

Because `backupReadingStats` defaults to `emptyList()`, older Neko builds ignore unknown field `900`, and newer Neko builds decode older backups without errors.

#### 5.1.2 Backup Export (`BackupCreator` & `CreateBackupDialog`)

1. In [`BackupConst.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupConst.kt), include reading statistics whenever `BACKUP_HISTORY` (`0x4`) is set, or add an explicit `BACKUP_READING_STATS = 0x40` flag enabled by default in [`CreateBackupDialog.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/dialog/CreateBackupDialog.kt) and included in automatic backups (`isAutoBackup = true`).
2. In [`BackupCreator.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupCreator.kt), inject `ReadingHistoryStatRepository` and query all rows from `reading_history_stats` inside the backup transaction.
3. Export every row directly without filtering by favorite or live `chapters` rows so statistics for deleted chapters and removed manga survive device transfers.

#### 5.1.3 Backup Restore & Idempotent Merge (`BackupRestorer` & `RestoreHelper`)

Update [`BackupRestorer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestorer.kt) and [`RestoreHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/RestoreHelper.kt):

1. **Direct Restore**: When `backup.backupReadingStats` is non-empty, upsert every row into `reading_history_stats` keyed by `(chapter_url, read_date)` without requiring matching rows in `chapters` or `manga`.
2. **Idempotent Merge Rules**: When a `(chapter_url, read_date)` row already exists locally, merge deterministically so restoring the same backup twice never double-counts reading time:
   - `first_read_at = minOf(existing.firstReadAt, incoming.firstReadAt)` (ignoring `0L`)
   - `last_read_at = maxOf(existing.lastReadAt, incoming.lastReadAt)`
   - `time_read = maxOf(existing.timeRead, incoming.timeRead)`
   - `completed = existing.completed || incoming.completed`
   - `hidden_from_feed = existing.hiddenFromFeed && incoming.hiddenFromFeed`
   - Refresh `manga_id` and `chapter_id` if a matching live row exists in the restored database; otherwise leave them `null`.
3. **Legacy Backup Fallback**: When `backup.backupReadingStats` is empty (older `.tachibk` files), seed `reading_history_stats` from `BackupManga.history` entries even when `dbChaptersMap[url]` is `null`. Derive `read_date` from `BackupHistory.lastRead` in the local timezone and populate snapshot fields from `BackupManga` and `BackupManga.chapters`.
4. **R8 & Wire-Format Tests**: Keep `BackupReadingStat` under `eu.kanade.**` (covered by `app/proguard-rules.pro` `$$serializer` keep rules). Add unit tests for protobuf round-trip encoding, idempotent repeated restore, restore with deleted chapters, and legacy backup fallback seeding.

### 5.2 History Feed Dummy Entries for Removed Chapters

In Phase 2, the History Feed ([`FeedRepositoryImpl.kt`](../../../app/src/main/java/org/nekomanga/data/repository/FeedRepositoryImpl.kt) and [`HistoryCard.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/feed/history/HistoryCard.kt)) can display read-only dummy entries for chapters that were removed from MangaDex:

1. **Query Strategy**: Query `reading_history_stats` with `LEFT JOIN chapters` (on `chapter_url`) and `LEFT JOIN manga` (on `manga_url`), filtering out rows where `hidden_from_feed = 1`.
2. **Live Chapter Present**: Render the normal interactive `HistoryRow` that opens the chapter in the reader.
3. **Chapter Removed (`chapters.id IS NULL`), Manga Present**: Render a muted dummy row using the stored snapshot (`chapter_name`, `chapter_number`, `scanlator`, `last_read_at`). Keep the manga cover clickable to open Manga Details. Tapping the removed chapter row shows a snackbar stating that the chapter is no longer available.
4. **Manga Also Removed (`manga.id IS NULL`)**: Render a placeholder card using `manga_title` and the stored chapter snapshot with a placeholder cover. Tapping the card or chapter row shows a snackbar stating that the manga or chapter is no longer available.
5. **Hiding Without Losing Stats**: Tapping delete on a `HistoryCard` sets `hidden_from_feed = true` instead of deleting the stat row. Re-reading the chapter later resets `hidden_from_feed = false`.

---

## 6. Testing & Verification Plan

1. **Migration Test**: Verify `Migration(46, 47)` on a seeded v46 database containing `manga`, `chapters`, and `history`. Confirm `reading_history_stats` creates all indices and backfills `read_date`, `first_read_at`, `last_read_at`, `time_read`, and `completed`.
2. **Coalescing Unit Tests**: Verify multiple flushes for the same `(chapter_url, read_date)` accumulate `time_read`, keep the earliest `first_read_at`, and advance `last_read_at`. Verify flushes on a new `read_date` create a separate row.
3. **Deletion Survival Tests**: Delete a chapter (and a manga) after recording a reading session. Verify `history` cascades as expected while `reading_history_stats` retains the record.
4. **Incognito & Manual Mark Tests**: Verify incognito reading does not insert rows, and manual `MarkChapters` does not insert rows.
5. **StatsViewModel Tests**: Verify `readDuration`, `startYear`, and `readChapters` remain stable after chapter deletion.
