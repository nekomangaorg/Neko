# Technical Proposal: Decoupling Statistics Aggregation & Heavy Dataset Transformations from Jetpack Compose

**Status:** Completed / Landed  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 1 (Architectural Foundations & Isolated Wins) — Step 3 (Priority: Medium / Isolated Performance Win)  
**Prerequisites:** None (Self-Contained Screen & ViewModel)  
**Downstream Dependents:** None (Standalone Feature)  
**Implementation State:** 🟢 Decoupled & Landed (Heavy statistical aggregations, $O(M+C)$ inverted indexing, and number formatting moved to `AggregateDetailedStatsUseCase` on `Dispatchers.Default`; UI is purely stateless renderer)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`SimpleStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/SimpleStats.kt) and [`DetailedStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt), heavy statistics calculations and number formatting run on the main UI thread during recomposition:
> - In **`SimpleStats.kt` (lines 43–100)**:
>   - Runs `remember { ... }` without keys. This causes stale cache bugs when `statsState` changes.
>   - Calls `NumberFormat.getInstance()`, runs fallback checks (`na`, `never`), concatenates strings (`it.first.scanlatorName + " merged"`), and builds a 16-item list inside the Composable.
> - In **`DetailedStats.kt` (lines 215–350)**:
>   - **`CategoryView` (lines 294–318)**: Runs an $O(M \times C)$ nested scan:
>     ```kotlin
>     detailedStats.categories.associateWith { category ->
>         detailedStats.manga.filter { it.categories.contains(category) }
>     }
>     ```
>     It then runs multiple `.sumOf { it.readDuration }` loops inside `remember(sortType)`.
>   - **`ContentRatingView` (lines 255–266)**: Groups manga, sums entries and durations, and builds Charty `PieData` inside `remember` blocks.
>   - **`TagView` (lines 217–231)**: Re-sorts and aggregates large chapter and duration lists when sort chips change.
>
> **What This Proposal Solves:**
> Move all statistics calculations, groupings, sums, and chart formatting to `Dispatchers.Default` in `StatsViewModel`. Composables become pure renderers of `SimpleStatMetric` and `ChartUiModel` instances.

---

## 1. Executive Summary & Vision

Jetpack Compose recomposition must not run heavy CPU work such as filtering large manga lists, grouping metadata, or summing durations. This work causes frame drops and UI stutter, especially on libraries with thousands of titles.

### The Objective
Decouple [`SimpleStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/SimpleStats.kt) and [`DetailedStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt):
1. Move data processing into domain UseCases that run on `Dispatchers.Default`.
2. Build all chart data (`PieData`, `LineData`, `StatCardUiModel`) before updating UI state.
3. Pass formatted strings and metrics in `SimpleState`.
4. Remove all collection sorting and grouping logic from composables.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Architecture
        UI1["DetailedStats / SimpleStats Composable"] -->|UI Thread remember()| Calc["groupBy, sumOf, O(M*C) associateWith, NumberFormat"]
        Calc --> Render1["Draw Charts & Lists"]
    end

    subgraph Proposed Architecture
        Repo["Manga & History Repositories"] --> VM["StatsViewModel"]
        VM -->|Dispatchers.Default| UC["AggregateDetailedStatsUseCase"]
        UC -->|Computes PieData, LineData, Metrics| Out["Pre-calculated DetailedStatsUiModel"]
        Out -->|StateFlow| Screen["StatsScreen"]
        Screen --> UI2["Stateless DetailedStats\n(Zero aggregations, instant render)"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Pre-Computed UI Models

```kotlin
@Immutable
data class SimpleStatMetricUiModel(
    val title: UiText,
    val formattedValue: String,
)

@Immutable
data class DetailedDistributionUiModel(
    val categoryDistributions: List<ChartDistributionItem>,
    val contentRatingDistributions: List<ChartDistributionItem>,
    val tagDistributions: List<ChartDistributionItem>,
    val startYearLineData: List<LineData>,
)

@Immutable
data class ChartDistributionItem(
    val label: String,
    val count: Int,
    val formattedDuration: String,
    val pieSlice: PieData,
)
```

### 3.2 Extracted Aggregation UseCase

```kotlin
class AggregateDetailedStatsUseCase {
    suspend operator fun invoke(
        mangaList: List<MangaStatItem>,
        categories: List<String>,
        sortType: Sort,
    ): DetailedDistributionUiModel = withContext(Dispatchers.Default) {
        // Fast indexing: Map manga to categories using inverted index in O(M + C) instead of O(M * C)
        val categoryMap = mutableMapOf<String, MutableList<MangaStatItem>>()
        categories.forEach { categoryMap[it] = mutableListOf() }
        
        for (manga in mangaList) {
            for (cat in manga.categories) {
                categoryMap[cat]?.add(manga)
            }
        }
        
        // Assemble pre-sorted items and chart models off the main thread...
        ...
    }
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Cleaning up `SimpleStats.kt`

The Composable no longer creates or formats strings:

```kotlin
@Composable
fun SimpleStats(
    metrics: List<SimpleStatMetricUiModel>,
    contentPadding: PaddingValues,
    windowSizeClass: WindowSizeClass,
) {
    LazyColumn(contentPadding = contentPadding) {
        items(metrics, key = { it.title.hashCode() }) { metric ->
            StatCard(title = metric.title.asString(), value = metric.formattedValue)
        }
    }
}
```

### 4.2 Cleaning up `DetailedStats.kt`

`CategoryView`, `ContentRatingView`, and `TagView` remove all `remember(sortType)` grouping and summing blocks. They pass `ChartDistributionItem` lists directly to chart composables.

---

## 5. Technical Footprint & Integration

1. **[`SimpleStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/SimpleStats.kt)**: Remove lines 43–100; replace with plain metric model list.
2. **[`DetailedStats.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/DetailedStats.kt)**: Remove lines 215–350 and delete all calculations from the composable.
3. **[`StatsViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/stats/StatsViewModel.kt)**: Inject `AggregateDetailedStatsUseCase` and perform transformations on `Dispatchers.Default`.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 1 (Architectural Foundations & Isolated Wins) — Step 3**  
> **Prerequisites:** None (Self-Contained).  
> **Unlocks:** None (Standalone Feature).  
>
> Moving heavy math and $O(M \times C)$ category aggregations to `AggregateDetailedStatsUseCase` on `Dispatchers.Default` improves frame rates on large libraries. This change has no impact on other screens.

- [x] **Step 1**: Implement `AggregateDetailedStatsUseCase` with optimized index mapping and unit tests.
- [x] **Step 2**: Update `StatsViewModel` to output pre-computed `SimpleStatMetricUiModel` and `DetailedDistributionUiModel`.
- [x] **Step 3**: Refactor `SimpleStats.kt` to consume the metric list and add `@Preview`.
- [x] **Step 4**: Refactor `DetailedStats.kt` to eliminate UI thread aggregations.
- [x] **Step 5**: Run `./gradlew ktfmtFormat` and verify smooth 120Hz chart rendering.
