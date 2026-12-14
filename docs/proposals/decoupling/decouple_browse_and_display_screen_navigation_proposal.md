# Technical Proposal: Decoupling Browse & Display Screens from Database Entities and In-UI Navigation Resolvers

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 2 (Screen Jobs & Workflow Decoupling) — Step 9 (Priority: High / Screen Architecture)  
**Prerequisites:** Step 1 ([`decouple_presentation_repositories_proposal.md`](decouple_presentation_repositories_proposal.md))  
**Downstream Dependents:** None  
**Implementation State:** 🟢 Implemented (`SavedFilterUiModel` replaces `BrowseFilterImpl` in `BrowseScreenState` and filter composables, `DisplayViewModel` resolves result item navigation events, and `BrowseScreen` collects state lifecycle-safely before passing immutable state to `BrowseWrapper`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`BrowseScreenState.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseScreenState.kt) and [`DisplayScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/DisplayScreen.kt), database entities leak into Compose UI state. Composables also run navigation routing logic directly:
> - In **`BrowseScreenState.kt` (lines 41 & 77)**:
>   - Imports and exposes the Room database entity `BrowseFilterImpl`:
>     `val savedFilters: List<BrowseFilterImpl> = listOf()`, `val loadFilter: (BrowseFilterImpl) -> Unit`.
> - In **`DisplayScreen.kt` (lines 106–121)**:
>   - The composable reads internal ViewModel properties. It runs conditional type checks to choose the next screen:
>     ```kotlin
>     resultItemClick = { uuid: String ->
>         val result =
>             if (viewModel.displayScreenType is DisplayScreenType.AuthorByName) {
>                 DisplayScreenType.AuthorWithUuid(title = viewModel.displayScreenType.title, uuid)
>             } else if (viewModel.displayScreenType is DisplayScreenType.GroupByName) {
>                 DisplayScreenType.GroupByUuid(title = viewModel.displayScreenType.title, uuid)
>             } else null
>         if (result != null) {
>             onNavigateTo(Screens.Display(result.toSerializable()))
>         }
>     }
>     ```
> - In **[`BrowseScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/BrowseScreen.kt#L141-L163)**:
>   - `BrowseWrapper` takes `browseScreenFlow: StateFlow<BrowseScreenState>` and calls `collectAsState()` without lifecycle bounds.
>
> **What This Proposal Solves:**
> Decouple `BrowseScreenState` from database entities by mapping them to `SavedFilterUiModel`. Remove ViewModel property checks and navigation branching from `DisplayScreen.kt`. Hoist flow collection with `collectAsStateWithLifecycle()`.

---

## 1. Executive Summary & Vision

Exposing Room database entities (such as `BrowseFilterImpl`) in Compose UI models breaks layer boundaries. It also prevents database schema changes without breaking the UI. Checking `if (viewModel.displayScreenType is ...)` inside a Composable and building navigation arguments there binds UI layout to routing logic.

### The Objective
Decouple Browse and Display screens:
1. Replace `BrowseFilterImpl` in `BrowseScreenState` with `SavedFilterUiModel`.
2. Move result item navigation resolution (`AuthorByName -> AuthorWithUuid`) into `DisplayViewModel`.
3. Emit navigation events from `DisplayViewModel` through a one-off event channel.
4. Pass evaluated UI state to `BrowseWrapper` with `collectAsStateWithLifecycle()`.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Architecture
        State["BrowseScreenState"] -->|Exposes DB Entity| DB["BrowseFilterImpl (Room Entity)"]
        UI["DisplayScreen Composable"] -->|Inspects| Prop["viewModel.displayScreenType"]
        UI -->|Type Casting & Serialization| Nav["Screens.Display(toSerializable())"]
    end

    subgraph Proposed Decoupled Flow
        Repo["FilterRepository"] --> VM1["BrowseViewModel"]
        VM1 -->|Maps to| UIModel["SavedFilterUiModel (Pure Immutable Model)"]
        UIModel --> BScreen["Stateless BrowseScreen"]

        DScreen["DisplayScreen"] -->|resultItemClick(uuid)| VM2["DisplayViewModel"]
        VM2 -->|Resolves Navigation Route| Event["Emit NavigationEvent.ToDisplay(serializable)"]
        Event --> Host["Navigation Observer / Host"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Clean UI Model for Filters

```kotlin
@Immutable
data class SavedFilterUiModel(
    val id: Long,
    val name: String,
    val isDefault: Boolean,
)
```

In `BrowseScreenState.kt`:
```kotlin
@Immutable
data class BrowseScreenState(
    ...
    val savedFilters: List<SavedFilterUiModel> = listOf(),
    ...
)

data class FilterActions(
    val filterClick: () -> Unit,
    val saveFilterClick: (String) -> Unit,
    val deleteFilterClick: (Long) -> Unit,
    val filterDefaultClick: (Long, Boolean) -> Unit,
    val loadFilter: (Long) -> Unit,
    val resetClick: () -> Unit,
    val filterChanged: (Filter) -> Unit,
)
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Cleaning up `DisplayScreen.kt`

The Composable no longer checks `viewModel.displayScreenType`:

```kotlin
// Before:
resultItemClick = { uuid ->
    val result = if (viewModel.displayScreenType is DisplayScreenType.AuthorByName) ...
    if (result != null) onNavigateTo(Screens.Display(result.toSerializable()))
}

// After:
resultItemClick = viewModel::onResultItemClick
```

In `DisplayViewModel`:
```kotlin
fun onResultItemClick(uuid: String) {
    val nextScreen = when (val type = displayScreenType) {
        is DisplayScreenType.AuthorByName -> DisplayScreenType.AuthorWithUuid(type.title, uuid)
        is DisplayScreenType.GroupByName -> DisplayScreenType.GroupByUuid(type.title, uuid)
        else -> null
    }
    if (nextScreen != null) {
        viewModelScope.launch {
            _navigationEvent.emit(DisplayNavigationEvent.NavigateToDisplay(nextScreen.toSerializable()))
        }
    }
}
```

The Composable collects this event with `ObserveAsEvents` or `LaunchedEffect`:
```kotlin
ObserveAsEvents(viewModel.navigationEvent) { event ->
    when (event) {
        is DisplayNavigationEvent.NavigateToDisplay -> onNavigateTo(Screens.Display(event.serializable))
    }
}
```

### 4.2 Decoupling `BrowseWrapper`
- Collect `browseScreenState` in top-level `BrowseScreen` with `collectAsStateWithLifecycle()`.
- Pass the evaluated `browseScreenState` into `BrowseWrapper`.

---

## 5. Technical Footprint & Integration

1. **[`BrowseScreenState.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/browse/BrowseScreenState.kt)**: Replace `BrowseFilterImpl` with `SavedFilterUiModel`.
2. **[`DisplayScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/DisplayScreen.kt)**: Remove lines 106–121. Delegate navigation to the ViewModel event channel.
3. **[`DisplayViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/source/latest/DisplayViewModel.kt)**: Add `onResultItemClick(uuid: String)` and a navigation event flow.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 2 (Screen Jobs & Workflow Decoupling) — Step 9**  
> **Prerequisites:** Step 1 ([`decouple_presentation_repositories_proposal.md`](decouple_presentation_repositories_proposal.md)) — Move `BrowseRepository` to `org.nekomanga.data.repository` and return domain `BrowseHomeSection` models before screen refactoring.  
> **Unlocks:** None (Completes Browse and Display screen updates).  
>
> Removing `BrowseFilterImpl` Room entities and UI navigation branches from `BrowseScreen` and `DisplayScreen` completes browse decoupling. All routing moves into `DisplayViewModel` event channels.

- [x] **Step 1**: Create `SavedFilterUiModel` and update `BrowseScreenState` and `FilterActions`.
- [x] **Step 2**: Update `BrowseViewModel` to map Room entities to `SavedFilterUiModel`.
- [x] **Step 3**: Move navigation destination resolution from `DisplayScreen.kt` to `DisplayViewModel`.
- [x] **Step 4**: Refactor `BrowseScreen.kt` to hoist state collection with `collectAsStateWithLifecycle()`.
- [x] **Step 5**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
