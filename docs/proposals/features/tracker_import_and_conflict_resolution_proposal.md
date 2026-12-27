# Technical Proposal: Tracker Import & Conflict Resolution Center

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Tracking & Migration  
**Implementation State:** 🟡 Partially Present Baseline (5 External Trackers + MDList & `TrackSyncProcessor` exist; Bulk Import & Conflict Center are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko supports tracking with AniList, MyAnimeList, Kitsu, MangaUpdates, MangaBaka, and MDList via [`TrackManager.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/track/TrackManager.kt), [`TrackingSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/TrackingSettingsScreen.kt), and [`TrackSyncProcessor.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/jobs/tracking/TrackSyncProcessor.kt). Offline external-ID mapping exists in [`MangaMappings.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/manga/MangaMappings.kt).
>
> **What This Proposal Adds:**
> Currently, users can only pull follows from MangaDex (`FollowsSyncProcessor`), and `syncChaptersWithTracker` silently marks chapters read without surfacing conflicts between local progress and multiple trackers. This proposal adds (1) bulk **Import from Tracker** into Neko's library, and (2) a **Tracker Conflict Resolution Center**.

---

## 1. Executive Summary & Vision

New users arriving from AniList, MyAnimeList, Kitsu, MangaUpdates, or MangaBaka often maintain hundreds of manga entries externally. Adding them one by one is tedious. Meanwhile, long-time users who read across multiple devices or trackers frequently end up with diverging chapter counts or statuses (for example, Local Ch. 42, AniList Ch. 38, and MangaBaka Ch. 45).

### The Objective
This proposal adds two workflows under Tracking Settings:
1. **Bulk Tracker Import**: Fetches a logged-in user's full remote manga list, matches entries to Neko titles via [`MangaMappings.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/manga/MangaMappings.kt), and imports selected titles with categories, read progress, and tracker bindings.
2. **Sync Conflict Center**: Compares local progress and status against all linked trackers and lets users resolve mismatches selectively or in bulk.

### Key Highlights
1. **Dry-Run Import Preview**: Displays matched, already-in-library, and unmatched remote entries before modifying the database.
2. **Status-to-Category Mapping**: Maps remote statuses (Reading, Plan to Read, On Hold, Completed, Dropped) to Neko categories during import.
3. **Multi-Tracker Conflict Matrix**: Highlights discrepancies in chapter number, reading status, and score across Local and each connected tracker.
4. **MangaBaka Migration Synergy**: Directly supports onboarding and cross-service reconciliation ahead of [Migrating Primary Metadata & Search to MangaBaka](../migrations/mangabaka_migration_proposal.md).

---

## 2. Architectural Design

```mermaid
graph TD
    UI["TrackingSettings / Import & Conflict Screens"] --> VM[TrackerReconcileViewModel]

    VM --> ImportUC[ImportTrackerListUseCase]
    VM --> AuditUC[DetectTrackerConflictsUseCase]
    VM --> ResolveUC[ResolveTrackerConflictsUseCase]

    ImportUC --> TrackSvc["TrackService (FetchUserLibrary)"]
    ImportUC --> Mappings[MangaMappings]
    ImportUC --> MangaRepo[MangaRepository]
    ImportUC --> TrackRepo[TrackRepository]

    AuditUC --> ChapterRepo[ChapterRepository]
    AuditUC --> TrackRepo
    ResolveUC --> UpdateTrack[UpdateTrackingService]
    ResolveUC --> MarkChapters[MarkPreviousChaptersUseCase]
```

---

## 3. Domain & Network Specifications

### 3.1 Remote Library Fetch Capability

Add a capability interface for trackers that support listing the authenticated user's manga library:

```kotlin
interface LibraryImportableTrackService {
    suspend fun fetchUserMangaList(): Result<List<RemoteTrackLibraryEntry>, ResultError>
}

@Immutable
data class RemoteTrackLibraryEntry(
    val serviceId: Int,
    val remoteId: Long,
    val title: String,
    val status: Int,
    val lastChapterRead: Float,
    val score: Float,
    val startedReadingDate: Long,
    val finishedReadingDate: Long,
)
```

Use Neko's existing Sandwich + `kotlin-result` error pipeline per [Typed Network Error Pipeline with Sandwich and kotlin-result](../../adr/2022-09-15-sandwich-kotlin-result-network-errors.md).

### 3.2 Resolution & Matching Pipeline (`ImportTrackerListUseCase`)

1. Fetch remote entries with pagination and rate-limit respect.
2. For each `RemoteTrackLibraryEntry`, look up the canonical Neko/MangaDex ID via [`MangaMappings.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/manga/MangaMappings.kt) using the tracker's external ID (`mal_id`, `al_id`, `kt_id`, `mu_id`, `mb_id`).
3. Classify each item into:
   - `MatchedNew`: Not yet in local library; ready to favorite and link.
   - `MatchedExisting`: Already in local library; offer to bind missing tracker record or sync progress.
   - `Unmatched`: No mapping entry found; allow optional manual search fallback or skip.
4. Execute import inside a background `WorkManager` job (`TrackerImportJob`) with progress notifications so large lists (1,000+ series) survive screen rotation or app backgrounding.

### 3.3 Conflict Detection & Resolution Models

```kotlin
package org.nekomanga.domain.track

import androidx.compose.runtime.Immutable

enum class ConflictResolutionStrategy {
    PushLocalToAllTrackers,
    PullHighestChapterToAll,
    PullSelectedTracker,
    Ignore,
}

@Immutable
data class TrackerSnapshot(
    val serviceId: Int,
    val serviceName: String,
    val lastChapterRead: Float,
    val statusLabel: String,
    val score: Float,
)

@Immutable
data class MangaTrackerConflict(
    val mangaId: Long,
    val mangaTitle: String,
    val coverUrl: String?,
    val localHighestChapterRead: Float,
    val trackers: List<TrackerSnapshot>,
    val hasChapterMismatch: Boolean,
    val hasStatusMismatch: Boolean,
)
```

- **Local Chapter Calculation**: Compute `localHighestChapterRead` using the same numeric chapter rules already used by `UpdateTrackingService` and `RefreshTrackingUseCase`.
- **Safe Bulk Actions**: Require explicit confirmation before bulk-marking local chapters read or pushing overwrites to remote services.

---

## 4. UI / UX Design Specifications

### 4.1 Import Wizard (`TrackerImportScreen`)
- **Step 1 (Select Source)**: Pick any logged-in tracker (AniList, MAL, Kitsu, MangaUpdates, MangaBaka).
- **Step 2 (Filter & Category Mapping)**: Choose which remote statuses to import, map each status to a local category, and toggle "Mark chapters up to tracker progress as read".
- **Step 3 (Review Preview)**: Shows summary counts (`Matched: 142`, `Already in Library: 38`, `Unmatched: 11`) with checkboxes to exclude individual items before starting import.

### 4.2 Conflict Resolution Center (`TrackerConflictsScreen`)
- Reachable from [`TrackingSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/TrackingSettingsScreen.kt) via **Review Sync Conflicts**.
- **Top Filter Chips**: All Conflicts, Behind Local (tracker needs push), Ahead of Local (tracker has newer progress), Multi-Tracker Disagreement.
- **Conflict Card**: Shows manga cover, title, local chapter badge, and one chip per linked tracker with its chapter count.
- **Quick Actions per Card**: **Push Local**, **Pull Highest**, or expand to choose a specific tracker as source of truth.
- **Bulk Footer Bar**: Apply **Push Local to Trackers** or **Sync to Highest Chapter** across filtered conflicts with a progress bar.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Define `LibraryImportableTrackService`, `RemoteTrackLibraryEntry`, and `MangaTrackerConflict` models in `org.nekomanga.domain.track`.
- [ ] **Step 2**: Implement `fetchUserMangaList()` for MangaBaka and AniList first, followed by MyAnimeList, Kitsu, and MangaUpdates.
- [ ] **Step 3**: Implement `ImportTrackerListUseCase`, `TrackerImportJob` (WorkManager), `DetectTrackerConflictsUseCase`, and `ResolveTrackerConflictsUseCase`.
- [ ] **Step 4**: Build `TrackerImportScreen` and `TrackerConflictsScreen` with hoisted `@Immutable` state and Navigation 3 routes.
- [ ] **Step 5**: Add unit tests for mapping resolution, status-to-category assignment, conflict detection edge cases (fractional chapters, unmapped tracks), and WorkManager cancellation handling.
