# Technical Proposal: Chapter Release Radar & Cadence Predictor

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.5 Content & Automation  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko checks for new chapters during scheduled or manual library updates ([`LibraryUpdateJob.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/jobs/library/LibraryUpdateJob.kt)). The app does not track release cadences (weekly, bi-weekly, or monthly) or predict release dates.
>
> **What This Proposal Adds:**
> This proposal adds a release prediction and schedule engine ("Release Radar"). It analyzes chapter upload timestamps and scanlation group patterns on MangaDex. Neko predicts the next chapter release date and displays countdown timers. It adds a release calendar to [`FeedScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt) and prioritizes updates for series expected today.

---

## 1. Executive Summary & Vision

Readers often check their library or feed for updates to favorite weekly or bi-weekly series. Neko checks every manga equally during periodic updates and does not estimate the next release date.

### The Objective
This proposal adds the **Chapter Release Radar & Cadence Predictor**. This subsystem models upload schedules, shows countdown indicators, and optimizes background network updates.

### Key Highlights:
1. **Cadence Estimation Algorithm**: The algorithm computes intervals between chapter uploads (for example, a 7.02-day mean interval $\rightarrow$ weekly Wednesday release).
2. **Predictive Release Countdown**: Manga cards and details headers show expected release badges (for example, `Next chapter in ~2 days` or `Expected today`).
3. **Hiatus & Serialization Alerts**: The engine detects long delays (such as 3x the normal interval) and marks titles as `Likely on Hiatus`. It also notifies users when an inactive series releases a new chapter.
4. **Smart Battery-Saving Library Updates**: The updater checks titles due today or tomorrow more often. It checks monthly or inactive titles less often.
5. **Upcoming Release Calendar**: A new tab in [`FeedScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt) displays a week-by-week release schedule.

---

## 2. Architectural Design

```mermaid
graph TD
    ChaptersDB[(Room chapters table: date_upload timestamps)] --> HistoryModel[ChapterIntervalAnalyzer]
    
    subgraph Prediction Engine
        HistoryModel --> StatisticalModel[CadenceClassifier]
        StatisticalModel --> PredictedSchedule[ReleaseCadence & ExpectedNextDate]
    end
    
    subgraph UI & Experience
        PredictedSchedule --> DetailsBadge[Manga Details Expected Badge]
        PredictedSchedule --> FeedCalendar[FeedScreen: Release Calendar Tab]
        PredictedSchedule --> SmartScheduler[SmartLibraryUpdateScheduler]
    end
    
    subgraph Background Work
        SmartScheduler --> WorkManager[Adaptive WorkManager Update Worker]
    end
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.schedule

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

@Immutable
data class ReleaseCadence(
    val mangaId: Long,
    val cadenceType: CadenceType,
    val confidence: Float, // 0.0 to 1.0
    val expectedDayOfWeek: DayOfWeek?,
    val expectedIntervalDays: Double,
    val estimatedNextRelease: LocalDate?,
    val isHiatusSuspected: Boolean,
)

enum class CadenceType {
    DAILY,
    WEEKLY,
    BI_WEEKLY,
    MONTHLY,
    IRREGULAR,
    UNKNOWN,
}

@Immutable
data class UpcomingReleaseEntry(
    val mangaId: Long,
    val mangaTitle: String,
    val coverUrl: String?,
    val expectedDate: LocalDate,
    val expectedChapterNumber: Float?,
    val cadence: CadenceType,
)
```

### 3.2 Cadence Analyzer Engine

```kotlin
package org.nekomanga.domain.schedule

class ChapterIntervalAnalyzer {
    fun calculateCadence(chapterUploadTimestamps: List<Long>): ReleaseCadence {
        // Compute delta intervals between consecutive chapters
        // Calculate standard deviation and mode day-of-week
        // Determine whether interval matches Weekly (7d), Bi-weekly (14d), or Monthly (30d)
    }
}
```

---

## 4. UI / UX Design Specifications

### 4.1 Manga Details Expected Release Banner ([MangaScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt))
- Show an info chip beside the publication status:
  - 🟢 **Weekly**: "New chapter expected Wednesday (~2 days)"
  - 🔵 **Monthly**: "Expected ~Sept 15"
  - 🟠 **Anomaly**: "3 weeks overdue (Likely on Hiatus)"

### 4.2 Upcoming Release Calendar in Feed ([FeedScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt))
- Add a new sub-tab in Feed named **"Schedule"**:
  - Group library manga by day of the week (Monday through Sunday).
  - Display covers of series expected to update on each day.

---

## 5. Technical Footprint & Integration

1. **Analysis Worker**:
   - Create `CadenceEvaluationWorker.kt` to compute cadence metrics asynchronously during library sync.
2. **Database Caching**:
   - Add `@ColumnInfo(name = "estimated_next_release")` and `@ColumnInfo(name = "cadence_type")` to `MangaEntity.kt`.
3. **Adaptive Library Updater**:
   - Update `LibraryUpdateJob.kt` to support a "Smart Adaptive Updates" mode. Poll active titles more often and inactive titles less often.

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement the `ChapterIntervalAnalyzer` math engine with unit tests.
- [ ] **Step 2**: Add a schema migration to cache estimated release dates on `MangaEntity`.
- [ ] **Step 3**: Build the Compose "Schedule" calendar grid in [FeedScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt).
- [ ] **Step 4**: Integrate adaptive scheduling into the background update worker.
