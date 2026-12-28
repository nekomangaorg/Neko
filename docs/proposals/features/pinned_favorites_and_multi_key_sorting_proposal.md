# Technical Proposal: Pinned Favorites & Multi-Key Library Sorting

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Library Power-Tools  
**Implementation State:** 🟡 Partially Present Baseline (Single-Key `LibrarySort` and `LibraryMangaItemComparator` exist; Pinning and Secondary Sort are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko sorts library items using [`LibrarySort.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibrarySort.kt) and [`LibraryMangaItemComparator.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryMangaItemComparator.kt), backed by `LibraryPreferences.sortingMode()` and per-category sort flags. [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt) tracks `favorite: Boolean`, but has no pinned flag.
>
> **What This Proposal Adds:**
> This proposal adds (1) **Pinned Favorites** so users can pin active series to the top of any library category regardless of active sort order, and (2) **Multi-Key Library Sorting** with a configurable secondary tie-breaker sort key (for example, *Unread Count -> Last Read* or *Status -> Alphabetical*).

---

## 1. Executive Summary & Vision

Users with large categories often juggle 2–5 currently active reads alongside hundreds of older or paused titles. Today, sorting by *Alphabetical* or *Unread Count* buries those active reads deep in the grid. Likewise, single-key sorts frequently produce large ties (for example, dozens of manga with `0` unread chapters or identical `Status`), defaulting only to title order rather than the user's preferred tie-breaker.

### The Objective
Add **Pinned Favorites** and a **Secondary Sort Key** to Neko's library sorting pipeline with zero UI clutter and clean `.tachibk` backup support.

### Key Highlights
1. **Pin to Top**: Pin any library manga via long-press selection bar or Manga Details overflow menu; pinned items always sort first within each category (ordered by pin timestamp or active sort).
2. **Configurable Secondary Sort**: Pick a tie-breaker sort key and direction in [`LibraryBottomSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryBottomSheet.kt) (for example, Primary: *Unread Count Desc*, Secondary: *Last Read Desc*).
3. **Visual Pin Indicator**: Displays a subtle pin badge on library cover cards when pinned.
4. **Backup Support**: Persists `pinned` in Room and appends an optional Neko-range `@ProtoNumber` field to `BackupManga`.

---

## 2. Database, Domain & Comparator Specifications

### 2.1 Room Schema Extension (`MangaEntity`)

Add a non-null default column to [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt):

```kotlin
@ColumnInfo(name = "pinned", defaultValue = "0") val pinned: Boolean = false,
```

Add a Room `Migration` executing `ALTER TABLE manga ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0` and commit the exported schema JSON per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md).

### 2.2 Preferences (`LibraryPreferences.kt`)

Add two preferences to [`LibraryPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/library/LibraryPreferences.kt):

- `secondarySortingMode()` (`Int`, default `LibrarySort.Title.mainValue`).
- `secondarySortAscending()` (`Boolean`, default `true`).

### 2.3 Comparator Chain (`LibraryMangaItemComparator.kt`)

Update [`LibraryMangaItemComparator.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryMangaItemComparator.kt) to evaluate comparisons in strict precedence:

```mermaid
flowchart LR
    P["1. Pinned State\n(pinned == true first)"] --> Primary["2. Primary LibrarySort\n(Ascending / Descending)"]
    Primary -->|"Tie (== 0)"| Secondary["3. Secondary LibrarySort\n(Ascending / Descending)"]
    Secondary -->|"Tie (== 0)"| Fallback["4. Stable Title Fallback\n(Deterministic Order)"]
```

- Keep `LibrarySort.DragAndDrop` respecting manual category order while still floating pinned items above unpinned items (or making pin precedence explicit).

---

## 3. UI / UX Design Specifications

- **Library Selection Bar**: Add a **Pin / Unpin** action icon to the multi-select bottom bar when one or more library manga are selected.
- **Manga Details**: Add **Pin in Library** / **Unpin** toggle in Manga Details actions (visible only when `manga.favorite == true`).
- **Library Sort Sheet**: Under the existing Sort tab in [`LibraryBottomSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryBottomSheet.kt), add a collapsible **Secondary Sort (Tie-Breaker)** selector that excludes the currently active primary sort key.
- **Cover Badge**: Render a compact `MaterialTheme.colorScheme.secondaryContainer` pin badge in the top corner of pinned manga cards alongside existing unread/download badges.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Add `pinned` column to `MangaEntity`, Room migration, DAO update method, and exported schema JSON.
- [ ] **Step 2**: Add `secondarySortingMode()` and `secondarySortAscending()` to `LibraryPreferences` and update `LibraryMangaItemComparator`.
- [ ] **Step 3**: Add Pin/Unpin actions to Library multi-select and Manga Details, plus the Secondary Sort selector in `LibraryBottomSheet`.
- [ ] **Step 4**: Add `@ProtoNumber` backup/restore preservation for `pinned` per [Protobuf Backup Serialization and Wire Compatibility](../../adr/2021-03-03-protobuf-backup-serialization.md).
- [ ] **Step 5**: Add Robolectric migration tests and unit tests covering pinned ordering, tie-breaker cascades, ascending/descending combinations, and `DragAndDrop` interaction.
