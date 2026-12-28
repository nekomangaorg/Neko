# Technical Proposal: "Surprise Me" Random Unread Picker (With Quick Constraints)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Discovery & Library UX  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko already exposes rich library metadata and filter models in [`LibraryViewModel.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryViewModel.kt), [`LibraryScreenState.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryScreenState.kt), and `org.nekomanga.presentation.screens.library.filter.*`, plus a "Random" entry point for MangaDex Browse. However, Neko has no random picker scoped to the user's own library with customizable constraints.
>
> **What This Proposal Adds:**
> This proposal adds a **"Surprise Me" Random Manga Picker** inside the Library (with optional quick constraints such as category, unread-only, completed-only, downloaded-only, and maximum chapter length) to help readers overcome choice fatigue.

---

## 1. Executive Summary & Vision

Readers with hundreds of "Plan to Read" or unread library series frequently scroll up and down without picking something to read. A fast, constrained randomizer turns a daunting backlog into a playful one-tap decision ("pick a completed series from my Favorites under 50 chapters that I have not started yet").

### The Objective
Add a **Pick Random Manga** bottom sheet / dialog reachable from Library actions that filters the user's library using quick constraints, selects a non-repeating random match, and offers one-tap **Start Reading**, **Open Details**, or **Reroll**.

### Key Highlights
1. **Quick Constraint Chips**: Filter candidate pool by Category, Unread Only, Not Started Only, Completed Only, Downloaded Only, and Chapter Length Bucket (*Short <= 30 ch*, *Medium 31–100 ch*, *Long 100+ ch*, *Any*).
2. **Non-Repeating Reroll Deck**: Shuffles the candidate pool in memory so tapping **Reroll** cycles through distinct matches before repeating any title.
3. **Instant Launch**: Displays cover art, title, tags, unread count, and estimated chapter length with direct **Start Reading** (opens next unread chapter) and **Open Details** buttons.
4. **Zero Database Migration**: Operates cleanly over existing in-memory / DAO library data with zero Room schema changes.

---

## 2. Architectural Design

```mermaid
graph TD
    LibraryUI[LibraryScreenTopBar / ButtonBar] -->|"Open Picker"| Sheet[RandomPickerSheet]
    Sheet --> VM[LibraryViewModel / RandomPickerController]
    VM --> UseCase[PickRandomLibraryMangaUseCase]

    UseCase -->|"Filter + Shuffle Deck"| Candidates["Filtered LibraryMangaItem Pool"]
    Candidates -->|"Next Pick + Remaining Count"| Sheet

    Sheet -->|"Start Reading"| Reader[ReaderActivity]
    Sheet -->|"Open Details"| MangaScreen[Manga Details Screen]
```

---

## 3. Domain Specifications

Create pure Kotlin models and UseCase in `org.nekomanga.domain.library`:

```kotlin
package org.nekomanga.domain.library

import androidx.compose.runtime.Immutable

enum class ChapterLengthBucket {
    Any,
    Short,  // <= 30 chapters
    Medium, // 31..100 chapters
    Long,   // > 100 chapters
}

@Immutable
data class RandomPickerConstraints(
    val categoryId: Int? = null, // null = all categories (respecting active category by default)
    val unreadOnly: Boolean = true,
    val notStartedOnly: Boolean = false,
    val completedOnly: Boolean = false,
    val downloadedOnly: Boolean = false,
    val lengthBucket: ChapterLengthBucket = ChapterLengthBucket.Any,
)
```

### `PickRandomLibraryMangaUseCase` Rules
- Accept an injectable `Random = Random.Default` for deterministic unit tests.
- Filter candidates using `RandomPickerConstraints` and exclude previously rolled manga IDs from the current session (`excludedIds: Set<Long>`) until the deck empties, then reset gracefully.
- Return `RandomPickResult.Match(item, matchingPoolSize)` or `RandomPickResult.Empty` when no library manga matches the chosen constraints.

---

## 4. UI / UX Design Specifications

- **Entry Point**: Add a dice / shuffle icon button in [`LibraryAppBarActions.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryAppBarActions.kt) (or overflow menu) labeled `Pick random manga` (`strings.xml`).
- **Reveal Bottom Sheet (`RandomPickerSheet`)**:
  - Top section: Horizontally scrollable `FilterChip` constraint row + live candidate count (`42 matches`).
  - Center card: Cover art (`MangaCover`), title, status, unread badge, top 3 genre chips, and concise synopsis preview (2 lines).
  - Bottom actions: **Reroll** (`OutlinedButton`), **Details** (`TextButton`), and **Start Reading** (`Button`).
  - Empty state: Clear message ("No manga match these filters") with a one-tap **Reset Filters** button.
- **Motion**: Smooth crossfade / scale transition (`AnimatedContent`) on Reroll with subtle haptic feedback.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Define `RandomPickerConstraints`, `ChapterLengthBucket`, and `PickRandomLibraryMangaUseCase` with injectable `Random`.
- [ ] **Step 2**: Wire picker state and actions into `LibraryViewModel` (keeping hoisted `@Immutable` state).
- [ ] **Step 3**: Build stateless `RandomPickerSheet` composable with `@Preview` annotations using `Size`, `Gap`, and `MaterialTheme.colorScheme` tokens.
- [ ] **Step 4**: Add entry point to `LibraryAppBarActions` and localized strings in `app/src/main/res/values/strings.xml`.
- [ ] **Step 5**: Add unit tests for every constraint filter, non-repeating deck exhaustion/reset, and empty-pool handling.
