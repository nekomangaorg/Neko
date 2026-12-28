# Technical Proposal: Preferred Scanlation Group Priority & Duplicate Folding

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Chapter Management  
**Implementation State:** 🟡 Partially Present Baseline (`BlockScanlator`, Per-Manga Scanlator Filter, and `skipDuplicates` exist; Ordered Group Priority & Duplicate Folding are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko supports blocking scanlation groups globally via [`BlockScanlator.kt`](../../../app/src/main/java/org/nekomanga/usecases/manga/BlockScanlator.kt) and `MangaDexPreferences.blockedGroups()`, filtering scanlators per manga (`MangaEntity.filteredScanlators`), and skipping duplicate chapter numbers in the reader (`ReaderPreferences.skipDuplicates()`).
>
> **What This Proposal Adds:**
> Blocking a group is all-or-nothing—you lose chapters where the blocked group is the *only* translator. Meanwhile, `skipDuplicates` picks whichever chapter appears first in sort order rather than the user's preferred translation quality. This proposal adds an ordered **Preferred Scanlation Group Priority List** (global and per-manga) plus optional **Duplicate Chapter Folding** in Manga Details and the Reader.

---

## 1. Executive Summary & Vision

Popular MangaDex series are frequently translated by 2–4 competing groups (for example, fast speed-scans vs. high-quality typesetters, or official rips vs. fan groups). Readers want their favorite group selected automatically whenever available, while still falling back seamlessly to another group if their preferred group has not uploaded a chapter yet.

### The Objective
Add an ordered **Scanlation Group Priority** ranking (global + per-manga override) that selects the highest-ranked translation for each chapter number and optionally folds alternate versions under an expandable *"Other translations"* row.

### Key Highlights
1. **Drag-to-Rank Priority List**: Reorder preferred groups globally in Settings or per-manga inside Manga Details' chapter filter sheet (reusing `sh.calvin.reorderable:reorderable` already bundled in Neko).
2. **Smart Fallback**: Never hides a chapter if only a non-preferred group translated it—priority only resolves competition when multiple groups share the same chapter number.
3. **Reader & Download Integration**: `skipDuplicates` and `DownloadNextUnread` automatically choose the highest-priority scanlator for each chapter number instead of arbitrary upload order.
4. **Duplicate Folding in Chapter List**: Optional toggle collapses duplicate chapter rows into the primary preferred translation with an expandable badge (`+2 other groups`) so users can switch translations in one tap.

---

## 2. Architectural Design

```mermaid
graph TD
    Prefs["Global Group Priority\n(MangaDexPreferences)"] --> Ranker[RankChapterDuplicatesUseCase]
    MangaOverride["Per-Manga Group Priority\n(MangaEntity)"] --> Ranker
    Chapters["List<ChapterItem>"] --> Ranker

    Ranker -->|"Primary + Folded Alternates"| MangaVM[MangaChapterController]
    Ranker -->|"Preferred Next Chapter"| ReaderNav[ResolveChapterNavTargetUseCase]
    Ranker -->|"Preferred Download Selection"| DownloadUC[DownloadNextUnread]
```

---

## 3. Data & Domain Specifications

### 3.1 Storage

- **Global Priority List**: Add `preferredScanlatorGroups()` (ordered JSON list or ordered delimiter string) in [`MangaDexPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/site/MangaDexPreferences.kt), plus `foldDuplicateChapters()` (`Boolean`, default `false`).
- **Per-Manga Priority Override**: Add nullable `preferred_scanlators: String? = null` column to [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt) via a Room `Migration` and exported schema JSON per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md).

### 3.2 Ranking Algorithm (`RankChapterDuplicatesUseCase`)

Group chapters by normalized `(volume, chapterNumber)` (only for recognized numeric chapters where `chapterNumber >= 0f`; never fold unrecognized/extra chapters without numbers):

1. Build effective priority map: Per-manga preferred groups first, followed by global preferred groups.
2. Score each candidate chapter for the same `chapterNumber`:
   - Lowest index in the effective priority list wins.
   - Tie-breakers (when neither group is in the priority list):
     1. Already downloaded locally.
     2. Not marked unavailable.
     3. Matching user's preferred language order.
     4. Earliest or latest upload timestamp (consistent deterministic order).
3. Output `List<RankedChapterGroup(primary: ChapterItem, alternates: List<ChapterItem>)>`.

### 3.3 Reader & Download Consistency

- When `ReaderPreferences.skipDuplicates()` is enabled, [`ResolveChapterNavTargetUseCase.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/domain/ResolveChapterNavTargetUseCase.kt) picks `primary` from `RankChapterDuplicatesUseCase` for the next chapter number.
- When **Download Next $N$ Unread** runs, deduplicate by chapter number using the highest-priority scanlator so Neko does not download three copies of the same chapter.

---

## 4. UI / UX Design Specifications

- **Global Priority Screen**: Add **Preferred Scanlation Groups** next to Blocked Groups in [`MangaDexSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/MangaDexSettingsScreen.kt) with search/add and drag-handle reordering.
- **Per-Manga Quick Rank**: Inside Manga Details' Filter/Sort bottom sheet, add a **Group Priority** tab pre-populated with groups present on that manga so users can drag their favorite group to #1 in seconds.
- **Folded Chapter Row**: When `foldDuplicateChapters` is active and `alternates.isNotEmpty()`, display a compact clickable pill (`+2 groups`) on [`MangaChapterListItem.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/manga/MangaChapterListItem.kt) that expands inline to reveal alternate uploads.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add `preferred_scanlators` column to `MangaEntity` with Room migration + schema JSON, and add global preference keys in `MangaDexPreferences`.
- [ ] **Step 2**: Implement pure `RankChapterDuplicatesUseCase` with deterministic tie-breakers and Injekt constructor defaults.
- [ ] **Step 3**: Integrate ranking into `MangaChapterController`, `ResolveChapterNavTargetUseCase`, and `DownloadNextUnread`.
- [ ] **Step 4**: Build the drag-to-reorder priority editors (global and per-manga) and the expandable folded-duplicate badge on `MangaChapterListItem`.
- [ ] **Step 5**: Add unit tests covering per-manga override precedence over global priority, single-group non-folding, unnumbered extras, downloaded tie-breaker, and reader duplicate skipping.
