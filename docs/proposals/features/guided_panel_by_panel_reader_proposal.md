# Technical Proposal: Guided Panel-by-Panel Reader (Smart Frame Zoom)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Ergonomics  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko renders paged manga in [`ComposePagerViewer.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt) and [`PagerViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt). Tap zones are handled by [`ViewerNavigation.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ViewerNavigation.kt). Reader preferences live in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt). Today, users can pinch-to-zoom manually, but Neko cannot detect comic panels or step through individual frames.
>
> **What This Proposal Adds:**
> This proposal adds an optional **Guided Panel-by-Panel** mode (Smart Frame Zoom). It detects panel bounds on-device and lets phone users tap through each frame in reading order with smooth pan and zoom.

---

## 1. Executive Summary & Vision

Dense manga pages and small dialogue balloons are hard to read on compact phone screens. Users often pinch, pan, zoom out, and turn the page on every sheet.

### The Objective
Detect rectangular and skewed comic panels on-device. Let users tap once to glide from one panel to the next in the active reading order (RTL or LTR).

### Key Highlights
1. **On-Device Detection**: Process decoded page bitmaps locally without network calls or cloud uploads.
2. **Reading-Order Sorting**: Order detected frames by active reading direction (right-to-left top-to-bottom for manga, left-to-right for western comics).
3. **Smooth Pan & Zoom**: Animate viewport scale and offset between frames with spring physics.
4. **Safe Fallback**: If a page has zero or one clear frame (for example, a splash page or full-bleed art), show the full page automatically.

---

## 2. Architectural Design

```mermaid
graph TD
    Pager["ComposePagerViewer / PagerViewer"] --> Controller[GuidedPanelController]
    Controller --> Detector[PanelDetector]
    Controller --> Prefs[ReaderPreferences]
    Detector --> Bitmap["Decoded Page Bitmap"]
    Detector --> Cache["In-Memory Frame Cache (LRU)"]
    Controller --> Sorter[ReadingOrderPanelSorter]
    Sorter --> State["PanelViewportState (scale, offset)"]
    State --> Pager
```

---

## 3. Domain & Detection Specifications

### 3.1 Panel Data Model

Define immutable models in `org.nekomanga.domain.reader.panel`:

```kotlin
data class NormalizedPanelRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

data class DetectedPagePanels(
    val pageKey: String,
    val panels: List<NormalizedPanelRect>,
    val confidence: Float,
)
```

### 3.2 Detection Pipeline

1. Downscale the decoded page bitmap on `Dispatchers.Default` (max dimension 768 px).
2. Detect gutter lines using white/black border luminance projection and connected components.
3. Merge overlapping boxes and filter out tiny noise regions (< 4% of page area).
4. Cache `DetectedPagePanels` in an LRU cache keyed by page ID and image hash.
5. Respect coroutine cancellation (`if (e is CancellationException) throw e`) when users scroll away quickly.

### 3.3 Preferences

Add lightweight flags in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `guidedPanelModeEnabled()` (`Boolean`, default `false`).
- `guidedPanelShowOverviewFirst()` (`Boolean`, default `true` — show full page once before zooming into panel 1).
- `guidedPanelAnimationSpeed()` (`Int`, default normal).

---

## 4. UI / UX Design Specifications

- **Quick Toggle**: Add a toggle button in the reader overlay toolbar and inside reader settings.
- **Tap Behavior**: Next tap advances to the next frame. Previous tap returns to the previous frame. Double-tap toggles between the current frame and the full page.
- **Visual Guidance**: Optionally dim outside the active panel slightly (for example, 15% scrim) so the active frame stands out.
- **Accessibility**: Announce current panel index via TalkBack semantics (for example, "Panel 2 of 6").

---

## 5. Phased Rollout & Implementation Plan

- [ ] **Phase 1**: Implement pure Kotlin `PanelDetector` and `ReadingOrderPanelSorter` with unit tests on synthetic page grids.
- [ ] **Phase 2**: Add LRU frame cache and `GuidedPanelController` wired to `ReaderPreferences`.
- [ ] **Phase 3**: Integrate smooth pan/zoom viewport animation into [`ComposePagerViewer.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt).
- [ ] **Phase 4**: Add quick toggle in reader controls and settings screen, plus edge-case tuning for dark gutters and splash pages.

---

## 6. Verification Plan

- **Unit Tests**: Test gutter detection and RTL/LTR sorting on 2x2, 3x2, irregular L-shaped, and full-bleed splash grids.
- **Performance Checks**: Measure average detection time on mid-range devices (target < 80 ms per page on `Dispatchers.Default`).
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
