# Technical Proposal: Statistics Subsystem Bento Redesign

**Status:** Proposed / Approved Design  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Analytics & UI Modernization  
**Implementation State:** 🔴 Planned Redesign (Consolidates 3 Standalone Proposals)

---

## Codebase Audit & Consolidation Notes

> [!IMPORTANT]
> **Consolidation Notice:**
> This proposal consolidates three earlier standalone proposals into one phased roadmap:
> 1. Native Compose `Canvas` charts (replacing `com.himanshoe:charty:1.1.3-alpha05`).
> 2. Daily Reading Activity Heatmap and Interactive Timeline.
> 3. Neko Wrapped (Annual and Monthly Reading Review).
>
> It also integrates backlog pace metrics from [`reading_speed_and_time_remaining_proposal.md`](reading_speed_and_time_remaining_proposal.md), which remains active for Manga Details and Reader overlays.

> [!NOTE]
> **Current Codebase Baseline:**
> Neko uses a `SimpleStats` / `DetailedStats` toggle across `StatsScreen.kt`, `SimpleStats.kt`, `DetailedStats.kt`, and `StatsViewModel.kt`. It depends on `com.himanshoe:charty:1.1.3-alpha05` in `gradle/compose.versions.toml`. Neko already has `AggregateDetailedStatsUseCase` and the durable Room table `reading_history_stats` (`ReadingHistoryStatEntity`).

---

## 1. Executive Summary & Goals

The current Statistics screen splits metrics across two disconnected views (`SimpleStats` and `DetailedStats`). It relies on an unmaintained alpha charting library (`charty`) and shows only lifetime totals.

This proposal replaces the toggle with a unified **Single-Scroll Bento Dashboard (Option C)**. It adds daily reading heatmaps, streaks, personal records, reading pace, interactive drill-downs, and Neko Wrapped recaps.

### Design Goals
1. **Unified Bento Dashboard (Option C)**: Show all core metrics in one scrollable Bento grid with modal bottom-sheet and full-screen drill-downs.
2. **Switchable to 3-Tab Bento Hub (Option B)**: Keep every Bento section as an independent Composable with its own immutable state slice. Swapping to a 3-tab shell requires zero refactoring of cards, charts, or UseCases.
3. **Owned Material 3 Charts**: Remove `com.himanshoe:charty:1.1.3-alpha05` and build native Compose `Canvas` charts with touch callouts, spring animations, and TalkBack semantics.
4. **Durable Daily Data**: Query `reading_history_stats` (`ReadingHistoryStatEntity`) instead of the cascading `history` table.
5. **Adaptive Tablet & Foldable Layouts**: Render a `WindowSizeClass`-aware 2-column (or expanded) Bento grid with side-by-side panes.

---

## 2. Architecture & State Partitioning

### 2.1 Domain-Partitioned `StatsUiState`

Partition `StatsUiState` into four immutable, `val`-only domain slices inside `org.nekomanga.domain.stats` (or `org.nekomanga.presentation.screens.stats`):

- **`OverviewStatsState`**: Selected `StatsTimeRange` (`7D`, `30D`, `Year`, `All Time`), summary KPIs (chapters read, time spent, completed series, active days), reading pace (median min/chapter), backlog hours remaining, and the Neko Wrapped hero banner state.
- **`ActivityStatsState`**: 52-week `DailyReadingRecord` heatmap grid, `ReadingStreakInfo` (current streak, longest streak, total active days), hourly/day-of-week distribution, personal records, milestones, and selected day drill-down items.
- **`LibraryStatsState`**: Completion funnel counts (Completed, Caught Up, In Progress, Unstarted, Dropped/On Hold), genre/status/content rating/start year/tracker distributions, and collapsible legacy `SimpleStats` health diagnostics (downloads, unavailable chapters, merged count, last library update timestamp and duration).
- **`ReviewsStatsState`**: Available Month-in-Review and Year-in-Review archive summaries (`NekoYearSummary`), active Navigation 3 story route state, and PNG export status.

### 2.2 Option C vs. Option B Shell Switchability

