# Technical Proposal: Chronological Volume Cover Gallery

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Library & Manga Details Polish  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ArtworkSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/ArtworkSheet.kt) and [`ArtworkSheetUiModels.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/ArtworkSheetUiModels.kt) display cover artwork inside a modal sheet. Users can view alternative covers and save or set a cover. Today, browsing a long-running series with 30+ volume covers feels cramped inside a sheet, and there is no full-screen chronological timeline view.
>
> **What This Proposal Adds:**
> This proposal adds a full-screen swipeable **Chronological Volume Cover Gallery** launched from [`ArtworkSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/ArtworkSheet.kt). Users can swipe through volume covers in order and pin any cover as the manga's display cover with one tap.

---

## 1. Executive Summary & Vision

MangaDex stores high-resolution covers for every volume of a series. Seeing a character or art style evolve across 20–40 volumes is a rewarding part of collecting manga, but the current bottom sheet restricts image size and comparison flow.

### The Objective
Let users launch a distraction-free, full-screen timeline of all volume covers sorted chronologically, with one-tap cover pinning.

### Key Highlights
1. **Chronological Sorting**: Order covers numerically by volume (Vol. 1, Vol. 2, ..., Specials/Extras) with locale badges.
2. **Full-Screen Pager**: Support smooth horizontal swiping, pinch-to-zoom, and immersive chrome toggling.
3. **One-Tap Cover Pinning**: Pin the currently visible volume cover directly as the manga's custom cover.
4. **Coil 3 Shared Transitions**: Reuse already-loaded cover images from Coil 3 for instant opening.

---

## 2. Architectural Design

```mermaid
graph TD
    Sheet[ArtworkSheet] -->|Tap Expand / Gallery| Route["CoverGalleryRoute (Navigation 3)"]
    Route --> Screen[VolumeCoverGalleryScreen]
    Screen --> VM[ArtworkViewModel]
    VM --> Sort["SortVolumeCoversUseCase"]
    VM --> Pin["SetCustomCoverUseCase"]
    Screen --> Coil["Coil 3 AsyncImage / Zoomable Pager"]
```

---

## 3. Domain & Navigation Specifications

### 3.1 Sorting Rules (`SortVolumeCoversUseCase`)

1. Parse numeric volume strings (for example, `"1"`, `"2.5"`, `"10"`) using natural numeric comparison so `"10"` appears after `"2"`.
2. Group alternative covers for the same volume together (default locale first).
3. Place non-numeric or unnumbered covers after numbered volumes.

### 3.2 Navigation 3 Route

Register a new type-safe route under AndroidX Navigation 3 (`androidx.navigation3.*`) carrying `mangaId` and `initialArtworkIndex`. Do not pass full bitmap data or large serialized lists through navigation arguments.

### 3.3 UI State Model

```kotlin
data class VolumeCoverGalleryUiState(
    val mangaTitle: String,
    val covers: List<Artwork>,
    val currentIndex: Int,
    val isPinning: Boolean = false,
)
```

---

## 4. UI / UX Design Specifications

- **Launch Entry Point**: Add an **Open Gallery** icon button in the header of [`ArtworkSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/ArtworkSheet.kt) and allow tapping any cover thumbnail to open full-screen at that index.
- **Immersive Timeline Overlay**: Show a subtle top bar with the series title and current volume label (for example, `Vol. 12 • 12 / 34`).
- **One-Tap Pin Action**: Place a primary **Pin as Cover** button in the bottom bar. Show a checkmark state when the visible cover is already active.
- **Timeline Scrubber**: Add a slim bottom dot/thumbnail bar so users can jump from Volume 1 to Volume 30 quickly.
- **Theme Tokens**: Use `Size`, `Gap`, `MaterialTheme.colorScheme`, and `strings.xml` for all text and spacing.

---

## 5. Phased Rollout & Implementation Plan

- [ ] **Phase 1**: Implement `SortVolumeCoversUseCase` with unit tests for natural numeric ordering and extras.
- [ ] **Phase 2**: Add the Navigation 3 route and wire `VolumeCoverGalleryScreen` using `HorizontalPager` and Coil 3.
- [ ] **Phase 3**: Wire the one-tap **Pin as Cover** action and active-cover indicator state.
- [ ] **Phase 4**: Add launch affordances in [`ArtworkSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/ArtworkSheet.kt) and verify TalkBack descriptions.

---

## 6. Verification Plan

- **Unit Tests**: Test volume sorting (`"1"`, `"2"`, `"2.5"`, `"10"`, `null`, `"Extra"`).
- **UI Verification**: Verify swipe, pinch-to-zoom, chrome toggle, and active-cover pin feedback on both light and dark themes.
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
