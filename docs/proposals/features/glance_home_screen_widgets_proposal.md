# Technical Proposal: Home Screen Widgets (Jetpack Glance)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Android Platform Integration  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml) currently registers no `AppWidgetProvider` components, and [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) does not yet include Jetpack Glance. Neko already exposes recent reading history and updates via [`FeedRepository.kt`](../../../app/src/main/java/org/nekomanga/data/repository/FeedRepository.kt) and privacy settings via `SecurityPreferences`. Durable daily reading buckets live in [`ReadingHistoryStatEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/ReadingHistoryStatEntity.kt) and [`ReadingHistoryStatDao.kt`](../../../app/src/main/java/org/nekomanga/data/database/dao/ReadingHistoryStatDao.kt).
>
> **What This Proposal Adds:**
> This proposal adds three Material You Android home screen widgets built with Jetpack Glance: **Continue Reading**, **Recent Library Updates**, and **Reading Streak & Daily Goal**.

---

## 1. Executive Summary & Vision

Opening the app, navigating to Feed or Library, and selecting the last read chapter adds friction for quick reading sessions. Android home screen widgets let readers resume a chapter in one tap, glance at fresh chapter drops, and track daily reading consistency directly from the launcher.

### The Objective
This proposal delivers three resizable Material You Jetpack Glance widgets that stay synchronized with Neko's Room database while respecting biometric lock and privacy settings.

### Key Highlights
1. **Continue Reading Widget**: Displays the most recently read series with cover art, chapter progress, and a direct tap-to-resume intent into [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt).
2. **Recent Updates Widget**: Lists the latest unread chapter updates from the user's library with direct links to open Manga Details or jump into the chapter.
3. **Reading Streak & Daily Goal Widget**: Reads durable daily buckets from `reading_history_stats` to show today's chapters read, current streak count, and weekly mini-activity bars.
4. **Privacy-Aware Rendering**: Masks covers and titles automatically when biometric app lock or `hideNotificationContent` privacy protection is enabled.

---

## 2. Architectural Design

```mermaid
graph TD
    Events["Reader Exit / Library Update / History Clear"] --> Refresher[WidgetRefreshCoordinator]
    Worker["Periodic WidgetRefreshWorker (WorkManager)"] --> Refresher

    Refresher --> DataLoader[LoadWidgetDataUseCase]
    DataLoader --> FeedRepo[FeedRepository]
    DataLoader --> StatsRepo[ReadingHistoryStatRepository]
    DataLoader --> SecPrefs[SecurityPreferences]

    Refresher --> GlanceUpdate["GlanceAppWidget.updateAll(context)"]
    GlanceUpdate --> W1[ContinueReadingWidget]
    GlanceUpdate --> W2[RecentUpdatesWidget]
    GlanceUpdate --> W3[ReadingStreakWidget]

    W1 -->|"PendingIntent Deep Link"| Reader[ReaderActivity]
    W2 -->|"PendingIntent Deep Link"| Main[MainActivity]
    W3 -->|"PendingIntent Deep Link"| Stats[MainActivity -> Stats]
```

---

## 3. Dependencies, Data & Refresh Specifications

### 3.1 Version Catalog Additions

Declare Jetpack Glance artifacts in [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml):

- `androidx-glance-appwidget = { module = "androidx.glance:glance-appwidget", version.ref = "glance" }`
- `androidx-glance-material3 = { module = "androidx.glance:glance-material3", version.ref = "glance" }`

### 3.2 Immutable Widget Snapshots

Create snapshot models in `org.nekomanga.domain.widget`:

