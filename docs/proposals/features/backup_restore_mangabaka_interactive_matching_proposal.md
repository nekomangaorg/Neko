# Technical Proposal: Interactive MangaBaka Matching During Backup Restore

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Backup & MangaBaka Migration  
**Related Issue:** GitHub #1633  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`BackupRestorer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestorer.kt) restores protobuf backups executed by [`BackupRestoreJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestoreJob.kt) and reports progress through [`BackupNotifier.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupNotifier.kt). Backup entries use [`BackupManga.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupManga.kt), [`BackupTracking.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupTracking.kt), and [`BackupMergeManga.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupMergeManga.kt).
>
> Today, `BackupRestorer` expects MangaDex UUIDs inside `BackupManga.url` (normalizing `/manga/` to `/title/`). When a backup contains stale URLs, missing cross-IDs, or non-MangaDex Tachiyomi/Mihon sources, entries are skipped or left unlinked with no interactive recovery path.
>
> **Migration Context:**
> Under [Migrating Primary Metadata & Search to MangaBaka](../migrations/mangabaka_migration_proposal.md), Neko uses the **MangaBaka Series ID** (`/series/{mangabaka_id}`) as canonical series identity and attaches MangaDex as a merged chapter source.
>
> **What This Proposal Adds:**
> This proposal adds a deterministic auto-linking pass followed by a resumable, interactive **Unmatched Backup Entries** review queue and Compose search-and-match screen.

---

## 1. Executive Summary & Vision

When users migrate from older Neko backups or Tachiyomi/Mihon protobuf backups into MangaBaka-backed Neko 4.0, many entries lack a MangaBaka ID. Some have stale MangaDex UUIDs, unmatched tracker IDs (AniList, MyAnimeList, MangaUpdates, Kitsu), or third-party source IDs.

### The Objective
Restore everything that can be matched automatically without blocking the user. Queue unresolved or ambiguous entries into a persistent review queue so users can match them interactively to MangaBaka with full data preservation.

### Key Highlights
1. **Deterministic Auto-Linking First**: Match entries silently by priority order without blocking background `WorkManager` restores.
2. **Resumable Review Queue**: Persist unmatched entries in Room across process death and app restarts.
3. **Interactive MangaBaka Match Screen**: Show backup metadata side by side with live, editable MangaBaka search results.
4. **Full Progress Preservation**: Linking an entry restores read chapters, bookmarks, history, categories, custom cover, tracker links, and merged source links.
5. **Safe Protobuf Compatibility**: Never reuse or renumber existing `@ProtoNumber` tags in [`BackupManga.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupManga.kt).

---

## 2. Architectural Workflow

```mermaid
flowchart TD
    Start["BackupRestoreJob / BackupRestorer"] --> Parse["Decode Protobuf Backup"]
    Parse --> AutoLink["AutoLinkBackupMangaUseCase"]

    AutoLink -->|1. MangaBaka ID| Matched["Restore Directly to Room"]
    AutoLink -->|2. MangaDex UUID| Matched
    AutoLink -->|3. Tracker Cross-ID| Matched
    AutoLink -->|4. Exact Title Match| Matched

    AutoLink -->|Unresolved / Ambiguous| Queue[(Room: unmatched_backup_entries)]
    Queue --> Notify["BackupNotifier: X entries need review"]
    Notify --> Screen["UnmatchedBackupReviewScreen (Navigation 3)"]
    Screen --> Search["MangaBaka Search API (Rate-Limited)"]
    Screen --> Link["Link & Restore (Atomic Transaction)"]
    Screen --> Skip["Skip (Ignore Entry)"]
    Screen --> Defer["Defer for Later"]
    Link --> Matched
```

---

## 3. Auto-Linking & Persistence Design

### 3.1 Deterministic Auto-Link Priority

Run `AutoLinkBackupMangaUseCase` for every `BackupManga` before queueing:

1. **MangaBaka ID**: Match directly when `source == MangaBaka.ID` and URL matches `/series/{id}`.
2. **MangaDex UUID**: Extract UUID from `/title/{uuid}` or `/manga/{uuid}` and resolve via `MangaMappings` or MangaBaka cross-reference.
3. **Tracker Cross-IDs**: Query MangaBaka using external IDs from [`BackupTracking.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupTracking.kt) (AniList, MAL, MangaUpdates, Kitsu).
4. **Exact Title / Alt-Title Match**: Accept only a single unambiguous exact match; send multiple hits to the review queue.

### 3.2 Persistent Queue Entity (`UnmatchedBackupEntryEntity`)

