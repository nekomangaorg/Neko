# Technical Proposal: Personal Series Notes & Page-Level Bookmarks

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader & Library Personalization  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ChapterEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/ChapterEntity.kt) supports a boolean chapter-level `bookmark` flag. [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt) has no column for personal user notes, even though [`MangaBakaListEntry.kt`](../../../app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaListEntry.kt) already models a remote `note` field and AniList/MyAnimeList APIs also support user notes.
>
> **What This Proposal Adds:**
> This proposal adds (1) personal per-series notes with optional tracker synchronization, and (2) page-level bookmarks inside the reader so users can pin specific pages or double-page spreads and jump directly back to them.

---

## 1. Executive Summary & Vision

Readers often want to record quick reminders on a series—such as why they paused it, which arc they reached, or character summaries—and pin favorite art spreads or plot twists inside long chapters. Chapter-level bookmarks only flag an entire chapter, not a specific page.

### The Objective
This proposal introduces **Personal Series Notes** on the Manga Details screen and **Page-Level Bookmarks** inside the Reader and Manga Details screens, persisted in Room and preserved across `.tachibk` backups.

### Key Highlights
1. **Per-Series Personal Notes**: Freeform plain-text notes attached to each manga, editable from Manga Details and searchable in Library search.
2. **Optional Tracker Note Sync**: Syncs series notes with supported trackers (MangaBaka, AniList, MyAnimeList) through an opt-in capability interface on `TrackService`.
3. **Page-Level Bookmarks**: Pin any page index in any chapter with an optional short label (for example, "Chapter 42 color spread") and jump directly to that exact page.
4. **Backup Compatibility**: Extends `BackupManga` with new Neko-range `@ProtoNumber` tags without breaking existing `.tachibk` files.

---

## 2. Architectural Design

```mermaid
graph TD
    MangaScreen[Manga Details Screen] --> NotesController[MangaNotesController]
    ReaderUI[Reader Overlay & Page Menu] --> BookmarkController[ReaderBookmarkController]

    NotesController --> MangaRepo[MangaRepository]
    NotesController --> TrackSync[SyncTrackerNotesUseCase]
    TrackSync --> TrackSvc["TrackService (SupportsNotes)"]

    BookmarkController --> PageBookmarkRepo[PageBookmarkRepository]
    MangaScreen --> PageBookmarkRepo

    MangaRepo --> DB[(Room AppDatabase)]
    PageBookmarkRepo --> DB
```

---

## 3. Database & Data Layer Specifications

### 3.1 `MangaEntity` Note Column

Add a nullable `user_notes` column to [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt):

```kotlin
@ColumnInfo(name = "user_notes") val userNotes: String? = null
```

### 3.2 New Room Entity: `PageBookmarkEntity`

Create `org.nekomanga.data.database.entity.PageBookmarkEntity`:

```kotlin
package org.nekomanga.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "page_bookmarks",
    foreignKeys =
        [
            ForeignKey(
                entity = MangaEntity::class,
                parentColumns = ["id"],
                childColumns = ["manga_id"],
                onDelete = ForeignKey.CASCADE,
            ),
        ],
    indices =
        [
            Index(value = ["manga_id"]),
            Index(value = ["manga_id", "chapter_url", "page_index"], unique = true),
        ],
)
data class PageBookmarkEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0L,
    @ColumnInfo(name = "manga_id") val mangaId: Long,
    @ColumnInfo(name = "chapter_url") val chapterUrl: String,
    @ColumnInfo(name = "chapter_name") val chapterName: String,
    @ColumnInfo(name = "chapter_number") val chapterNumber: Float,
    @ColumnInfo(name = "page_index") val pageIndex: Int,
    @ColumnInfo(name = "label") val label: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
```

Key design choice: Key bookmarks on `chapter_url` (with cascade only on `manga_id`, not `chapters.id`) so a temporary chapter re-sync does not silently destroy pinned page bookmarks.

### 3.3 Room Migration & Exported Schema

Per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md):

1. Increment `AppDatabase` version and register `PageBookmarkEntity::class`.
2. Add a Room `Migration` in [`DatabaseMigrations.kt`](../../../app/src/main/java/org/nekomanga/data/database/migration/DatabaseMigrations.kt) that executes `ALTER TABLE manga ADD COLUMN user_notes TEXT` and creates the `page_bookmarks` table and indices.
3. Commit the exported schema JSON under `app/schemas/org.nekomanga.data.database.AppDatabase/`.

### 3.4 Protobuf Backup Extension

Per [Protobuf Backup Serialization and Wire Compatibility](../../adr/2021-03-03-protobuf-backup-serialization.md), append unused Neko-range tags to [`BackupManga.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupManga.kt) (currently up to `904`):

- `@ProtoNumber(905) var userNotes: String? = null`
- `@ProtoNumber(906) var pageBookmarks: List<BackupPageBookmark> = emptyList()`

Never modify or renumber existing `@ProtoNumber` fields.

### 3.5 Tracker Note Sync Capability

Define an opt-in interface implemented only by trackers whose remote API supports personal notes:

```kotlin
interface NoteSyncableTrackService {
    suspend fun updateNote(track: Track, note: String?): Track
    fun extractRemoteNote(track: Track): String?
}
```

Implementations:
- **MangaBaka**: Maps directly to `MangaBakaListEntry.note`.
- **AniList**: Maps to `SaveMediaListEntry.notes`.
- **MyAnimeList**: Maps to `comments` on list status updates.

Add a preference toggle in [`TrackingSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/TrackingSettingsScreen.kt) (`Sync series notes with trackers`, default `false` to prevent unexpected overwrites).

---

## 4. UI / UX Design Specifications

### 4.1 Series Notes on Manga Details
- Show a compact collapsible **Personal Notes** card below [`DescriptionBlock.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/manga/DescriptionBlock.kt) when a note exists, plus an **Add/Edit Note** action in the Manga Details overflow/bottom sheet.
- Open a Material 3 modal bottom sheet or dialog with a multi-line text field, character counter, Clear button, and optional "Push to trackers" indicator when tracker note sync is enabled.

### 4.2 Page Bookmarks in the Reader
- Add a **Bookmark Page** action to the reader page menu (long-press page sheet) and optional [`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt) entry.
- Single tap toggles a bookmark on the current `pageIndex` immediately with a snackbar action (**Add Label**).
- Add a **Page Bookmarks** tab inside the reader chapter drawer and on Manga Details so users can jump straight to `(chapterUrl, pageIndex)` with one tap.
- Show subtle bookmark tick markers on [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt) for pinned pages in the active chapter.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add `user_notes` to `MangaEntity`, create `PageBookmarkEntity`, DAO, repository, Room migration, and schema JSON.
- [ ] **Step 2**: Add `BackupPageBookmark` and `@ProtoNumber(905)` / `@ProtoNumber(906)` support in `BackupCreator` and `RestoreHelper`.
- [ ] **Step 3**: Extract `MangaNotesController` (per [ViewModel Domain Controller Decomposition](../../adr/2026-12-24-viewmodel-domain-controller-decomposition.md)) and build the notes editor UI on Manga Details.
- [ ] **Step 4**: Add page bookmark toggling, slider indicators, and quick-jump sheet in the reader.
- [ ] **Step 5**: Implement `NoteSyncableTrackService` for MangaBaka, AniList, and MyAnimeList with conflict-safe opt-in preference.
- [ ] **Step 6**: Add Robolectric migration tests, DAO/repository tests, backup round-trip tests, and note sync unit tests.