```kotlin
package org.nekomanga.domain.widget

import androidx.compose.runtime.Immutable

@Immutable
data class ContinueReadingWidgetItem(
    val mangaId: Long,
    val chapterId: Long,
    val mangaTitle: String,
    val chapterLabel: String,
    val pagesLeft: Int,
    val coverCachePath: String?,
)

@Immutable
data class RecentUpdateWidgetItem(
    val mangaId: Long,
    val chapterId: Long,
    val mangaTitle: String,
    val chapterLabel: String,
    val uploadedRelativeText: String,
    val coverCachePath: String?,
)

@Immutable
data class ReadingStreakWidgetState(
    val currentStreakDays: Int,
    val chaptersReadToday: Int,
    val dailyGoalChapters: Int,
    val lastSevenDaysCounts: List<Int>,
    val isPrivacyMasked: Boolean = false,
)
```

### 3.3 Cover Bitmap Handling for `RemoteViews`

`AppWidget` IPC has strict bitmap payload limits:

1. Load cached covers from Coil 3's disk cache or Neko's local cover cache via `ImageLoader` (per [Image Loading with Coil 3](../../adr/2025-08-15-coil3-image-loading.md)).
2. Downscale covers to widget thumbnail dimensions (maximum `160x240` px, RGB_565 or compressed bitmap) before passing `ImageProvider(bitmap)` to Glance.
3. Never perform network I/O on the widget's main composition path; fetch/cache thumbnails inside `LoadWidgetDataUseCase` on `Dispatchers.IO`.

### 3.4 Refresh Strategy & Battery Discipline

- **Event-Driven Updates**: Call `WidgetRefreshCoordinator.refreshRelevantWidgets(context, trigger)` (debounced / off the main thread) after:
  - Reader closes or saves reading history (`ContinueReading` + `ReadingStreak`).
  - Library update finishes with new chapters (`RecentUpdates`).
  - Security/privacy preferences change (all widgets).
- **Daily Rollover**: Schedule a lightweight WorkManager job at local midnight (with flex window) to roll over `ReadingStreakWidget` when a new day starts.
- **No-Op When Unplaced**: Check `GlanceAppWidgetManager(context).getGlanceIds(...)` first and return immediately when zero instances of a widget are placed on the home screen.

### 3.5 Privacy & Security Integration

Check `securityPreferences.useBiometrics().get()` and `securityPreferences.hideNotificationContent().get()`:

- When privacy masking is enabled (or if the user enables a per-widget "Mask titles & covers" toggle), replace covers with the monochrome Neko mark and display generic labels (for example, "Locked — Tap to open Neko").
- Deep-link taps always route through `SecureActivityDelegate` so biometric lock cannot be bypassed from a home screen widget.

---

## 4. Widget Specifications

| Widget | Supported Sizes | Primary Content | Tap Action |
| :--- | :--- | :--- | :--- |
| **Continue Reading** | `2x2`, `4x2` | Latest 1–3 in-progress manga covers, chapter numbers, pages left | Opens [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt) directly at the chapter |
| **Recent Updates** | `4x2`, `4x3` | Scrollable Glance `LazyColumn` of latest unread library updates | Opens chapter in Reader or Manga Details |
| **Reading Streak** | `2x2`, `4x2` | Current streak count, today's chapters vs. optional daily goal, 7-day bar chart | Opens Statistics screen |

All widgets use `GlanceTheme` with dynamic Material You colors on Android 12+ and Neko fallback palette on Android 8–11.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add Glance dependencies to [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) and `app/build.gradle.kts`.
- [ ] **Step 2**: Implement `LoadWidgetDataUseCase`, thumbnail downscaler, and `WidgetRefreshCoordinator` with Injekt constructor defaults.
- [ ] **Step 3**: Implement `ContinueReadingWidget`, `RecentUpdatesWidget`, and `ReadingStreakWidget` plus their `GlanceAppWidgetReceiver` declarations and XML metadata in `app/src/main/res/xml/` and [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml).
- [ ] **Step 4**: Hook `WidgetRefreshCoordinator` into reader save/exit, library update completion, and midnight WorkManager rollover.
- [ ] **Step 5**: Add unit tests for `LoadWidgetDataUseCase`, streak calculation on `reading_history_stats`, privacy masking rules, and zero-instance no-op checks.
