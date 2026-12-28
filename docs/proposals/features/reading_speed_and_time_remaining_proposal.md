# Technical Proposal: Reading Speed & Time-Remaining Estimator

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Analytics & Reader Experience  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko records reading session duration (`time_read`) in [`HistoryEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/HistoryEntity.kt) and durable daily reading buckets in [`ReadingHistoryStatEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/ReadingHistoryStatEntity.kt). [`ChapterEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/ChapterEntity.kt) tracks `last_page_read` and `pages_left`, and [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt) knows the loaded page count of the active chapter.
>
> **What This Proposal Adds:**
> Neko currently displays only total lifetime duration in Statistics and raw unread chapter counts on Manga Details. It does not estimate how long a chapter or unread backlog will take to finish. This proposal adds a personal **Reading Speed & Time-Remaining Estimator** for Manga Details and the Reader overlay.

---

## 1. Executive Summary & Vision

Different series have vastly different reading times—a dialogue-heavy mystery chapter may take 12 minutes, while an action or 4-koma chapter may take 2 minutes. Knowing whether remaining unread chapters take 15 minutes or 3 hours helps readers decide what to read before bed or during a commute.

### The Objective
Compute an outlier-resistant personal reading pace from historical reading sessions and display lightweight time-remaining estimates on Manga Details and inside the Reader overlay.

### Key Highlights
1. **Adaptive Per-Series + Global Fallback Pace**: Uses the series' own median chapter duration when enough completed sessions exist (for example, `>= 3` completed chapters); otherwise falls back to the user's global median pace.
2. **Outlier Filtering**: Ignores AFK sessions (idle pauses or extreme durations outside configurable bounds such as `< 15s` or `> 60m` per chapter) and uses trimmed median averages so one forgotten open screen never skews estimates.
3. **In-Chapter Countdown**: Combines `pages_left` with per-page pace to show *"~3 min left in chapter"* inside the reader overlay.
4. **Backlog Estimator on Manga Details**: Displays *"~1h 15m left"* alongside the unread chapter header without running expensive network requests.

---

## 2. Architectural Design

```mermaid
graph TD
    StatsRepo[ReadingHistoryStatRepository] --> PaceEngine[EstimateReadingTimeUseCase]
    HistoryRepo[HistoryRepository] --> PaceEngine
    ChapterRepo[ChapterRepository] --> PaceEngine

    PaceEngine -->|"SeriesTimeEstimate (Immutable)"| MangaVM[MangaViewModel]
    PaceEngine -->|"ChapterTimeEstimate (Immutable)"| ReaderVM[ReaderViewModel]

    MangaVM --> ChapterHeader[ChapterHeader]
    ReaderVM --> ReaderOverlay[Reader Overlay Bar]
```

---

## 3. Estimation Algorithm & Domain Specifications

### 3.1 Domain Models

Create immutable models in `org.nekomanga.domain.stats`:

```kotlin
package org.nekomanga.domain.stats

import androidx.compose.runtime.Immutable

enum class EstimateConfidence {
    High,       // >= 5 completed sessions for this specific manga
    Medium,     // 2..4 sessions for this manga, blended with global median
    GlobalOnly, // Derived solely from user's global reading pace
    Unavailable,// Insufficient history data
}

@Immutable
data class ReadingTimeEstimate(
    val estimatedMinutes: Int,
    val confidence: EstimateConfidence,
    val unreadChapterCount: Int,
)

@Immutable
data class ChapterPaceSnapshot(
    val secondsPerPage: Float,
    val minutesRemainingInChapter: Int,
)
```

### 3.2 Outlier-Resistant Median Calculation (`EstimateReadingTimeUseCase`)

1. **Sample Filtering**: Consider completed chapter sessions (`completed == true`) with `time_read` between `15_000L` ms (15 seconds) and `3_600_000L` ms (60 minutes).
2. **Per-Series Pace**: Compute the median `time_read` across recent completed chapters for the target `manga_url` (most recent 30 chapters so long-running series reflect current chapter length).
3. **Bayesian / Weighted Blend**:
   - `>= 5` series samples: 100% series median.
   - `1..4` series samples: Linearly blend series median with global median (`weight = sampleCount / 5f`).
   - `0` series samples: Use global median if global completed samples `>= 5`; otherwise return `EstimateConfidence.Unavailable` and hide the label cleanly.
4. **In-Chapter Remaining Time**:
   - In [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt), divide active chapter estimate (or rolling session seconds-per-page once `>= 3` pages are turned) by total page count and multiply by `pagesLeft`.
   - Round smoothly to whole minutes (`< 1 min` displays `< 1m left`) so the indicator does not flicker rapidly.

### 3.3 Preferences

Add opt-in display toggles in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) and [`MangaDetailsPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/details/MangaDetailsPreferences.kt):

- `showChapterTimeRemaining()` (`Boolean`, default `false` in reader overlay to keep the HUD uncluttered unless desired).
- `showSeriesTimeRemaining()` (`Boolean`, default `true` in Manga Details chapter header when confidence is not `Unavailable`).

---

## 4. UI / UX Design Specifications

- **Manga Details ([`ChapterHeader.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/manga/ChapterHeader.kt))**: Display a muted subtitle next to the unread count (for example, `12 unread · ~1h 15m`) using `MaterialTheme.colorScheme.onSurfaceVariant` and localized `strings.xml` plurals/formats.
- **Reader Overlay**: Display a compact `~4 min left` badge beside the page counter (`14 / 28 · ~4m`) when `showChapterTimeRemaining` is enabled.
- **No Fake Precision**: Hide estimates completely when `EstimateConfidence.Unavailable` rather than displaying arbitrary guesses.
- **Caching**: Memoize the user's global median pace per app session (invalidated when new reading stats are recorded) so opening Manga Details performs at most one indexed query on `manga_url`.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `EstimateReadingTimeUseCase` and `ReadingTimeEstimate` domain models with Injekt constructor defaults.
- [ ] **Step 2**: Add indexed DAO query for recent completed chapter durations (per `manga_url` and global sample window).
- [ ] **Step 3**: Expose `ReadingTimeEstimate` in `MangaViewModel` / `ChapterHeader` and `ChapterPaceSnapshot` in `ReaderViewModel`.
- [ ] **Step 4**: Add toggle preferences in Reader Settings and Appearance/Details Settings with localized `strings.xml` strings.
- [ ] **Step 5**: Add unit tests covering AFK outlier filtering, median blending across sample counts (`0`, `2`, `5+`), `< 1m` formatting, and unavailable-state suppression.
