> [!NOTE]
> **Consolidated & Superseded:** This proposal is consolidated and superseded by [`stats_bento_redesign_proposal.md`](stats_bento_redesign_proposal.md).

# Technical Proposal: Manga Reading Activity Heatmap & Interactive Timeline

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.1 Analytics & Personalization  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko's statistics subsystem ([`StatsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/StatsScreen.kt), [`DetailedStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt), [`StatsViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/StatsViewModel.kt)) tracks lifetime totals. It records manga count, chapter count, reading duration, and tag or status distributions.
>
> **What This Proposal Adds:**
> This proposal adds daily time tracking. Neko does not record or display daily timelines, reading heatmaps, streaks, or daily drill-down history. This feature aggregates daily data from the `history` table.

---

## 1. Executive Summary & Vision

Neko shows lifetime library statistics, but it lacks daily detail. Users cannot view daily consistency, reading speed over time, or habit patterns such as peak reading hours or days.

### The Objective
This proposal adds a **GitHub-style Daily Reading Activity Heatmap** and an **Interactive Reading Timeline** to Neko's Statistics module. The feature displays daily reading habits over 365 days. It tracks consecutive reading days and highlights personal milestones.

### Key Highlights:
1. **Interactive Calendar Heatmap**: A 52-week horizontal grid displays daily reading intensity (chapters read and time spent) using theme colors.
2. **Reading Streak Engine**: The engine calculates the current daily streak, longest streak, and total active reading days.
3. **Hourly & Day-of-Week Distribution**: A radial or bar chart shows reading intensity by hour of the day and day of the week.
4. **Historical Day Drill-Down**: Tapping a day cell opens a bottom sheet. The sheet lists the manga titles and chapters read on that date.
5. **Zero Performance Overhead**: An asynchronous Room DAO query aggregates the `history` and `chapters` tables and caches results in memory.

---

## 2. Architectural Design

```mermaid
graph TD
    DB[(Room AppDatabase: history & chapters)] --> HistoryRepo[HistoryRepository / StatsRepository]
    HistoryRepo --> StatsVM[StatsViewModel]
    
    subgraph Data Processing
        StatsVM --> Aggregator[ReadingHeatmapAggregator]
        Aggregator --> HeatmapState[HeatmapUiState]
        Aggregator --> StreakCalculator[StreakEngine]
    end
    
    subgraph UI Presentation [Jetpack Compose]
        HeatmapState --> HeatmapComposable[ReadingActivityHeatmap]
        StreakCalculator --> StreakBar[StreakMilestoneBanner]
        HeatmapComposable --> DayDetailSheet[DailyActivityDetailSheet]
    end
```

---

## 3. Database & Data Layer Specifications

### 3.1 Room History Aggregation Query

Neko records chapter read events with timestamps in the `history` table. This proposal adds an aggregation query to `HistoryDao.kt`:

```kotlin
@Query("""
    SELECT 
        date(datetime(history.last_read / 1000, 'unixepoch', 'localtime')) AS read_date,
        COUNT(history.id) AS chapters_read,
        SUM(history.time_read) AS total_duration_ms
    FROM history
    WHERE history.last_read >= :startTimestampMs
    GROUP BY read_date
    ORDER BY read_date ASC
""")
fun getDailyReadingActivity(startTimestampMs: Long): Flow<List<DailyReadingRecord>>
```

### 3.2 Domain Models

```kotlin
package org.nekomanga.domain.stats

import androidx.compose.runtime.Immutable
import java.time.LocalDate

@Immutable
data class DailyReadingRecord(
    val date: LocalDate,
    val chaptersRead: Int,
    val totalDurationMs: Long,
    val intensityLevel: Int, // 0 to 4 (for color shade mapping)
)

@Immutable
data class ReadingStreakInfo(
    val currentStreakDays: Int,
    val longestStreakDays: Int,
    val totalActiveDays: Int,
    val streakActiveToday: Boolean,
)

@Immutable
data class HeatmapUiState(
    val yearRecords: Map<LocalDate, DailyReadingRecord> = emptyMap(),
    val streakInfo: ReadingStreakInfo = ReadingStreakInfo(0, 0, 0, false),
    val selectedDayRecord: DailyReadingRecord? = null,
    val selectedDayChapters: List<HistoryChapterItem> = emptyList(),
    val maxDailyChapters: Int = 1,
)
```

---

## 4. UI / UX Design Specifications

### 4.1 Heatmap Component ([StatsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/StatsScreen.kt))
- **Layout**: Use 7 rows for days of the week (Mon–Sun) and 52 columns for weeks.
- **Styling**: Use `MaterialTheme.colorScheme.primary` with 5 alpha levels:
  - Level 0 (0 chapters): `surfaceVariant.copy(alpha = 0.3f)`
  - Level 1 (1–2 chapters): `primary.copy(alpha = 0.35f)`
  - Level 2 (3–5 chapters): `primary.copy(alpha = 0.60f)`
  - Level 3 (6–10 chapters): `primary.copy(alpha = 0.85f)`
  - Level 4 (11+ chapters): `primary.copy(alpha = 1.0f)`
- **Interactions**:
  - Scroll horizontally and snap the initial position to the current week.
  - Trigger haptic feedback when the user taps a day cell.
  - Show a tooltip or floating badge with the exact date, chapters read, and reading duration.

### 4.2 Streak Milestone Banner
- Display the banner directly above the heatmap.
- Show a flame icon 🔥 with `currentStreakDays`, a trophy 🏆 with `longestStreakDays`, and the total active days.
- Show a reminder when the streak is at risk (for example, "Read a chapter today to keep your 14-day streak alive!").

---

## 5. Technical Footprint & Integration

1. **Repository Layer**: Add `getDailyReadingStats(since: Long)` to `HistoryRepositoryImpl.kt`.
2. **ViewModel Layer**: Add `HeatmapUiState` generation in [StatsViewModel.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/StatsViewModel.kt).
3. **Presentation Layer**:
   - Create `ReadingActivityHeatmap.kt` in `org.nekomanga.presentation.screens.stats.components`.
   - Embed the heatmap composable inside [DetailedStats.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt).
   - Create `DailyHistoryDetailSheet.kt` to show day details.

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement the `HistoryDao` aggregation query and unit tests for `StreakEngine`.
- [ ] **Step 2**: Create a Compose grid layout with Canvas or LazyRow for the 52-week heatmap.
- [ ] **Step 3**: Add the day detail bottom sheet with chapter history items.
- [ ] **Step 4**: Add a toggle in [AdvancedSettingsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AdvancedSettingsScreen.kt) to reset or recalculate history metrics.
