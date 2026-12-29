> [!NOTE]
> **Consolidated & Superseded:** This proposal is consolidated and superseded by [`stats_bento_redesign_proposal.md`](stats_bento_redesign_proposal.md).

# Technical Proposal: Neko Wrapped & Annual/Monthly Reading Review

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.2 Social & Engagement  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko shows all-time aggregate metrics in [`StatsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/StatsScreen.kt) and [`DetailedStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt). It does not group reading activity by calendar year or month.
>
> **What This Proposal Adds:**
> This proposal adds a time-bounded reading recap engine. It builds interactive story carousels and annual milestone summaries locally from Room database history. It also exports high-resolution PNG summary cards for social sharing.

---

## 1. Executive Summary & Vision

Readers enjoy reviewing their reading habits and sharing yearly summaries on social media and Discord (similar to Spotify Wrapped, GitHub Skyline, or Goodreads Year in Books).

Currently, Neko shows aggregate metrics in [StatsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/StatsScreen.kt). It does not calculate time-based milestones or generate shareable recap images.

### The Objective
This proposal defines **Neko Wrapped / Year-in-Review**, a local story presentation and infographic exporter. It summarizes a user's reading milestones for a selected calendar year or month without sending data off the device.

### Key Highlights:
1. **Interactive Story Carousel**: Shows a multi-card Compose story that presents key milestones:
   - Total chapters and volumes completed.
   - Total time spent reading (shown in hours and days).
   - Top 5 genres and most-read scanlation groups or authors.
   - Longest daily reading streak and most active reading day.
   - Top manga of the year by reading time and rating.
2. **Exportable Infographic Card**: Exports a PNG card in story format (9:16) or wide format (16:9) with one tap.
3. **On-Device Processing**: Calculates all metrics locally from Room database history. No user data leaves the device.
4. **Historical Archives**: Allows users to view recaps from past years (for example, 2024, 2025, 2026) in the Statistics tab.

---

## 2. Architectural Design

```mermaid
graph TD
    HistoryDao[Room HistoryDao & MangaDao] --> WrappedExtractor[WrappedMetricsExtractor]
    WrappedExtractor --> YearSummary[NekoYearSummary Domain Model]
    
    subgraph Presentation Layer
        YearSummary --> StoryEngine[WrappedStoryCarousel]
        YearSummary --> CanvasRenderer[InfographicBitmapRenderer]
        
        StoryEngine --> StoryUI[Jetpack Compose Animated Cards]
        CanvasRenderer --> ShareIntent[Android System Share Sheet / PNG Export]
    end
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.stats

import androidx.compose.runtime.Immutable
import java.time.LocalDate

@Immutable
data class NekoYearSummary(
    val year: Int,
    val totalChaptersRead: Int,
    val totalTimeReadMs: Long,
    val totalMangaRead: Int,
    val completedSeriesCount: Int,
    val topGenres: List<Pair<String, Int>>,
    val topAuthors: List<Pair<String, Int>>,
    val longestStreakDays: Int,
    val biggestReadingDay: Pair<LocalDate, Int>?, // Date and chapter count
    val mostReadMangaTitle: String?,
    val mostReadMangaCoverUrl: String?,
    val mostReadMangaDurationMs: Long,
    val favoriteHourOfDay: Int, // 0 - 23
)
```

### 3.2 Metrics Extraction Engine

```kotlin
package org.nekomanga.domain.stats

class WrappedMetricsExtractor(
    private val historyRepository: HistoryRepository,
    private val mangaRepository: MangaRepository,
) {
    suspend fun generateSummary(year: Int): NekoYearSummary {
        // Query history between Jan 1 00:00:00 and Dec 31 23:59:59 of the target year
        // Aggregate genres, read durations, peak days, and top series
    }
}
```

---

## 4. UI / UX Design Specifications

### 4.1 Interactive Story Flow
- **Slide 1: The Intro**: Show an animated intro for the user's reading year.
- **Slide 2: Volume and Time**: Display "You spent X hours reading across Y chapters this year."
- **Slide 3: Genre Universe**: Show a bubble chart of the user's top genres and tags.
- **Slide 4: The Marathon**: Show the user's longest streak and most active reading day.
- **Slide 5: Series of the Year**: Highlight the top manga by reading time with cover art theming.
- **Slide 6: Summary and Share**: Show the full recap poster with a **"Share My Year"** button.

### 4.2 On-Device Infographic Rendering
- Use Jetpack Compose `rememberGraphicsLayer()` / `drawWithContent()` or Android `Canvas` to render 1080x1920 bitmap cards.
- Style cards with Material You dynamic colors or the top manga's cover color palette.

---

## 5. Technical Footprint & Integration

1. **Stats Navigation**:
   - Add a "Neko Wrapped" action card with a year picker to [StatsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/StatsScreen.kt).
2. **Presentation Package**:
   - Create `org.nekomanga.presentation.screens.stats.wrapped`:
     - `WrappedActivity.kt` / `WrappedScreen.kt`
     - `WrappedStoryCard.kt`
     - `WrappedInfographicExporter.kt`
3. **Sharing System**:
   - Use `FileProvider` to share generated PNG files with Android `Intent.ACTION_SEND`.

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `WrappedMetricsExtractor` and write unit tests for date edge cases.
- [ ] **Step 2**: Build Compose animated story cards with swipe gestures and auto-advance timers.
- [ ] **Step 3**: Implement graphics-layer image capture for high-resolution PNG export.
- [ ] **Step 4**: Add the Neko Wrapped banner and year selector to [StatsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/StatsScreen.kt).
