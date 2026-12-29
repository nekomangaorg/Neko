# Technical Proposal: Reading-Orientation-Aware Next/Previous Chapter Navigation

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Ergonomics  
**Related Issue:** GitHub #3540  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt) and [`ReaderControls.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControls.kt) render the previous-chapter and next-chapter buttons inside the reader overlay. [`ReaderControlsUiState.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControlsUiState.kt) holds chapter control state. Today, those button positions remain fixed left = previous and right = next even when the user reads right-to-left (RTL) manga.
>
> **What This Proposal Adds:**
> This proposal tracks **GitHub #3540**. It aligns the next-chapter and previous-chapter buttons in the reader overlay with the active reading orientation so RTL readers swap left and right naturally.

---

## 1. Executive Summary & Vision

In right-to-left (RTL) manga, turning pages moves to the left to go forward and to the right to go back. When the overlay's chapter buttons keep **Previous** on the left and **Next** on the right, muscle memory clashes with the page slider and swipe direction.

### The Objective
Align the next-chapter and previous-chapter buttons with the active reading orientation. In RTL mode, place **Next Chapter** on the left and **Previous Chapter** on the right. Keep **Previous** on the left and **Next** on the right in LTR and vertical modes.

### Key Highlights
1. **Matches Reading Flow**: Swap button side and chevron icons automatically in RTL mode.
2. **Slider Consistency**: Ensure button positions match the direction of [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt).
3. **Clear Accessibility**: Update TalkBack content descriptions so spoken labels always match the real action (Next vs Previous).
4. **Simple Preference Default**: Enable orientation-aware buttons by default, with a clear option to keep fixed left-to-right buttons if preferred.

---

## 2. Architectural Design

```mermaid
graph TD
    Viewer["Active Viewer / Reading Mode"] --> VM[ReaderViewModel]
    Prefs[ReaderPreferences] --> VM
    VM --> Mapper["ChapterNavLayoutResolver"]
    Mapper --> UiState["ReaderControlsUiState (isRtlChapterNav)"]
    UiState --> Controls["ReaderControls / ReaderSlider"]
```

---

## 3. Domain & State Specifications

### 3.1 Orientation Mapping (`ChapterNavLayoutResolver`)

Determine whether chapter buttons swap left and right:

| Active Reading Mode | Left Button | Right Button |
| :--- | :--- | :--- |
| Right to Left (`R2L`) | Next Chapter (`◀`) | Previous Chapter (`▶`) |
| Left to Right (`L2R`) | Previous Chapter (`◀`) | Next Chapter (`▶`) |
| Vertical / Webtoon | Previous Chapter (`◀`) | Next Chapter (`▶`) |

### 3.2 UiState Update

Add one boolean property to [`ReaderControlsUiState.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControlsUiState.kt):

- `isRtlChapterNav: Boolean = false`

### 3.3 Preference (Optional Override)

Add a preference in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) if users want to opt out:

- `swapChapterButtonsForRtl()` (`Boolean`, default `true`).

---

## 4. UI / UX Design Specifications

- **Icon & Action Parity**: In RTL mode, the left button invokes `onNextChapter()` and uses a left-pointing skip icon. The right button invokes `onPreviousChapter()` and uses a right-pointing skip icon.
- **Enabled States**: Disable the **Next** button when there is no next chapter, and disable **Previous** when there is no previous chapter, regardless of which side they sit on.
- **No Layout Double-Flipping**: Apply the swap explicitly via `isRtlChapterNav` rather than relying on system locale `LayoutDirection.Rtl`, so an English device reading RTL manga behaves correctly and an RTL device does not double-flip.
- **Strings & Semantics**: Use existing `strings.xml` labels for Previous Chapter and Next Chapter on the matching action.

---

## 5. Phased Rollout & Implementation Plan

- [ ] **Phase 1**: Add `isRtlChapterNav` to [`ReaderControlsUiState.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControlsUiState.kt) and compute it from the active reading mode and preference.
- [ ] **Phase 2**: Update [`ReaderControls.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControls.kt) and [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt) to swap button placement and icons cleanly without double-flipping.
- [ ] **Phase 3**: Verify enabled/disabled edge cases on first and last chapters in both RTL and LTR modes.
- [ ] **Phase 4**: Add unit tests for `ChapterNavLayoutResolver` and reference GitHub #3540 in the PR.

---

## 6. Verification Plan

- **Unit Tests**: Test mapping for `R2L`, `L2R`, `VERTICAL`, and `WEBTOON` with both `swapChapterButtonsForRtl = true` and `false`.
- **UI Verification**: Open a manga in RTL mode on a standard LTR system locale and confirm left button loads the next chapter and right button loads the previous chapter.
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
