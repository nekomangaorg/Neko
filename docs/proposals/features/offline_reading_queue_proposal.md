# Technical Proposal: Offline Reading Queue ("Up Next" / Commute Mode)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Offline & Reading Flow  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko supports per-series downloads (`DownloadNextUnread(1/5/10/20)` in [`MangaDetailsAppBarActions.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/manga/MangaDetailsAppBarActions.kt)), download-ahead while reading (`autoDownloadWhileReading()` in [`DownloadSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DownloadSettingsScreen.kt)), and queue orchestration in [`DownloadManager.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadManager.kt). Chapter transitions in the reader are resolved by [`ResolveChapterNavTargetUseCase.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/domain/ResolveChapterNavTargetUseCase.kt).
>
> **What This Proposal Adds:**
> Neko currently scopes reading sessions and download-ahead to a single manga at a time. Readers cannot build a mixed cross-series "Up Next" playlist for flights, commutes, or offline weekends. This proposal adds a persistent **Offline Reading Queue** with one-tap download preparation and cross-series reader transitions.

---

## 1. Executive Summary & Vision

Before boarding a flight or commute without reliable internet, readers often pick chapters across several different series (for example, 3 chapters of Series A, a one-shot, and 5 chapters of Series B). Today they must open each manga individually, download chapters, and navigate back to the library between every series.

### The Objective
This proposal introduces an **Offline Reading Queue ("Up Next")** where users queue chapters or series in a custom order, prepare them for offline reading with one tap, and read seamlessly across queued items.

### Key Highlights
1. **Cross-Series Playlist**: Queue individual chapters or "Next $N$ unread chapters" from Library, Feed Updates, or Manga Details.
2. **One-Tap Offline Prep**: Enqueue all non-downloaded items in the Reading Queue into [`DownloadManager.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadManager.kt) with an optional chapter count or storage budget cap (for example, "Download up to 250 MB").
3. **Continuous Queue Playback**: Optional reader mode that transitions from the end of one queued chapter directly to the next queued chapter—even across different manga—and removes completed items automatically.
4. **Drag-to-Reorder**: Reorder queued chapters, jump to any entry, or clear finished items from one screen.

---

## 2. Architectural Design

```mermaid
graph TD
    EntryPoints["Library / Feed / Manga Details"] -->|Add to Queue| QueueUC[ManageReadingQueueUseCase]
    QueueScreen[ReadingQueueScreen] --> QueueVM[ReadingQueueViewModel]
    QueueVM --> QueueUC
    QueueVM --> PrepUC[DownloadReadingQueueUseCase]

    QueueUC --> QueueRepo[ReadingQueueRepository]
    QueueRepo --> DB[(Room AppDatabase: reading_queue)]

    PrepUC --> QueueRepo
    PrepUC --> DownloadMgr[DownloadManager]

    ReaderVM[ReaderViewModel] -->|Queue Mode Active| NextTargetUC[ResolveQueueNavTargetUseCase]
    NextTargetUC --> QueueRepo
    ReaderVM -->|On Chapter Completed| QueueRepo
```

---

## 3. Database & Data Layer Specifications

### 3.1 New Room Entity: `ReadingQueueEntity`

Create `org.nekomanga.data.database.entity.ReadingQueueEntity`:

```kotlin
package org.nekomanga.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reading_queue",
    foreignKeys =
        [
            ForeignKey(
                entity = MangaEntity::class,
                parentColumns = ["id"],
                childColumns = ["manga_id"],
                onDelete = ForeignKey.CASCADE,
            ),
            ForeignKey(
                entity = ChapterEntity::class,
                parentColumns = ["id"],
                childColumns = ["chapter_id"],
                onDelete = ForeignKey.CASCADE,
            ),
        ],
    indices =
        [
            Index(value = ["chapter_id"], unique = true),
            Index(value = ["manga_id"]),
            Index(value = ["position"]),
        ],
)
data class ReadingQueueEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0L,
    @ColumnInfo(name = "manga_id") val mangaId: Long,
    @ColumnInfo(name = "chapter_id") val chapterId: Long,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)
```

### 3.2 Room Migration & Exported Schema

Per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md):

1. Increment `AppDatabase` version and register `ReadingQueueEntity::class`.
2. Add a `Migration` in [`DatabaseMigrations.kt`](../../../app/src/main/java/org/nekomanga/data/database/migration/DatabaseMigrations.kt) creating `reading_queue` and its three indices.
3. Commit the exported schema JSON under `app/schemas/org.nekomanga.data.database.AppDatabase/`.

### 3.3 Repository & UseCases

- **`ReadingQueueDao` & `ReadingQueueRepository`**:
  - `observeQueueWithDetails(): Flow<List<ReadingQueueItem>>` (joins `manga` and `chapters`, ordered by `position ASC`).
  - `enqueueChapters(mangaId: Long, chapterIds: List<Long>)` (appends at `MAX(position) + 1`, ignoring duplicates via `OnConflictStrategy.IGNORE`).
  - `reorderQueue(orderedIds: List<Long>)` (transactional position rewrite).
  - `removeByChapterId(chapterId: Long)` and `clearQueue()`.
- **`DownloadReadingQueueUseCase`**:
  - Reads queued items, filters out chapters already present in `DownloadManager`, checks unmetered network preference, and passes missing chapters to `DownloadManager.downloadChapters(...)`.
  - Supports an optional max-chapters or estimated-storage cap for Commute Mode.
- **`ResolveQueueNavTargetUseCase`**:
  - When the reader is launched from the Reading Queue (`EXTRA_QUEUE_MODE = true`), resolves the next queued `(mangaId, chapterId)` across series boundaries instead of calling single-manga `ResolveChapterNavTargetUseCase`.

---

## 4. UI / UX Design Specifications

### 4.1 Adding Items to the Queue
- **Feed Updates**: Add an **Add to Reading Queue** swipe or overflow action on [`UpdatesCard.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/feed/updates/UpdatesCard.kt).
- **Manga Details**: Add **Add to Reading Queue** on chapter row actions and **Queue Next 5 / 10 Unread** in [`MangaDetailsAppBarActions.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/manga/MangaDetailsAppBarActions.kt).
- **Library Multi-Select**: Add **Queue Next Unread** to the Library selection action bar.

### 4.2 Reading Queue Screen (`ReadingQueueScreen`)
- Accessible from a chip/icon in [`FeedScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt) and the navigation menu.
- **Header Bar**: Displays total queued chapters, count of downloaded vs. online-only chapters, **Start Queue** primary CTA, and **Download All** action button.
- **Reorderable List**: Each row shows manga cover, series title, chapter number/name, download status badge, drag handle, and swipe-to-remove.
- **Cross-Series Transition Card**: Inside the reader, display a clear transition page showing the finished series and the next queued series cover/title before advancing.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Create `ReadingQueueEntity`, `ReadingQueueDao`, `ReadingQueueRepository`, Room migration, and exported schema JSON.
- [ ] **Step 2**: Implement `ManageReadingQueueUseCase`, `DownloadReadingQueueUseCase`, and `ResolveQueueNavTargetUseCase` with Injekt constructor defaults.
- [ ] **Step 3**: Build `ReadingQueueViewModel` and `ReadingQueueScreen` with drag-to-reorder and Navigation 3 routing.
- [ ] **Step 4**: Add "Add to Reading Queue" entry points in Feed Updates, Manga Details, and Library multi-select.
- [ ] **Step 5**: Wire queue-mode chapter handoff and auto-dequeue on completion in [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt) and [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt).
- [ ] **Step 6**: Add Room migration tests, reorder transaction tests, download deduplication tests, and cross-series reader transition unit tests.