Every Bento card is a stateless, state-hoisted Composable. It receives only its state slice and callback lambdas. It never references `StatsViewModel` directly.

| Shell Option | Top-Level Layout in `StatsScreen.kt` | Module Changes Required |
| :--- | :--- | :--- |
| **Option C (Primary)** | Pure Single-Scroll Bento Dashboard with modal bottom-sheet and full-screen drill-downs. | None (default target). |
| **Option B (Switchable)** | 3-Tab Bento Hub (`Overview`, `Activity`, `Library`) plus the Hero Wrapped Card. | Zero changes to cards, charts, state slices, or UseCases. Replace only the top-level container shell in `StatsScreen.kt`. |

### 2.3 Adaptive Tablet & Foldable Layout

Use `WindowSizeClass` to adapt the Bento grid:
- **Compact**: 1-column scrollable Bento layout with modal bottom sheets for drill-downs.
- **Medium**: 2-column Bento grid; full-width cards span both columns for the heatmap and Wrapped hero card.
- **Expanded**: 2-column (or 3-column) Bento grid with a **side-by-side Heatmap + Day Drill-Down pane**. Tapping a day updates the adjacent pane without covering the grid.

### 2.4 System Architecture Diagram

```mermaid
flowchart TD
    subgraph Data["Data Layer (Room & Preferences)"]
        RHS["reading_history_stats (ReadingHistoryStatEntity)"]
        MANGA["manga & chapters tables (date_added, status)"]
    end

    subgraph Domain["Domain Layer (UseCases & Injekt)"]
        AGG["AggregateDetailedStatsUseCase"]
        HEAT["BuildReadingHeatmapUseCase & StreakEngine"]
        PACE["EstimateReadingTimeUseCase"]
        WRAP["WrappedMetricsExtractor"]
    end

    subgraph State["StatsViewModel (Immutable State Slices)"]
        UI["StatsUiState"]
        S1["OverviewStatsState"]
        S2["ActivityStatsState"]
        S3["LibraryStatsState"]
        S4["ReviewsStatsState"]
    end

    subgraph UILayer["Presentation Layer (Compose)"]
        SHELL["StatsScreen Shell (Option C Single-Scroll / Option B 3-Tab)"]
        CHARTS["Native Canvas Charts (Donut, Bar, Line, Heatmap)"]
        DRILL["Drill-Down Sheets & Side-by-Side Pane"]
        STORY["Neko Wrapped Route (Navigation 3) & PNG Export"]
    end

    RHS --> HEAT
    RHS --> PACE
    RHS --> WRAP
    MANGA --> AGG
    MANGA --> PACE
    MANGA --> WRAP

    AGG --> S3
    HEAT --> S2
    PACE --> S1
    WRAP --> S4

    S1 --> UI
    S2 --> UI
    S3 --> UI
    S4 --> UI

    UI --> SHELL
    SHELL --> CHARTS
    SHELL --> DRILL
    SHELL --> STORY
```

---

## 3. Consolidated Features & Technical Specifications

### 3.1 Native Compose `Canvas` Charts (Replaces Alpha `charty`)

Remove `com.himanshoe:charty:1.1.3-alpha05` and the `charting` bundle from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts). Build four owned components under `org.nekomanga.presentation.screens.stats.components`:

- **`NekoDonutChart`**: Takes `@Immutable data class PieSlice(val label: String, val value: Float, val color: Color)`. Draws proportional arcs with spring selection expansion, center readout, and zero-total guards against `NaN` sweep angles.
- **`NekoBarChart`**: Rounded bars for hourly/day-of-week activity, genre counts, and stacked completion funnel segments.
- **`NekoLineChart`**: Takes `@Immutable data class ChartPoint(val label: String, val value: Float)`. Draws a smooth polyline with gradient fill, `rememberTextMeasurer()` axis labels, and `pointerInput` tap/horizontal-drag callouts.
- **`NekoHeatmapGrid`**: 7-row by 52-week daily intensity grid mapped to 5 `MaterialTheme.colorScheme.primary` alpha levels (levels `0` to `4`).

