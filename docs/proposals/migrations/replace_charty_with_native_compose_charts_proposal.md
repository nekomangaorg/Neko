> [!NOTE]
> **Consolidated & Superseded:** This proposal is consolidated and superseded by [`stats_bento_redesign_proposal.md`](../features/stats_bento_redesign_proposal.md).

# Technical Proposal: Replace Alpha `charty` with Native Compose `Canvas` Charts

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x UI & Dependency Hygiene  
**Implementation State:** 🔴 Completely New Migration (1 Consumer File: `DetailedStats.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) declares `charty = "com.himanshoe:charty:1.1.3-alpha05"` in the `charting` bundle. Its only consumer in the entire codebase is [`DetailedStats.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt), which renders a `LineChart` and a `PieChart`.
>
> **What This Proposal Adds:**
> This proposal replaces `com.himanshoe:charty:1.1.3-alpha05` with two small, owned, Material 3 Jetpack Compose `Canvas` chart components (`NekoLineChart` and `NekoDonutChart`) and removes the alpha charting dependency.

---

## 1. Executive Summary & Vision

Depending on an `alpha05` third-party Compose library for two simple charts creates unnecessary upgrade risk every time Compose or Kotlin advances. In addition, `charty` provides limited Material 3 theming, touch-selection tooltips, and TalkBack accessibility semantics.

### The Objective
Replace `charty`'s `LineChart` and `PieChart` in [`DetailedStats.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt) with owned, reusable Compose `Canvas` components tailored to Neko's design tokens and delete `charty` from the project.

### Key Highlights
1. **Zero Alpha Chart Dependency**: Removes `com.himanshoe:charty:1.1.3-alpha05` and the `charting` bundle from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts).
2. **Material 3 Tokens & Smooth Animations**: Uses `MaterialTheme.colorScheme`, `Size`/`Gap` spacing, and `animateFloatAsState` entry animations.
3. **Interactive Inspection**: Lets users tap a pie slice or drag across line points to read exact values in a crisp label callout.
4. **TalkBack Accessibility**: Exposes structured `semantics` summaries so screen readers announce series counts and percentages cleanly.

---

## 2. Component Architecture

```mermaid
graph TD
    StatsVM[StatsViewModel] --> DetailedStats[DetailedStats.kt]
    DetailedStats --> LineChart["NekoLineChart (Compose Canvas)"]
    DetailedStats --> DonutChart["NekoDonutChart (Compose Canvas)"]

    LineChart --> Theme["MaterialTheme.colorScheme + Size Tokens"]
    DonutChart --> Theme
```

---

## 3. Component Specifications

Create `org.nekomanga.presentation.screens.stats.components`:

### 3.1 `NekoLineChart`
- **Inputs**: `@Immutable data class ChartPoint(val label: String, val value: Float)`, `lineColor`, `axisColor`, `modifier`.
- **Rendering**:
  - Draws subtle horizontal gridlines, Y-axis labels, and rotated/spaced X-axis labels using `rememberTextMeasurer()`.
  - Draws a smooth polyline path with gradient fill under the curve and circular point markers.
  - Supports tap/horizontal drag selection (`pointerInput`) to highlight the nearest point and display its exact label and value.

### 3.2 `NekoDonutChart` (or `NekoPieChart`)
- **Inputs**: `@Immutable data class PieSlice(val label: String, val value: Float, val color: Color)`, `selectedIndex`, `onSliceSelected`.
- **Rendering**:
  - Draws proportional arcs (`drawArc`) with slight animated expansion when selected.
  - Displays the selected slice's label and percentage in the center readout (or legend row below).
  - Provides semantic descriptions per slice (`contentDescription` from `strings.xml`) for TalkBack users.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `NekoLineChart` and `NekoDonutChart` with `@Preview` annotations (light/dark themes, empty state, single-point edge case, large dataset).
- [ ] **Step 2**: Swap `charty` usages in [`DetailedStats.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt) to `NekoLineChart` and `NekoDonutChart`.
- [ ] **Step 3**: Remove `charty` and `charting` bundle from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts).
- [ ] **Step 4**: Add unit tests for axis-scaling math, zero-total pie guards (avoiding division by zero / `NaN` sweep angles), and point hit-testing.
