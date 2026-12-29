# Technical Proposal: Contextual 'Previously On' Recap Peek Sheet

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Ergonomics  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ReaderViewModel.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt) opens the active chapter and loads adjacent chapters via [`ChapterLoader.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/loader/ChapterLoader.kt). Manga history stores `last_read` timestamps per chapter in Room. Today, when a user resumes a series after weeks or months, Neko opens the new chapter immediately with no quick way to recall the previous cliffhanger.
>
> **What This Proposal Adds:**
> This proposal adds an optional **Previously On** recap peek sheet. When a user resumes a manga after a configurable gap (for example, 14+ days), Neko offers a one-tap peek at the last 2–3 pages of the previous chapter.

---

## 1. Executive Summary & Vision

Monthly and bi-monthly manga releases make it easy to forget what happened at the end of the last chapter. Users often back out to the manga details screen, open the previous chapter, scroll to the end, close it, and re-open the new chapter.

### The Objective
Show a non-intrusive recap prompt when resuming after a long gap. Let users swipe through the last 2–3 pages of the previous chapter inside a lightweight bottom sheet without losing their place.

### Key Highlights
1. **Configurable Gap Threshold**: Let users pick the gap (Off, 7 days, 14 days, 30 days, 90 days; default 14 days).
2. **Non-Blocking Chip/Banner**: Offer a small dismissible chip instead of forcing a modal dialog on every open.
3. **Zero Progress Side Effects**: Viewing recap pages must not change the previous chapter's read status or history timestamp.
4. **Offline-Aware**: Reuse cached or downloaded pages first, and skip silently when offline if pages are unavailable.

---

## 2. Architectural Design

```mermaid
graph TD
    Open["ReaderActivity opens Chapter"] --> VM[ReaderViewModel]
    VM --> CheckUC[CheckRecapEligibilityUseCase]
    CheckUC --> Prefs[ReaderPreferences]
    CheckUC --> History["History / Chapter Repository"]
    CheckUC -->|Eligible| Banner["Recap Peek Chip in Overlay"]
    Banner -->|User taps| Sheet[RecapPeekBottomSheet]
    Sheet --> Loader["Read-only Previous Chapter Page Loader"]
```

---

## 3. Domain & Logic Specifications

### 3.1 Eligibility Rules (`CheckRecapEligibilityUseCase`)

Show the recap chip only when all conditions are true:

1. `recapPeekEnabled()` is `true`.
2. A previous read chapter exists in the same manga.
3. The time since the manga's last `last_read` timestamp is greater than or equal to `recapPeekGapDays()`.
4. The user has not already dismissed the recap chip for this chapter session.

### 3.2 Preferences

Add two keys in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `recapPeekEnabled()` (`Boolean`, default `true`).
- `recapPeekGapDays()` (`Int`, default `14`).
- `recapPeekPageCount()` (`Int`, default `3`, range `2..3`).

### 3.3 Read-Only Page Loading

- Load only the final `N` pages (`lastIndex - (N - 1)..lastIndex`) of the previous chapter.
- Do not write to `history` or `chapters.last_page_read` while the sheet is open.
- Respect `CancellationException` if the user closes the sheet mid-load.

---

## 4. UI / UX Design Specifications

- **Dismissible Chip**: Show a compact pill ("Previously on Ch. 41 — Peek") near the bottom of the reader for 6 seconds or until dismissed.
- **Recap Peek Sheet**: Open a modal bottom sheet showing a horizontal swipeable pager of the last 2–3 pages with pinch-to-zoom support.
- **Actions**: Include a **Continue to Ch. 42** dismiss button and a **Don't show again** shortcut in reader settings.
- **Theme Tokens**: Use `Size`, `Gap`, `MaterialTheme.colorScheme`, and `strings.xml` for all labels.

---

## 5. Phased Rollout & Implementation Plan

- [ ] **Phase 1**: Add recap preference keys to [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt).
- [ ] **Phase 2**: Implement `CheckRecapEligibilityUseCase` with Injekt constructor defaults and unit tests.
- [ ] **Phase 3**: Build `RecapPeekBottomSheet` composable and wire the dismissible chip in [`ReaderControls.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderControls.kt).
- [ ] **Phase 4**: Add offline-unavailable fallback handling and settings toggles.

---

## 6. Verification Plan

- **Unit Tests**: Test gap threshold boundaries (13 days vs 14 days), first chapter (no previous chapter), and already-dismissed sessions.
- **State Integrity Test**: Confirm opening and closing the recap sheet does not alter `last_page_read` or `last_read`.
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