All charts use `MaterialTheme.colorScheme`, `org.nekomanga.presentation.theme.Size`, `jp.wasabeef.gap.Gap`, spring entry animations, and TalkBack `semantics` descriptions from `strings.xml`.

### 3.2 Daily Reading Heatmap, Streak Engine & Durable Data Source

Query `reading_history_stats` (`ReadingHistoryStatEntity`) instead of the cascading `history` table. `ReadingHistoryStatEntity` stores `read_date`, `first_read_at`, `last_read_at`, `time_read`, `completed`, `manga_id`, `manga_title`, `chapter_number`, and `scanlator`. Deleting or resetting a chapter in `history` does not erase historical stats.

- **Domain Models (`org.nekomanga.domain.stats`)**:
  - `DailyReadingRecord(date: LocalDate, chaptersRead: Int, totalDurationMs: Long, intensityLevel: Int)`
  - `ReadingStreakInfo(currentStreakDays: Int, longestStreakDays: Int, totalActiveDays: Int, streakAtRisk: Boolean)`
- **52-Week Grid**: Show daily chapters read and duration across 365 days.
- **Hourly & Day-of-Week Distribution**: Display peak reading hours (`0`–`23`) and day-of-week patterns using `NekoBarChart`.
- **Streak Engine**: Calculate current streak, longest streak, total active days, and streak-at-risk status.
- **Day Drill-Down**: Tap any day cell to inspect the matching manga titles, chapter numbers, scanlators, and time read. Use a modal bottom sheet on compact screens and a side-by-side pane on expanded screens.

### 3.3 Time-Range Switcher

Place a segmented `StatsTimeRange` selector (`7D`, `30D`, `Year`, `All Time`) at the top of the dashboard. Changing the range scopes `OverviewStatsState` and `ActivityStatsState` cards immediately without reloading unrelated library metadata.

### 3.4 Reading Pace & Backlog Time-Remaining

Reuse the outlier-filtered median pace calculation from [`reading_speed_and_time_remaining_proposal.md`](reading_speed_and_time_remaining_proposal.md).
- Filter completed `reading_history_stats` rows to ignore AFK outliers (`< 15s` or `> 60m` per chapter).
- Display the user's median minutes per chapter in the Overview Bento card.
- Multiply unread library chapter counts by the median pace (or per-series blend) to display estimated backlog hours remaining.

### 3.5 Personal Records & Milestones

Derive personal records from `reading_history_stats` and `manga.date_added`:
- Most chapters read in one day (with date).
- Longest single reading day by total duration.
- Longest daily reading streak.
- Total chapter milestones (for example, 100, 500, 1,000, 5,000 chapters) and library anniversary milestones.

### 3.6 Completion Funnel & Collapsible Library Health Diagnostics

- **Completion Funnel**: Render a stacked `NekoBarChart` showing `Completed`, `Caught Up`, `In Progress`, `Unstarted`, and `Dropped / On Hold`.
- **Collapsible Library Health Drawer**: Move legacy `SimpleStats` telemetry into a collapsed-by-default drawer inside `LibraryStatsState`. Include downloaded chapter count, unavailable chapters, merged manga count, last library update timestamp, and last update duration.

### 3.7 Interactive Drill-Downs

Tapping any distribution item opens a drill-down sheet or filtered view showing the matching manga or chapters:
- Genre / tag
- Series status
- Content rating
- Start year (`manga.date_added` or first read year)
- Tracker link status
- Heatmap calendar day

### 3.8 Neko Wrapped (Month-in-Review & Year-in-Review)

Provide a hero Bento card on the dashboard that launches an interactive **Story Carousel** on a dedicated Navigation 3 route (`androidx.navigation3.*`). All metrics compute locally on-device from `reading_history_stats`; no user data leaves the device.
- Support both **Month-in-Review** and **Year-in-Review** recaps via `NekoYearSummary` (total chapters and completed series, total reading time, top 5 genres, top authors/scanlators, longest streak, biggest reading day, most-read manga with cover and duration, and favorite hour of day).
- Keep an archive selector for past months and years.
- Render shareable **9:16** (story) and **16:9** (wide) PNG cards using `rememberGraphicsLayer()` and share them via `FileProvider` and `Intent.ACTION_SEND`.

