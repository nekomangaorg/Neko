# Technical Proposal: Automated Smart-Merge Chapter Gap Engine

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.1 Content & Automation  
**Implementation State:** 🟡 Partially Present Baseline (Missing Gap Detection & Manual Merge exist; Autonomous Gap Resolver is New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko calculates missing chapter gaps with [`List<ChapterItem>.getMissingChapters()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/chapter/ChapterExtensions.kt#L15). It supports library filtering for missing chapters with [`LibraryPreferences.filterMissingChapters()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/domain/library/LibraryPreferences.kt#L202). It warns readers during chapter transitions in [`MissingChapters.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/MissingChapters.kt#L9). It also supports manual source merging with [`MergeMangaRepository`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/database/repository/MergeMangaRepository.kt) across Komga, Suwayomi, WeebCentral, Atsumaru, Toonily, Comix, ProjectSuki, and MangaBall.
>
> **What This Proposal Adds:**
> This proposal adds full automation. Currently, users must search each secondary source manually for every title to fill missing chapters. The new resolver queries fallback sources in priority order and verifies missing chapter intervals. It supports one-click batch merging and automatic background gap filling during library updates.

---

## 1. Executive Summary & Vision

MangaDex often lacks chapters in popular series because of license takedowns, DMCA notices, or group removals. Neko detects missing chapter gaps and supports manual source merging. However, users must search every third-party source manually for each title to fill those gaps.

### The Objective
This proposal defines an **Autonomous Chapter Gap Resolution Engine (Smart-Merge Engine)**. The engine scans library titles for missing chapter gaps and queries configured fallback sources. It matches missing chapter numbers and supports one-click or automatic gap merging.

### Key Highlights:
1. **Automated Gap Resolver**: Evaluates missing chapter intervals (for example, Ch. 45–60) against fallback sources in user-defined priority order.
2. **Source Priority Order**: Users define a source order (for example, Komga $\rightarrow$ Suwayomi $\rightarrow$ WeebCentral $\rightarrow$ Atsumaru $\rightarrow$ Toonily $\rightarrow$ Comix $\rightarrow$ ProjectSuki $\rightarrow$ MangaBall).
3. **Chapter Matching and Deduplication**: Aligns chapter numbers accurately. It skips existing chapters and prevents duplicate records.
4. **One-Click Batch Resolution and Background Auto-Merge**:
   - Interactive Mode: Shows missing gaps in the library with a "Resolve Gaps" prompt and a preview.
   - Background Mode: Resolves gaps automatically during scheduled library updates.

---

## 2. Architectural Design

```mermaid
flowchart TD
    LibraryScan["Library Update / Gap Detection Worker"] --> CheckGaps{"Missing Chapters Detected?\n(missing_chapters != null)"}
    
    CheckGaps -->|No| Done[No Action Required]
    CheckGaps -->|Yes| ExtractIntervals["Extract Missing Chapter Ranges\n(e.g., [45.0 .. 60.0])"]
    
    ExtractIntervals --> PriorityQueue["Query Fallback Sources by Priority\n(SourcePriorityManager)"]
    
    PriorityQueue --> SourceQuery["Search Source by Title / Alternate Titles\n(searchMergedManga)"]
    
    SourceQuery --> MatchChapters{"Evaluate Chapter Numbers\nagainst Gap Ranges"}
    
    MatchChapters -->|Exact Match Found| AttachMerge["Create MergeManga Record\n& Merge Chapters into DB"]
    MatchChapters -->|No Match| NextSource{"More Sources Available?"}
    
    NextSource -->|Yes| PriorityQueue
    NextSource -->|No| NotifyUser["Mark as Unresolved Gap / Badge UI"]
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Resolver Interface

```kotlin
package org.nekomanga.domain.merge

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType

@Immutable
data class MissingChapterGap(
    val startChapter: Float,
    val endChapter: Float,
    val missingCount: Int,
)

@Immutable
data class SmartMergeCandidate(
    val mergeType: MergeType,
    val targetUrl: String,
    val title: String,
    val matchedGaps: List<MissingChapterGap>,
    val confidenceScore: Float, // 0.0 - 1.0 based on title & chapter match accuracy
)

interface SmartMergeResolver {
    suspend fun resolveGapsForManga(manga: Manga): List<SmartMergeCandidate>
    suspend fun autoApplySmartMerge(manga: Manga, candidate: SmartMergeCandidate): Boolean
}
```

### 3.2 Smart-Merge Preferences

Add these preferences to [`LibraryPreferences.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/domain/library/LibraryPreferences.kt) and [`MergeSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/MergeSettingsScreen.kt):

```kotlin
fun autoSmartMergeDuringUpdate() = preferenceStore.getBoolean("auto_smart_merge_key", false)
fun smartMergeSourcePriority() = preferenceStore.getString("smart_merge_priority_order", "1,5,3,11,2,10,9,7")
fun smartMergeMinConfidence() = preferenceStore.getFloat("smart_merge_min_confidence", 0.85f)
```

---

## 4. UI / UX Design Specifications

### 4.1 Manga Details Gap Resolution Banner ([MangaScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt))
- When a manga has missing chapters, show an action banner above the chapter list:
  > **⚠️ Missing Chapters 45–60 Detected**  
  > *Found matching chapters on WeebCentral (Confidence: 98%)*  
  > `[Auto-Merge]` `[View Details]` `[Dismiss]`

### 4.2 Library-Wide Gap Resolution Hub
- Add a **"Resolve Missing Gaps"** item to the Library Screen overflow menu.
- Selecting this item opens a sheet that lists all library series with gaps. The sheet shows suggested merge sources and previews the chapters to restore.
- Include a **"Merge All High Confidence"** action button on the sheet.

---

## 5. Technical Footprint & Integration

1. **Use Cases**:
   - Create `ResolveMissingChapterGaps.kt` in `org.nekomanga.usecases.manga`.
   - Create `ApplySmartMerge.kt` in `org.nekomanga.usecases.manga`.
2. **Library Update Worker**:
   - Call `ResolveMissingChapterGaps` from `LibraryUpdateJob.kt`. Run auto-merge only when `autoSmartMergeDuringUpdate()` is enabled.
3. **Manga ViewModel**:
   - Expose `smartMergeCandidates` in `MangaDetailScreenState` inside [MangaViewModel.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaViewModel.kt).

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `SmartMergeResolver` to match chapter intervals across secondary source DTOs.
- [ ] **Step 2**: Add the priority order settings UI to [MergeSettingsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/MergeSettingsScreen.kt).
- [ ] **Step 3**: Build the Gap Resolution banner and bottom sheet in Compose.
- [ ] **Step 4**: Integrate automatic gap resolution into `LibraryUpdateJob.kt`.
