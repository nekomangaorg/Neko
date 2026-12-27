# Technical Proposal: Foldable & Hinge-Aware Dual-Page Reader

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Adaptive & Large-Screen Experience  
**Implementation State:** 🟡 Partially Present Baseline (`PageLayout.AUTOMATIC` and `WindowSizeClass` exist; `FoldingFeature` hinge awareness is New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko uses `WindowSizeClass` for tablet layouts in [`MainScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/MainScreen.kt), [`FeedScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt), and [`MangaDetailsHeader.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/manga/MangaDetailsHeader.kt). The reader already supports double-page spreads via [`PageLayout.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/PageLayout.kt) (`DOUBLE_PAGES`, `AUTOMATIC`), `doublePageGap()`, and [`PagerViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt).
>
> **What This Proposal Adds:**
> Neko does not currently observe Jetpack WindowManager's `FoldingFeature`. On book-style foldables and dual-screen devices, `PageLayout.AUTOMATIC` checks only screen orientation rather than physical hinge geometry. Pages can render across a separating hinge, and reader overlays can sit directly over the crease.

---

## 1. Executive Summary & Vision

Book-style foldables (such as Pixel Fold, Galaxy Z Fold, and OnePlus Open) closely mirror physical manga volumes when unfolded. However, standard orientation-based layouts do not account for hinge orientation, fold width, or half-opened posture.

### The Objective
This proposal integrates Jetpack WindowManager (`androidx.window:window`) into Neko's reader so dual-page spreads align cleanly with vertical hinges and reader controls adapt to folded, flat, and half-opened postures.

### Key Highlights
1. **Automatic Hinge-Aware Dual-Page Mode**: Switches seamlessly to two-page spreads when unfolded with a vertical hinge, and returns to single-page mode when folded to the cover screen.
2. **Hinge Gutter Avoidance**: Measures `FoldingFeature.bounds` and injects exact gutter padding between left and right pages so artwork and speech bubbles are not distorted by a separating hinge.
3. **Posture-Aware Controls**: Adapts reader overlay placement in `HALF_OPENED` book or tabletop postures so sliders and buttons stay within comfortable thumb reach and outside the fold.
4. **Zero Impact on Standard Phones**: Falls back directly to existing `PageLayout` behavior when no `FoldingFeature` is reported.

---

## 2. Architectural Design

```mermaid
graph TD
    WindowMgr["WindowInfoTracker.windowLayoutInfo(activity)"] --> Observer[ReaderFoldStateObserver]
    Observer -->|"FoldPosture (StateFlow)"| ReaderVM[ReaderViewModel]
    Prefs[ReaderPreferences] --> ReaderVM

    ReaderVM -->|"ResolvedPageLayout + HingeGutterPx"| PagerCtrl[ReaderPagerController]
    ReaderVM -->|"OverlayInsets"| ReaderUI[Reader Overlay Composables]

    PagerCtrl --> PagerViewer[PagerViewer]
```

---

## 3. Dependencies & Domain Specifications

### 3.1 Version Catalog Addition

Declare Jetpack WindowManager in [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) (never hardcoded in module build scripts):

- `androidx-window = { module = "androidx.window:window", version.ref = "window" }`

### 3.2 Fold Posture Model

Create an immutable posture model in `eu.kanade.tachiyomi.ui.reader.model`:

```kotlin
package eu.kanade.tachiyomi.ui.reader.model

import androidx.compose.runtime.Immutable

enum class ReaderPosture {
    Normal,
    BookMode,     // Vertical hinge, HALF_OPENED or FLAT unfolded
    TabletopMode, // Horizontal hinge, HALF_OPENED
}

@Immutable
data class FoldDisplayMetrics(
    val posture: ReaderPosture = ReaderPosture.Normal,
    val isSeparating: Boolean = false,
    val hingeBoundsPx: Int = 0,       // Width for vertical hinge, height for horizontal hinge
    val hingeStartPx: Int = 0,        // Left/top coordinate of hinge inside reader window
)
```

### 3.3 Layout Resolution Rules

Create a pure, testable `ResolveFoldablePageLayoutUseCase`:

1. When `pageLayout == PageLayout.AUTOMATIC` and `posture == ReaderPosture.BookMode`:
   - Force double-page layout regardless of whether the inner display aspect ratio is near-square (where simple `landscape` checks fail).
2. When `isSeparating == true` and `hingeBoundsPx > 0`:
   - Set the effective center gap between paired pages to `maxOf(userDoublePageGapPx, hingeBoundsPx)`.
   - Split wide double-page scans cleanly across the left and right panes when `splitDoublePages` is enabled, or center single wide spreads with an optional preference to preserve continuity.
3. When `posture == ReaderPosture.Normal` (folded outer screen):
   - Revert immediately to single-page mode without losing the current page index.
4. Respect explicit user overrides: If the user explicitly selects `PageLayout.SINGLE_PAGE` or `PageLayout.DOUBLE_PAGES` for a manga, honor the override unless hinge-gutter avoidance is active.

### 3.4 Preference Toggle

Add a preference in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `foldableHingeAwareLayout()` (`Boolean`, default `true`) — lets foldable users opt out if they prefer standard aspect-ratio behavior.

---

## 4. UI / UX Design Specifications

- **Pager Spread Alignment**: Update [`PagerViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt) and [`BuildPagerItemsUseCase.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/domain/BuildPagerItemsUseCase.kt) to consume `FoldDisplayMetrics` so left and right pages occupy exact pane widths on either side of `hingeStartPx`.
- **Book Posture Overlay**: Keep the bottom toolbar and chapter drawer anchored to one pane (respecting `ReaderSliderPosition` left/right preference) rather than straddling the vertical fold.
- **Tabletop Posture**: When `posture == ReaderPosture.TabletopMode`, render the active manga page in the upper pane above the horizontal hinge and place page navigation controls, brightness/speed controls, and chapter slider in the lower pane.
- **Configuration Continuity**: Preserve exact `(chapterId, pageIndex)` across fold/unfold transitions via `ReaderViewModel` state without re-fetching page streams.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add `androidx.window:window` to [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) and `app/build.gradle.kts`.
- [ ] **Step 2**: Implement `FoldDisplayMetrics`, `ResolveFoldablePageLayoutUseCase`, and `foldableHingeAwareLayout()` preference.
- [ ] **Step 3**: Collect `WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)` in [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt) using `repeatOnLifecycle(Lifecycle.State.STARTED)`.
- [ ] **Step 4**: Update [`PagerViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt) / [`ReaderPagerController.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/ReaderPagerController.kt) to apply hinge-aware pane widths and center gutters.
- [ ] **Step 5**: Adapt reader overlay controls for `BookMode` and `TabletopMode` postures.
- [ ] **Step 6**: Add unit tests for `ResolveFoldablePageLayoutUseCase` covering flat, book, tabletop, near-square inner screens, and explicit `PageLayout` overrides.
