# Technical Proposal: In-Reader Thumbnail Strip & Spread Scrubber

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Ergonomics  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt) renders a numeric page slider with chapter jump actions. Overlay controls live in [`ReaderControls.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControls.kt). Neko already uses Coil 3 (`coil3.*`) for image loading and caching. Today, users see only a page number while scrubbing and cannot preview pages or spot double-page spreads.
>
> **What This Proposal Adds:**
> This proposal adds a cached Coil 3 thumbnail filmstrip and double-page spread markers directly above [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt) while users scrub.

---

## 1. Executive Summary & Vision

Jumping to a specific scene in a long chapter or tankobon volume takes guesswork with a plain numeric slider. Users drag blindly, lift their finger, wait for the page to render, and repeat.

### The Objective
Show crisp, cached page thumbnails and double-page spread indicators above the reader scrubber so users can locate scenes on the first drag.

### Key Highlights
1. **Coil 3 Thumbnail Cache**: Request small downsampled thumbnails through Coil 3 to avoid memory spikes.
2. **Double-Page Spread Markers**: Highlight wide landscape spreads on the slider track and thumbnail strip.
3. **Zero Idle Cost**: Load thumbnails lazily only while the reader overlay is visible or the user starts dragging.
4. **RTL & LTR Aware**: Mirror the filmstrip direction automatically to match the active reading mode.

---

## 2. Architectural Design

```mermaid
graph TD
    Slider["ReaderSlider / Scrubber Overlay"] --> State[ThumbnailStripUiState]
    State --> VM[ReaderViewModel]
    VM --> Provider[ChapterThumbnailProvider]
    Provider --> Coil["Coil 3 ImageLoader (Memory/Disk Cache)"]
    Provider --> Loader["ChapterLoader / Page Metadata"]
    Slider --> Preview["Floating Active Thumbnail Preview"]
```

---

## 3. Domain & Caching Specifications

### 3.1 UiState Model

Define an immutable model in `org.nekomanga.presentation.screens.reader`:

```kotlin
data class ReaderThumbnailItem(
    val pageIndex: Int,
    val pageNumber: Int,
    val imageKey: String,
    val isDoublePageSpread: Boolean,
)
```

### 3.2 Coil 3 Sizing & Cache Rules

- Request thumbnails at a fixed target height (for example, 96 dp) with `Precision.INEXACT` to keep bitmap memory low.
- Use a dedicated disk cache key prefix (`thumb_<chapterId>_<pageIndex>`) so thumbnails do not evict full-resolution reader pages.
- Cancel pending thumbnail requests immediately when the overlay hides or the chapter changes.
- Detect double-page spreads from known page dimensions (`width > height * 1.15f`) without decoding full images when metadata exists.

### 3.3 Preferences

Add a toggle in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `showReaderThumbnailStrip()` (`Boolean`, default `true`).

---

## 4. UI / UX Design Specifications

- **Filmstrip Strip**: Display a horizontal row of rounded thumbnail frames above [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt) when scrubbing.
- **Active Preview Card**: Show a slightly enlarged floating preview of the currently selected page above the user's thumb with its page number.
- **Spread Markers**: Draw a small pill badge or wider frame outline on double-page spread thumbnails and a subtle tick mark on the slider track.
- **Theme Tokens**: Use `Size` tokens, `Gap`, and `MaterialTheme.colorScheme` for borders, backgrounds, and active indicators.

---

## 5. Phased Rollout & Implementation Plan

- [ ] **Phase 1**: Add `showReaderThumbnailStrip()` preference and `ReaderThumbnailItem` UI model.
- [ ] **Phase 2**: Implement `ChapterThumbnailProvider` backed by Coil 3 with bounded sizing and request cancellation.
- [ ] **Phase 3**: Build the Compose thumbnail strip and double-page spread markers integrated with [`ReaderSlider.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderSlider.kt).
- [ ] **Phase 4**: Verify RTL/LTR mirroring, dark/light themes, and memory usage on 100+ page chapters.

---

## 6. Verification Plan

- **Unit Tests**: Test RTL/LTR index mapping, spread aspect-ratio detection, and cancellation handling.
- **Memory Check**: Verify memory stays flat when scrubbing rapidly through a 150-page chapter.
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