---

## 4. Technical Guardrails

- **Existing Foundations**: Build on `AggregateDetailedStatsUseCase` and `ReadingHistoryStatEntity`.
- **Dependency Injection**: Use `Injekt` with constructor defaults (`Injekt.get()`). Do not introduce Hilt, Dagger, or Koin.
- **State Collection**: Collect flows with `collectAsStateWithLifecycle()`. Keep all state models as immutable `val`-only `data class`es.
- **Navigation**: Add the Wrapped Story Carousel and full-screen drill-downs as AndroidX Navigation 3 routes.
- **UI Tokens & Strings**: Use `Size`, `Gap`, `MaterialTheme.colorScheme`, and `app/src/main/res/values/strings.xml`. Do not hardcode `.dp` values, colors, or user-facing strings. Do not edit localized `values-*/strings.xml` files.
- **Logging & Coroutines**: Log with `TimberKt`. Rethrow `CancellationException` before broad catches.
- **Formatting**: Run `./gradlew ktfmtFormat` after Kotlin changes.

---

## 5. Phased Implementation Roadmap

### Phase 1: Native Canvas Charts & `charty` Removal
- Implement `NekoDonutChart`, `NekoBarChart`, `NekoLineChart`, and `NekoHeatmapGrid` with `@Preview` annotations and TalkBack semantics.
- Remove `com.himanshoe:charty:1.1.3-alpha05` from `gradle/compose.versions.toml` and `app/build.gradle.kts`.
- **Verification**: `./gradlew assembleDebug`, `./gradlew lintDebug`, and unit tests for axis scaling, zero-total guards, and hit-testing.

### Phase 2: Durable Data Queries & Domain UseCases
- Add Room DAO queries against `reading_history_stats` for daily aggregates, time-range filters, records, and day drill-downs.
- Implement `BuildReadingHeatmapUseCase`, `StreakEngine`, and `WrappedMetricsExtractor`, and integrate `EstimateReadingTimeUseCase`.
- **Verification**: `./gradlew testDebugUnitTest` covering streaks, time zones, AFK outlier filtering, empty states, and date-range boundaries.

### Phase 3: Partitioned State & Option C Single-Scroll Bento Shell
- Refactor `StatsViewModel` to emit `OverviewStatsState`, `ActivityStatsState`, `LibraryStatsState`, and `ReviewsStatsState`.
- Replace `SimpleStats` / `DetailedStats` toggle in `StatsScreen.kt` with the Option C Single-Scroll Bento Dashboard, Time-Range Switcher, Completion Funnel, Personal Records, and collapsible Library Health drawer.
- **Verification**: Verify all Bento sections are stateless and switchable to an Option B 3-Tab shell without modifying child Composables. Run `./gradlew testDebugUnitTest` and `./gradlew assembleDebug`.

### Phase 4: Interactive Drill-Downs & Adaptive Tablet/Foldable Layouts
- Wire tap drill-downs for genres, statuses, content ratings, start years, trackers, and heatmap days.
- Add `WindowSizeClass`-aware 2-column and expanded Bento grids with the side-by-side Heatmap + Day Drill-Down pane.
- **Verification**: Inspect light/dark `@Preview`s across compact, medium, and expanded widths and confirm TalkBack navigation order.

### Phase 5: Neko Wrapped Story Carousel, Archive & PNG Export
- Add the Navigation 3 route for the interactive Month-in-Review and Year-in-Review Story Carousel.
- Add the archive selector and 9:16 / 16:9 PNG export via `rememberGraphicsLayer()` and `FileProvider`.
- **Verification**: Unit test recap extraction edge cases, verify PNG share intents on device/emulator, and run `./gradlew ktfmtFormat testDebugUnitTest lintDebug assembleDebug`.
