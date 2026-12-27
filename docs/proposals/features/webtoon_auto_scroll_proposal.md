# Technical Proposal: Hands-Free Webtoon Auto-Scroll

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Experience  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko supports vertical and webtoon reading via [`WebtoonViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webtoon/WebtoonViewer.kt) and [`ReaderWebtoonController.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webtoon/ReaderWebtoonController.kt). Reader preferences live in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt), and customizable toolbar actions live in [`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt).
>
> **What This Proposal Adds:**
> Neko currently requires continuous manual swiping or volume-key presses for long vertical webtoon chapters. This proposal adds a smooth, configurable **Hands-Free Auto-Scroll** mode for webtoon and continuous vertical reading modes.

---

## 1. Executive Summary & Vision

Webtoon chapters often span dozens of tall vertical panels. Readers who read while eating, resting, or holding a tablet benefit from steady, hands-free scrolling without repeated thumb swipes.

### The Objective
This proposal adds **Webtoon Auto-Scroll** to Neko's reader. Users toggle auto-scroll from the reader overlay or bottom bar, adjust speed in real time, and pause instantly by touching the screen.

### Key Highlights
1. **Frame-Synchronized Scrolling**: Drives vertical scroll deltas from the display frame clock (`withFrameNanos`) so motion stays smooth across 60 Hz, 90 Hz, and 120 Hz screens.
2. **Touch-Safe Interruption**: Pauses immediately when the user touches, drags, pinches to zoom, or opens the reader menu.
3. **Live Speed Control**: Provides a compact floating speed pill (play/pause, slower/faster, or slider) without blocking the comic art.
4. **Chapter Transition Rules**: Stops cleanly at chapter boundaries by default, with an optional preference to continue automatically into the next chapter.

---

## 2. Architectural Design

```mermaid
graph TD
    Overlay["Reader Overlay / Bottom Bar"] -->|Toggle & Speed| ReaderVM[ReaderViewModel]
    Prefs[ReaderPreferences] --> ReaderVM

    ReaderVM -->|"AutoScrollState (StateFlow)"| Controller[WebtoonAutoScrollController]
    Controller -->|"withFrameNanos(deltaSec * speedPxPerSec)"| WebtoonCtrl[ReaderWebtoonController]
    WebtoonCtrl --> Viewer[WebtoonViewer]

    Viewer -->|"Touch / Drag / Zoom / ChapterEnd"| Controller
    Controller -->|Auto-Pause Event| ReaderVM
```

---

## 3. Domain, Preferences & Controller Specifications

### 3.1 New Preferences in `ReaderPreferences.kt`

Add three preferences to [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `webtoonAutoScrollSpeed()` (`Int`, default `60` dp/sec; range `15` to `300` dp/sec).
- `webtoonAutoScrollStopAtChapterEnd()` (`Boolean`, default `true`).
- `webtoonAutoScrollResumeAfterTouch()` (`Boolean`, default `false` — when `true`, resumes scrolling after a short idle delay following a manual scroll nudge).

Add a new enum value to [`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt):

- `AutoScroll("as", R.string.auto_scroll)` (shown only when the active reading mode is Webtoon or Continuous Vertical).

### 3.2 State Model

```kotlin
package eu.kanade.tachiyomi.ui.reader.model

import androidx.compose.runtime.Immutable

enum class AutoScrollStatus {
    Stopped,
    Running,
    PausedByUserTouch,
    PausedByMenu,
}

@Immutable
data class AutoScrollUiState(
    val isSupported: Boolean = false,
    val status: AutoScrollStatus = AutoScrollStatus.Stopped,
    val speedDpPerSecond: Int = 60,
    val showSpeedOverlay: Boolean = false,
)
```

### 3.3 Frame-Synchronized Scroll Loop

Implement `WebtoonAutoScrollController` scoped to the reader coroutine scope:

1. Convert `speedDpPerSecond` to pixels per second using `LocalDensity` / display density.
2. Inside the active coroutine, read frame timestamps with `withFrameNanos` (or `Choreographer` callback bridge) and compute `deltaPx = speedPxPerSec * deltaSeconds`.
3. Clamp `deltaSeconds` to `0.05f` to prevent sudden jumps after a dropped frame or app resume.
4. Carry sub-pixel remainders in a `Float` accumulator so slow speeds remain smooth without rounding to zero pixels per frame.
5. Dispatch vertical scroll increments through `ReaderWebtoonController` / `WebtoonViewer`.
6. Stop automatically if the viewer cannot scroll further (`!canScrollVertically(1)`) and `webtoonAutoScrollStopAtChapterEnd` is `true`.

### 3.4 Lifecycle & Battery Guardrails

- **App Backgrounding**: Pause auto-scroll automatically in `ON_PAUSE` / `ON_STOP` so the reader never scrolls in the background.
- **Screen Wake Lock**: Keep the screen awake (`FLAG_KEEP_SCREEN_ON`) while `status == AutoScrollStatus.Running`, even if global `keepScreenOn` is off; restore the user's normal flag when stopped.
- **Reading Mode Switch**: Stop auto-scroll immediately if the user switches from Webtoon/Continuous Vertical to a paged mode (RTL, LTR, Vertical Pager).
- **Zoom State**: Pause auto-scroll while the user is actively pinching or panning horizontally.

---

## 4. UI / UX Design Specifications

- **Bottom Bar Button**: Tapping the Auto-Scroll icon starts scrolling, hides the main reader overlay, and briefly displays a compact floating control pill at the bottom edge.
- **Floating Control Pill**:
  - Uses `MaterialTheme.colorScheme.surfaceContainerHigh` with subtle elevation and `Size` / `Gap` spacing tokens.
  - Contains: `-` speed step, speed label (`1.0x` or `60 dp/s`), `+` speed step, Pause/Play toggle, and Close (`X`) button.
  - Auto-fades to low opacity after 3 seconds of inactivity while running.
- **Volume Keys Override (Optional)**: When auto-scroll is running and `readWithVolumeKeys` is enabled, volume up/down can adjust auto-scroll speed instead of jumping pages.
- **Accessibility**: Expose TalkBack content descriptions for Play, Pause, Increase Speed, Decrease Speed, and Stop in `app/src/main/res/values/strings.xml`.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add auto-scroll preferences to [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) and the `AutoScroll` entry to [`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt).
- [ ] **Step 2**: Implement `WebtoonAutoScrollController` with frame-delta clamping, sub-pixel accumulation, and touch/lifecycle pause hooks.
- [ ] **Step 3**: Wire `AutoScrollUiState` into [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt), [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt), and [`WebtoonViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webtoon/WebtoonViewer.kt).
- [ ] **Step 4**: Build the stateless `AutoScrollControlPill` Compose component with `@Preview` annotations.
- [ ] **Step 5**: Add unit tests for sub-pixel accumulation, frame-jump clamping, mode-switch cancellation, and chapter-end stop behavior.