Store unresolved entries in a dedicated Room table so [`BackupRestoreJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestoreJob.kt) completes cleanly in the background:

- `id`: auto-generated primary key.
- `restore_session_id`: groups entries from one restore run.
- `original_title`, `original_source_id`, `original_url`, `thumbnail_url`.
- `chapters_read_count`, `category_names_json`, `trackers_json`, `merge_sources_json`.
- `payload_json`: serialized `BackupManga` snapshot (using `@SerialName` with safe defaults) needed to finish restoring chapters, history, and bookmarks after matching.
- `status`: `PENDING`, `DEFERRED`, `LINKED`, or `SKIPPED`.

### 3.3 Protobuf Safety

Do not modify or renumber existing `@ProtoNumber` fields in [`BackupManga.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupManga.kt), [`BackupTracking.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupTracking.kt), or [`BackupMergeManga.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/BackupMergeManga.kt). Any future backup fields must use new unused tag numbers.

---

## 4. Interactive UI & State Design (Compose + Navigation 3 + Injekt)

### 4.1 Screen Architecture

- Use a type-safe AndroidX Navigation 3 route (`UnmatchedBackupReviewRoute`).
- Wire `UnmatchedBackupReviewViewModel` with constructor-default `Injekt.get()` dependencies.
- Expose an immutable `val`-only `UnmatchedBackupReviewUiState` collected with `collectAsStateWithLifecycle()`.

### 4.2 Card Layout & Actions

Each unmatched entry displays:
- **Backup Card**: Original title, source name, cover preview (Coil 3), read chapter count, categories, and linked trackers.
- **MangaBaka Search Panel**: Editable query field pre-populated with `original_title`, optional filters (type, status, year), and rate-limit-aware search results.
- **Row Actions**:
  - **Link & Restore**: Runs an atomic Room transaction attaching chapters, read progress, bookmarks, categories, custom cover, tracker links, and merged sources to the selected MangaBaka series.
  - **Skip**: Marks the entry `SKIPPED` so it is ignored without deleting the backup file.
  - **Defer**: Marks the entry `DEFERRED` so users can resume later from Backup & Restore settings.
- **Batch Progress & Undo**: Show `X of Y resolved` progress and allow undo/re-match before closing or finalizing the session.

### 4.3 Network & Cancellation Hygiene

- Reuse Neko's existing MangaBaka network stack and token-bucket rate limiter so rapid browsing does not trigger HTTP 429 errors.
- Always rethrow `CancellationException` before logging broad catches with `TimberKt`.

---

## 5. Edge Cases & Failure Modes

| Scenario | Expected Behavior |
| :--- | :--- |
| **Background restore finishes while app is closed** | `BackupRestoreJob` finishes non-interactively and posts a notification via `BackupNotifier` to review unmatched entries. |
| **Process death mid-review** | Resolved and pending states remain persisted in Room; reopening the queue resumes where the user stopped. |
| **Target MangaBaka series already exists in library** | Prompt the user to merge progress and categories into the existing entry or keep the higher read progress. |
| **Offline or MangaBaka API rate limit (HTTP 429)** | Pause search requests with retry backoff, preserve the queue, and allow the user to defer and resume later. |
| **Duplicate titles across manga/manhwa/novel** | Never auto-link ambiguous hits; surface type and year badges in the match screen so the user chooses safely. |

---

## 6. Phased Rollout Plan

- [ ] **Phase 1**: Add `UnmatchedBackupEntryEntity`, DAO, repository, and Room migration with exported schema JSON.
- [ ] **Phase 2**: Implement `AutoLinkBackupMangaUseCase` and wire queue insertion inside [`BackupRestorer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestorer.kt).
- [ ] **Phase 3**: Update [`BackupNotifier.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupNotifier.kt) to link directly to `UnmatchedBackupReviewRoute`.
- [ ] **Phase 4**: Build `UnmatchedBackupReviewScreen` and `UnmatchedBackupReviewViewModel` with live MangaBaka search, Link/Skip/Defer, batch progress, and undo.
- [ ] **Phase 5**: Add atomic merge-into-existing handling, retry backoff, and unit/migration tests.

---

## 7. Verification Plan

- **Unit Tests**: Test auto-link priority order, ambiguity routing, Link/Skip/Defer state transitions, and undo handling.
- **Migration Tests**: Verify Room schema export and migration for `unmatched_backup_entries`.
- **Integration Tests**: Restore a mixed protobuf backup containing valid MangaBaka IDs, legacy MangaDex UUIDs, tracker-only IDs, and unknown third-party sources. Verify zero data loss for chapters, bookmarks, categories, custom covers, trackers, and merged links.
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
