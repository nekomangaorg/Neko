# Technical Proposal: In-App "Library Update Error" Viewer

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reliability & Diagnostics  
**Implementation State:** 🟡 Partially Present Baseline (`LibraryUpdateJob.kt` logs plain-text cache files and `LibraryUpdateNotifier.kt` opens them via external viewer; Structured JSON Report & In-App Viewer are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`LibraryUpdateJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateJob.kt) (L151, L154, L733-L804) tracks `failedUpdates: MutableMap<Manga, String?>` and `skippedUpdates: MutableMap<LibraryManga, String?>`. It writes plain text to `context.createFileInCacheDir("neko_update_errors.txt")` and `"neko_update_skipped.txt"`. Each file groups titles under `! <error>\n    - <manga title>`. No manga ID, timestamp, error category, or exception detail is saved.
>
> [`LibraryUpdateNotifier.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateNotifier.kt) (L101-L173) passes the cache `FileProvider` URI to `NotificationReceiver.openErrorOrSkippedLogPendingActivity()` (`NotificationReceiver.kt:L777`). That action launches an external text viewer. Step 6b ([`decouple_library_update_logging_and_notifications_proposal.md`](../decoupling/decouple_library_update_logging_and_notifications_proposal.md)) already wrapped `writeErrorFileToUri()` in `try-catch` and unified `showStatusNotification()`.
>
> Navigation uses Navigation 3 (`@Serializable sealed interface Screen : NavKey`) in [`Screens.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/Screens.kt) (L7-L69), with `Screens.Library`, `Screens.Manga(mangaId)`, and `Screens.Settings.{Main, Library, Debug, Advanced}`. [`MainScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/MainScreen.kt) (L45), [`SettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/SettingsScreen.kt) (L58), [`MainActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt) (L315), and [`MainActivityViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivityViewModel.kt) (L39-L44) handle `NavBackStack<NavKey>` and deep links.
>
> **What This Proposal Adds:**
> This proposal replaces volatile cache text files with a versioned, structured JSON report in app-internal `filesDir`. It adds an in-app **Library Update Error Viewer** (`Screens.LibraryUpdateErrors`) with filtering, manga navigation, retry actions, and sanitized report export.

---

## 1. Executive Summary & Vision

Users cannot act on library update errors in an external text viewer. They cannot tap a failed manga, retry it, or tell a network outage from a skipped filter rule. Plain-text files in the cache directory also disappear when Android clears app cache.

### The Objective
Store the last library update report as structured, versioned JSON in app-internal `filesDir`. Show that report inside Neko on a dedicated Navigation 3 screen (`Screens.LibraryUpdateErrors`).

### Key Highlights
1. **Durable Structured Report**: Save `last_library_update_report.json` atomically in `filesDir` using `kotlinx.serialization` with no Room schema migration.
2. **Rich Error Metadata**: Record `mangaId`, `mangaTitle`, source or merged info, kind (`ERROR` or `SKIPPED`), error category, user message, optional technical detail, and timestamps.
3. **In-App Viewer & Deep Links**: Open `Screens.LibraryUpdateErrors` from the update notification, the Library screen, or Settings.
4. **Actionable Recovery**: Tap entries to open `Screens.Manga(mangaId)`, retry single or bulk failed manga, export sanitized plain-text/Markdown reports, or clear the report.

---

## 2. Architectural Design

```mermaid
graph TD
    Job[LibraryUpdateJob] --> SaveUC[SaveLibraryUpdateReportUseCase]
    SaveUC --> Store["last_library_update_report.json (filesDir, atomic write)"]
    SaveUC --> Cleanup["Delete legacy cache .txt files"]

    Job --> Notifier[LibraryUpdateNotifier]
    Notifier -->|"Deep link intent"| MainAct[MainActivity / MainActivityViewModel]
    MainAct -->|"Screens.LibraryUpdateErrors"| Viewer[LibraryUpdateErrorsScreen]

    LibraryScreen[LibraryScreen] -->|"Overflow / error indicator"| Viewer
    SettingsScreen["SettingsScreen (Library / Advanced)"] -->|"Last update report row"| Viewer

    Viewer --> VM[LibraryUpdateErrorsViewModel]
    VM --> GetUC[GetLastLibraryUpdateReportUseCase]
    VM --> ExportUC[ExportLibraryUpdateReportUseCase]
    GetUC --> Store
    ExportUC -->|"Plain-text / Markdown"| Share["Clipboard / Share Sheet"]
    VM -->|"Tap item"| MangaScreen["Screens.Manga(mangaId)"]
    VM -->|"Retry single / bulk"| Job
```

---

## 3. Data Format & Serialization Specifications

### 3.1 Storage Location & Legacy Cleanup

- Store the report at `<filesDir>/library_update/last_library_update_report.json`.
- Write to a temporary file first (`last_library_update_report.json.tmp`). Flush, sync, and rename it atomically onto the target file.
- Delete legacy cache files (`neko_update_errors.txt` and `neko_update_skipped.txt`) after a successful save or on startup cleanup.
- Do not require a Room database schema migration.

### 3.2 Versioned JSON Schema (`org.nekomanga.**`)

Annotate all JSON fields with `@SerialName`. Give optional fields safe defaults. Keep classes under `org.nekomanga.domain.library.update` so existing R8 rules keep `$$serializer` classes.

```kotlin
package org.nekomanga.domain.library.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class UpdateReportEntryKind {
    @SerialName("error")
    ERROR,

    @SerialName("skipped")
    SKIPPED,
}

@Serializable
enum class UpdateErrorCategory {
    @SerialName("network")
    NETWORK,

    @SerialName("rate_limited")
    RATE_LIMITED,

    @SerialName("auth")
    AUTH,

    @SerialName("source_unavailable")
    SOURCE_UNAVAILABLE,

    @SerialName("parse")
    PARSE,

    @SerialName("skipped_filter")
    SKIPPED_FILTER,

    @SerialName("unknown")
    UNKNOWN,
}

@Serializable
data class LibraryUpdateReport(
    @SerialName("schema_version") val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    @SerialName("started_at_epoch_ms") val startedAtEpochMs: Long = 0L,
    @SerialName("completed_at_epoch_ms") val completedAtEpochMs: Long = 0L,
    @SerialName("trigger") val trigger: String = "manual",
    @SerialName("total_attempted") val totalAttempted: Int = 0,
    @SerialName("error_count") val errorCount: Int = 0,
    @SerialName("skipped_count") val skippedCount: Int = 0,
    @SerialName("entries") val entries: List<LibraryUpdateReportEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class LibraryUpdateReportEntry(
    @SerialName("manga_id") val mangaId: Long,
    @SerialName("manga_title") val mangaTitle: String,
    @SerialName("source_name") val sourceName: String = "MangaDex",
    @SerialName("is_merged") val isMerged: Boolean = false,
    @SerialName("kind") val kind: UpdateReportEntryKind = UpdateReportEntryKind.ERROR,
    @SerialName("error_category") val errorCategory: UpdateErrorCategory = UpdateErrorCategory.UNKNOWN,
    @SerialName("message") val message: String = "",
    @SerialName("technical_detail") val technicalDetail: String? = null,
    @SerialName("occurred_at_epoch_ms") val occurredAtEpochMs: Long = 0L,
)
```

### 3.3 On-Demand Plain-Text / Markdown Formatter

- Add `ExportLibraryUpdateReportUseCase` to format a `LibraryUpdateReport` into sanitized plain text or Markdown.
- Strip tokens, cookies, and auth headers before export.
- Use this output for the Copy and Share actions. Do not write static `.txt` files during the update job.

---

## 4. In-App Viewer & Entry Points

### 4.1 Navigation 3 Route & Entry Points

Add `Screens.LibraryUpdateErrors` to [`Screens.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/Screens.kt) under the existing `@Serializable sealed interface Screen : NavKey`.

Wire three entry points:
1. **Notification Deep Link**: Update [`LibraryUpdateNotifier.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateNotifier.kt) to launch `MainActivity` with a deep link intent targeting `Screens.LibraryUpdateErrors`. Stop launching an external text viewer.
2. **Library Screen**: Show a subtle last-update error indicator or overflow menu item in [`LibraryScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/LibraryScreen.kt) when the saved report has entries.
3. **Settings**: Add a **Last Library Update Report** row under Settings → Library (or Settings → Advanced) in [`SettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/SettingsScreen.kt).

### 4.2 Viewer UI Components & Interactions

- **Summary Header**: Show trigger type, completion timestamp, total attempted count, error count, and skipped count.
- **Filter Chips**: Filter by `All`, `Errors`, `Skipped`, and `UpdateErrorCategory`.
- **View Toggle**: Switch between a flat manga list and a list grouped by `errorCategory` or `message`.
- **Entry Row**: Display the cover thumbnail with Coil 3 (`coil3.*`), manga title, source/merged badge, user-facing message, and timestamp. Tap the row to open `Screens.Manga(mangaId)`.
- **Expandable Technical Detail**: Expand a row to view the optional `technicalDetail` text with a copy button.
- **Retry Actions**: Provide a single-item **Retry** button and a bulk **Retry Failed** action that triggers `LibraryUpdateJob` for affected manga IDs.
- **Report Actions**: Provide **Copy / Share** (using `ExportLibraryUpdateReportUseCase`) and **Clear Report** actions in the top app bar.
- **Empty State**: Show a clean empty state when no report exists or after the user clears it.

---

## 5. Architecture & Stack Guardrails

- **Dependency Injection**: Use `Injekt` with constructor defaults (`Injekt.get()`). Do not use Hilt, Dagger, or Koin.
- **Pure Domain UseCases**: Extract three testable UseCases with no Android UI dependencies:
  - `SaveLibraryUpdateReportUseCase`
  - `GetLastLibraryUpdateReportUseCase`
  - `ExportLibraryUpdateReportUseCase`
- **Compose State & Styling**:
  - Hoist state out of child Composables.
  - Collect `StateFlow` with `collectAsStateWithLifecycle()`.
  - Keep UI state models as immutable `val`-only `data class`es.
  - Use `Size` tokens, `Gap`, `MaterialTheme.colorScheme`, and `app/src/main/res/values/strings.xml`.
  - Do not modify localized `values-*/strings.xml` files.
- **Logging & Coroutines**:
  - Log errors with `TimberKt`. Never use `android.util.Log`, `println`, or raw `Timber`.
  - Always rethrow `CancellationException` (`if (e is CancellationException) throw e`) before broad `catch` blocks.

---

## 6. Phased Implementation Plan & Milestones

- [ ] **Phase 1 — Domain Models & Atomic Report Storage**: Add `@Serializable` models in `org.nekomanga.domain.library.update`. Implement `SaveLibraryUpdateReportUseCase`, `GetLastLibraryUpdateReportUseCase`, and `ExportLibraryUpdateReportUseCase` with atomic writes and legacy cache `.txt` cleanup.
- [ ] **Phase 2 — Job Integration & Notification Deep Link**: Update `LibraryUpdateJob.kt` to classify errors and save `last_library_update_report.json`. Update `LibraryUpdateNotifier.kt`, `MainActivity.kt`, and `MainActivityViewModel.kt` to deep-link to `Screens.LibraryUpdateErrors`.
- [ ] **Phase 3 — In-App Viewer UI**: Build `LibraryUpdateErrorsViewModel` and stateless `LibraryUpdateErrorsScreen` with summary header, filter chips, Coil 3 thumbnails, expandable details, retry, export, clear, and empty state. Wire Library and Settings entry points.
- [ ] **Phase 4 — Verification & Edge-Case Hardening**: Run unit tests, `ktfmtFormat`, `lintDebug`, and `assembleDebug`. Verify R8 serialization keeps `$$serializer` classes.

---

## 7. Testing & Edge Cases

- **Corrupt or Unreadable JSON**: Return an empty/error fallback state when `last_library_update_report.json` fails to parse. Log the failure with `TimberKt` and allow the user to clear it.
- **Legacy File Fallback**: Delete `neko_update_errors.txt` and `neko_update_skipped.txt` cleanly without crashing if they are missing or locked.
- **Deleted Manga IDs**: Handle entries whose `mangaId` no longer exists in the library DB. Show a disabled/placeholder cover and a snackbar message on tap instead of crashing.
- **Empty State**: Verify the viewer shows the empty state when no report exists, when a report has zero entries, or after **Clear Report**.
- **Large Error Lists**: Use lazy lists (`LazyColumn` with stable keys) so reports with hundreds or thousands of entries scroll smoothly without jank.
- **Atomic File Writes**: Test that an interrupted write leaves the previous `last_library_update_report.json` intact and does not leave stale `.tmp` files behind.
