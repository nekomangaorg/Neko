# Technical Proposal: Human-Readable Library Exporter (CSV / Markdown / JSON)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Data Portability & User Tools  
**Implementation State:** 🔴 Completely New Feature (Only Binary `.tachibk` Protobuf Backup Exists Today)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko backs up and restores app data using gzipped binary `.tachibk` protobuf files in [`BackupCreator.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupCreator.kt) and [`DataStorageSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt). Binary `.tachibk` backups are great for app restores, but users cannot open them in spreadsheets, share a category reading list with friends, or import them into Obsidian, Notion, or personal scripts.
>
> **What This Proposal Adds:**
> This proposal adds a lightweight, read-only **Export Library List** tool supporting **CSV**, **Markdown**, and **JSON** formats, scoped globally or to selected categories.

---

## 1. Executive Summary & Vision

Readers frequently want to share their favorite manga list on Discord/Reddit, analyze reading stats in Google Sheets or Excel, or archive their catalog in plain-text note systems like Obsidian or Notion. Today, exporting a human-readable list requires manual copy-pasting or external `.tachibk` decoder scripts.

### The Objective
Add an **Export Library List** action in [`DataStorageSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt) (and optional per-category export) that streams clean, standards-compliant **CSV**, **Markdown**, or **JSON** files through Android's Storage Access Framework (`ActivityResultContracts.CreateDocument`).

### Key Highlights
1. **Three Portable Formats**:
   - **CSV (RFC 4180)**: Opens cleanly in Excel / Google Sheets (with UTF-8 BOM option and formula-injection escaping).
   - **Markdown (`.md`)**: Clean grouped tables or checklists by category with clickable MangaDex / external tracker links, ideal for GitHub, Reddit, Obsidian, and Notion.
   - **JSON (`.json`)**: Pretty-printed `@Serializable` schema with full metadata, categories, chapter progress, and external IDs for personal scripts.
2. **Flexible Scope**: Export the entire library or pick specific categories (`TriStateListDialog`), and choose optional columns (external links, read/total chapters, genres, dates added, personal notes).
3. **Zero Database Migration**: Reads directly from existing Room repositories (`MangaRepository`, `CategoryRepository`, `ChapterRepository`, `TrackRepository`).
4. **Clear Separation From `.tachibk`**: Clearly labeled as a portable list export (not a restore backup) so users never confuse it with `.tachibk`.

---

## 2. Architectural Design

```mermaid
graph TD
    SettingsUI["DataStorageSettingsScreen -> ExportLibraryDialog"] --> VM[DataStorageSettingsViewModel]
    VM --> UseCase[ExportLibraryListUseCase]

    UseCase --> MangaRepo[MangaRepository]
    UseCase --> CatRepo[CategoryRepository]
    UseCase --> TrackRepo[TrackRepository]

    UseCase --> Formatter{"LibraryExportFormatter"}
    Formatter -->|CSV| CsvFmt[CsvLibraryFormatter]
    Formatter -->|Markdown| MdFmt[MarkdownLibraryFormatter]
    Formatter -->|JSON| JsonFmt[JsonLibraryFormatter]

    Formatter -->|"Stream via ContentResolver"| SAF["SAF CreateDocument URI"]
```

---

## 3. Domain & Format Specifications

### 3.1 Export Options & DTO Model

Create models in `org.nekomanga.domain.export`:

```kotlin
package org.nekomanga.domain.export

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class LibraryExportFormat(val extension: String, val mimeType: String) {
    Csv("csv", "text/csv"),
    Markdown("md", "text/markdown"),
    Json("json", "application/json"),
}

@Immutable
data class LibraryExportOptions(
    val format: LibraryExportFormat = LibraryExportFormat.Csv,
    val selectedCategoryIds: Set<Int> = emptySet(), // empty = all library manga
    val includeExternalLinks: Boolean = true,
    val includeReadingProgress: Boolean = true,
    val includeGenres: Boolean = false,
)

@Serializable
data class ExportedMangaEntry(
    @SerialName("title") val title: String,
    @SerialName("author") val author: String? = null,
    @SerialName("artist") val artist: String? = null,
    @SerialName("status") val status: String,
    @SerialName("categories") val categories: List<String> = emptyList(),
    @SerialName("chapters_read") val chaptersRead: Int = 0,
    @SerialName("chapters_total") val chaptersTotal: Int = 0,
    @SerialName("source_url") val sourceUrl: String,
    @SerialName("mal_id") val malId: String? = null,
    @SerialName("anilist_id") val anilistId: String? = null,
    @SerialName("kitsu_id") val kitsuId: String? = null,
    @SerialName("mangaupdates_id") val mangaUpdatesId: String? = null,
    @SerialName("genres") val genres: List<String> = emptyList(),
)
```

Keep `@Serializable` models under `org.nekomanga.**` with `@SerialName` annotations and safe defaults for R8 compatibility.

### 3.2 Formatter Safety Rules

- **CSV Escaping**: Follow RFC 4180 quoting for commas, quotes, and newlines. Prefix cell values starting with `=`, `+`, `-`, or `@` with a single quote (`'`) to prevent spreadsheet CSV formula injection when opening untrusted manga titles in Excel/Sheets.
- **Markdown Escaping**: Escape pipe (`|`) and newline characters inside table cells so multi-line titles or alt titles never break GFM tables.
- **Streaming & Memory Safety**: Write to `BufferedWriter` on `Dispatchers.IO` rather than building giant concatenated strings in memory, and always rethrow `CancellationException` before logging failures with `TimberKt`.

---

## 4. UI / UX Design Specifications

- **Settings Entry ([`DataStorageSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt))**: Add an **Export library list** row inside the Backup & Restore group (with clear subtitle: *"Export readable CSV, Markdown, or JSON list — not for app restore"*).
- **Export Dialog (`ExportLibraryDialog`)**:
  - Format selector (`SegmentedButton` / `RadioButton` rows): **CSV**, **Markdown**, **JSON**.
  - Category filter button (defaults to *All categories*).
  - Checkboxes for optional fields (*Include reading progress*, *Include tracker links*, *Include genres*).
  - Confirm launches `ActivityResultContracts.CreateDocument(format.mimeType)` with suggested filename `neko_library_yyyy-MM-dd.<ext>`.
- **Completion Feedback**: Show a snackbar/toast confirming exported series count (for example, *"Exported 248 titles to neko_library_2026-12-27.csv"*) with a **Share** action.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Define `LibraryExportFormat`, `LibraryExportOptions`, `ExportedMangaEntry`, and pure `CsvLibraryFormatter`, `MarkdownLibraryFormatter`, and `JsonLibraryFormatter`.
- [ ] **Step 2**: Implement `ExportLibraryListUseCase` with Injekt constructor defaults and streaming `OutputStream` writing on `Dispatchers.IO`.
- [ ] **Step 3**: Build stateless `ExportLibraryDialog` composable and add the **Export library list** action in [`DataStorageSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt).
- [ ] **Step 4**: Add unit tests for CSV RFC 4180 escaping, spreadsheet formula-injection sanitization, Markdown table pipe escaping, JSON round-trip decoding, and category filtering.
