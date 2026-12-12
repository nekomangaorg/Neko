# Technical Proposal: Decoupling Presentation Repositories & Eliminating Layer Inversion

**Status:** Complete / Landed  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Architectural Decoupling  
**Execution Order:** Phase 1 (Architectural Foundations & Isolated Wins) — Step 1 (Priority: Critical / Foundation)  
**Prerequisites:** None (Root Data/Domain Layer Cleanup)  
**Downstream Dependents:** [`decouple_feed_screen_jobs_and_actions_proposal.md`](decouple_feed_screen_jobs_and_actions_proposal.md), [`decouple_browse_and_display_screen_navigation_proposal.md`](decouple_browse_and_display_screen_navigation_proposal.md)  
**Implementation State:** 🟢 Landed in `ref/decouple-presentation-repositories-s1` (Relocated repositories to `data.repository`, purged Compose imports and mutable class state, introduced domain entities `BrowseHomeSection` and `FeedItem`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Data access and repository logic currently live in the presentation layer:
> - In [`BrowseRepository.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseRepository.kt#L1-L32):
>   - Defined in package `org.nekomanga.presentation.screens.browse`.
>   - Injects data sources via `Injekt.get()` in default parameters: `private val mangaDex: MangaDex = Injekt.get<SourceManager>().mangaDex`, `mangaRepository: MangaRepository = Injekt.get()`, etc.
>   - In [`BrowseRepository.kt:L101-L110`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseRepository.kt#L101-L110), maps network responses into `HomePageManga`. `HomePageManga` is a UI model in `BrowseScreenUiState.kt`.
>   - Runs batching and database logic inside a presentation package. It chunks blocked groups and uploaders by 900, queries repositories, fetches missing MangaDex items, and inserts rows into Room.
> - In [`FeedRepository.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/feed/FeedRepository.kt#L1-L47):
>   - Defined in package `org.nekomanga.presentation.screens.feed`.
>   - **Line 3**: `import androidx.compose.ui.util.fastAny`. A data repository depends directly on Jetpack Compose UI utilities.
>   - Operates on and returns `FeedManga`, a presentation UI model.
>   - Keeps mutable state and date formatters across calls: `private val bySeriesSet = mutableSetOf<Long>()` and `val dateFormat = SimpleDateFormat(...)`.
>   - Contains 641 lines of business and data logic that belong in the domain or data layer.
>
> **What This Proposal Solves:**
> Fix the layer inversion by moving data fetching to `org.nekomanga.data.repository`. Remove Compose dependencies from repositories, return domain models instead of UI models, and move UI mapping into ViewModels.

---

## 1. Executive Summary & Vision

The presentation layer must depend on the domain and data layers, never the reverse. Keeping `*Repository` classes in `presentation.screens.*` that import Compose utilities (`androidx.compose.ui.util.fastAny`) breaks separation of concerns. It also complicates unit tests and blocks reuse in workers or widgets.

### The Objective
Decouple [`BrowseRepository.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseRepository.kt) and [`FeedRepository.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/feed/FeedRepository.kt):
1. Move repository classes from `org.nekomanga.presentation.screens.*` to `org.nekomanga.data.database.repository.*` or `org.nekomanga.data.repository.*`.
2. Remove Jetpack Compose imports (`fastAny`) and UI formatters (`SimpleDateFormat`) from repositories.
3. Return domain entities (`BrowseHomeSection`, `FeedUpdateGroup`) instead of UI models (`HomePageManga`, `FeedManga`).
4. Make repositories stateless by moving `bySeriesSet` into ViewModel state.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Layer Inversion
        BrowseVM["BrowseViewModel"] --> BrowseRepo["presentation.screens.browse.BrowseRepository"]
        BrowseRepo -->|Directly returns UI model| HomeUI["HomePageManga (UI State)"]
        FeedVM["FeedViewModel"] --> FeedRepo["presentation.screens.feed.FeedRepository"]
        FeedRepo -->|Imports| ComposeUtil["androidx.compose.ui.util.fastAny"]
        FeedRepo -->|Directly returns UI model| FeedUI["FeedManga (UI State)"]
    end

    subgraph Proposed Clean Architecture
        BVM["BrowseViewModel"] --> GetHomeUC["GetHomePageUseCase / BrowseRepository"]
        GetHomeUC --> DataRepoB["data.repository.BrowseRepositoryImpl"]
        DataRepoB -->|Returns pure domain entity| DomainHome["BrowseHomeSection (Domain)"]
        BVM -->|Maps domain to UI state| HomeUI2["HomePageManga (UI State)"]

        FVM["FeedViewModel"] --> FeedUC["FeedUseCases / FeedRepository"]
        FeedUC --> DataRepoF["data.repository.FeedRepositoryImpl (No Compose imports)"]
        DataRepoF -->|Returns pure domain entity| DomainFeed["FeedGroup (Domain)"]
        FVM -->|Maps domain to UI state| FeedUI2["FeedManga (UI State)"]
    end
```

---

## 3. Proposed Domain & Data Contracts

### 3.1 Domain Models (Replacing UI Models in Data Layer)

```kotlin
// In org.nekomanga.domain.browse
data class BrowseHomeSection(
    val displayScreenType: DisplayScreenType,
    val mangaList: List<DisplayManga>,
)

// In org.nekomanga.domain.feed
data class FeedItem(
    val mangaId: Long,
    val mangaTitle: String,
    val chapterItems: List<ChapterItem>,
    val lastUpdated: Long,
)
```

### 3.2 Relocated Clean Repository Interface

```kotlin
package org.nekomanga.data.database.repository

import com.github.michaelbull.result.Result
import org.nekomanga.domain.browse.BrowseHomeSection
import org.nekomanga.domain.filter.DexFilters
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.domain.network.ResultError

interface BrowseRepository {
    fun isLoggedIn(): Boolean
    suspend fun getRandomManga(): Result<DisplayManga, ResultError>
    suspend fun getSearchPage(page: Int, filters: DexFilters): Result<Pair<Boolean, List<DisplayManga>>, ResultError>
    suspend fun getHomePage(): Result<List<BrowseHomeSection>, ResultError>
    suspend fun getFollows(): Result<List<DisplayManga>, ResultError>
}
```

---

## 4. ViewModel & Presentation Layer Refactoring

### 4.1 UI Mapping in ViewModels

`BrowseViewModel` and `FeedViewModel` map domain data into UI models:

```kotlin
// In BrowseViewModel.kt
private fun List<BrowseHomeSection>.toUiState(): List<HomePageManga> {
    return map { section ->
        HomePageManga(
            displayScreenType = section.displayScreenType,
            displayManga = section.mangaList.distinctBy { it.url },
        )
    }
}
```

### 4.2 Removing Compose Dependency from Data Layer

In `FeedRepositoryImpl`, replace Compose `fastAny` with Kotlin `any()`:
```kotlin
// BEFORE (app/src/main/java/org/nekomanga/presentation/screens/feed/FeedRepository.kt:3)
import androidx.compose.ui.util.fastAny
// ...
chapterList.fastAny { it.isUnread }

// AFTER (app/src/main/java/org/nekomanga/data/repository/FeedRepositoryImpl.kt)
// Pure Kotlin stdlib — zero Compose or UI framework dependencies
chapterList.any { it.isUnread }
```

---

## 5. Technical Footprint & Integration

1. **Move Files**:
   - `app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseRepository.kt` $\to$ `app/src/main/java/org/nekomanga/data/repository/BrowseRepository.kt`.
   - `app/src/main/java/org/nekomanga/presentation/screens/feed/FeedRepository.kt` $\to$ `app/src/main/java/org/nekomanga/data/repository/FeedRepository.kt`.
2. **[`BrowseViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseViewModel.kt)**: Import `org.nekomanga.data.repository.BrowseRepository` and map `BrowseHomeSection` to `HomePageManga`.
3. **[`FeedViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/feed/FeedViewModel.kt)**: Import `org.nekomanga.data.repository.FeedRepository`, hold `bySeriesSet` in the ViewModel, and map domain items to `FeedManga`.
4. **App DI Module**: Update Injekt bindings to register repositories in their data packages.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 1 (Architectural Foundations & Isolated Wins) — Step 1**  
> **Prerequisites:** None (Root Data/Domain Layer Cleanup).  
> **Unlocks:** Step 7 ([`decouple_feed_screen_jobs_and_actions_proposal.md`](decouple_feed_screen_jobs_and_actions_proposal.md)) and Step 9 ([`decouple_browse_and_display_screen_navigation_proposal.md`](decouple_browse_and_display_screen_navigation_proposal.md)).  
>
> Move `BrowseRepository` and `FeedRepository` from presentation packages into `org.nekomanga.data.repository` and return domain models (`BrowseHomeSection`, feed models). This foundational change prepares all later Browse and Feed screen refactorings.

- [x] **Step 1**: Create `BrowseHomeSection` domain model and define `BrowseRepository` interface in `org.nekomanga.data.repository`.
- [x] **Step 2**: Relocate `BrowseRepository` implementation, remove `HomePageManga` dependency, and add mapping in `BrowseViewModel`.
- [x] **Step 3**: Relocate `FeedRepository`, remove `androidx.compose.ui.util.fastAny`, and extract `SimpleDateFormat` thread-local formatting.
- [x] **Step 4**: Move mutable `bySeriesSet` state from `FeedRepository` into `FeedViewModel`.
- [x] **Step 5**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
