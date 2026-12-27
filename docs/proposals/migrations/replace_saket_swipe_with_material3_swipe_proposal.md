# Technical Proposal: Replace `me.saket.swipe` with Native Compose Material 3 Swipe Components

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Dependency Hygiene  
**Implementation State:** 🔴 Completely New Migration (Centered in `ChapterSwipe.kt` + 4 Row Callers)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) declares `swipe = "me.saket.swipe:swipe:1.3.0"`, included in [`app/build.gradle.kts`](../../../app/build.gradle.kts). All swipe behavior flows through [`ChapterSwipe.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/ChapterSwipe.kt) (`SwipeableActionsBox`, `SwipeAction`), consumed by `ChapterRow.kt`, `UpdatesCard.kt`, `NewlyAddedCard.kt`, and `DownloadChapterRow.kt`.
>
> **What This Proposal Adds:**
> This proposal re-implements `ChapterSwipe` on top of native Compose Foundation `AnchoredDraggable` / Material 3 `SwipeToDismissBox` (preserving spring-back snap behavior, haptic feedback, and start/end actions) and removes `me.saket.swipe:swipe`.

---

## 1. Executive Summary & Vision

`me.saket.swipe:swipe:1.3.0` was built when Compose lacked first-class swipe-action and anchored-draggable primitives. Because it has not been actively updated for newer Compose releases, migrating `ChapterSwipe` to native Compose Foundation `AnchoredDraggable` (or Material 3 `SwipeToDismissBox` with reset) removes external upgrade risk while keeping the exact UX readers expect when swiping chapters to mark read, bookmark, or download.

### The Objective
Replace `me.saket.swipe` behind [`ChapterSwipe.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/ChapterSwipe.kt) using an owned `NekoSwipeAction` model and native Compose gesture APIs, then remove `compose.swipe`.

---

## 2. Technical Specifications

1. **Owned Action Model**:
   - Define `@Immutable data class NekoSwipeAction(val icon: @Composable () -> Unit, val background: Color, val onSwipe: () -> Unit)` inside `ChapterSwipe.kt`.
2. **Spring-Back Behavior (Not Permanent Dismiss)**:
   - Chapter swipe actions toggle state (read/unread, bookmark, download) and must snap the row smoothly back to center rather than dismissing the row from the list.
   - Implement with Compose Foundation `AnchoredDraggableState` (anchors: `Start`, `Center`, `End`), triggering haptic feedback (`HapticFeedbackType.LongPress`) upon crossing the configurable action threshold and invoking `onSwipe()` on release before animating back to `Center`.
3. **Call-Site Migration**:
   - Update `ChapterRow.kt`, `UpdatesCard.kt`, `NewlyAddedCard.kt`, and `DownloadChapterRow.kt` to pass `NekoSwipeAction` instead of `me.saket.swipe.SwipeAction`.
4. **Catalog Cleanup**:
   - Remove `swipe` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and `implementation(compose.swipe)` from [`app/build.gradle.kts`](../../../app/build.gradle.kts).

---

## 3. Verification Plan

- [ ] **Step 1**: Implement `NekoSwipeAction` and native `AnchoredDraggable`-based `ChapterSwipe` with `@Preview` states.
- [ ] **Step 2**: Migrate `ChapterRow.kt`, `UpdatesCard.kt`, `NewlyAddedCard.kt`, and `DownloadChapterRow.kt`.
- [ ] **Step 3**: Remove `me.saket.swipe:swipe` from version catalog and build script.
- [ ] **Step 4**: Verify start/end swipe thresholds, haptic feedback, RTL direction, vertical `LazyColumn` scroll coexistence, and `./gradlew testDebugUnitTest lintDebug`.
