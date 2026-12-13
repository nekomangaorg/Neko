# Technical Proposal: Decoupling FeedScreen from Background Job Orchestration, Duplicate Rules & Flow Propagation

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 2 (Screen Jobs & Workflow Decoupling) — Step 7 (Priority: High / Screen Architecture)  
**Prerequisites:** Step 1 ([`decouple_presentation_repositories_proposal.md`](decouple_presentation_repositories_proposal.md))  
**Downstream Dependents:** None  
**Implementation State:** 🟢 Implemented (`ValidateChapterDownloadUseCase` extracted, `FeedViewModel` manages library updates and download validation, and `FeedScreen` collects state lifecycle-safely before passing immutable models to `FeedWrapper`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`FeedScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt#L144-L198), UI composables manage background jobs, duplicate domain checks, and pass raw `StateFlow` instances:
> - **Lines 144–156 (`downloadClick`)**:
>   Duplicates domain rules and hardcoded toast messages across screens:
>   ```kotlin
>   if (MdConstants.UnsupportedOfficialGroupList.contains(chapterItem.chapter.scanlator)) {
>       context.toast("${chapterItem.chapter.scanlator} not supported, try WebView")
>   } else if (chapterItem.chapter.isUnavailable) {
>       context.toast("Chapter is not available")
>   } else {
>       feedViewModel.downloadChapter(chapterItem, feedManga, downloadAction)
>   }
>   ```
> - **Lines 158–164 (`updateLibrary`)**:
>   Queries and controls `LibraryUpdateJob` directly inside the Composable action block:
>   ```kotlin
>   if (LibraryUpdateJob.isRunning(context) && !start) {
>       LibraryUpdateJob.stop(context)
>   } else if (!LibraryUpdateJob.isRunning(context) && start) {
>       LibraryUpdateJob.startNow(context)
>   }
>   ```
> - **Lines 182–198 (`FeedWrapper`)**:
>   Passes 4 raw `StateFlow<T>` objects (`feedScreenFlow`, `updateScreenFlow`, `historyScreenFlow`, `summaryScreenFlow`) into child composables. Calls `collectAsState()` without `collectAsStateWithLifecycle()`.
>
> **What This Proposal Solves:**
> Hoist library job start and stop triggers to `FeedViewModel`. Move download eligibility checks into a shared domain UseCase. Update `FeedWrapper` to accept immutable UI state models collected at the screen boundary.

---

## 1. Executive Summary & Vision

Passing `StateFlow` objects into nested composables limits UI reuse. It forces child composables to handle reactive streams and risks background collection when not lifecycle-aware. Copying validation checks for unsupported scanlator groups between `MangaScreen` and `FeedScreen` also causes bug drift.

### The Objective
Decouple [`FeedScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt):
1. Delegate library update execution (`startNow` and `stop`) to `FeedViewModel`.
2. Reuse chapter download validation across screens.
3. Hoist all `StateFlow` collection to `FeedScreen` with `collectAsStateWithLifecycle()`.
4. Pass immutable data models (`feedState`, `updatesState`, `historyState`, `summaryState`) into `FeedWrapper`.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Architecture
        UI["FeedWrapper Composable"] -->|Takes StateFlow<T>| CF["collectAsState()"]
        UI -->|Direct Call| LUJ["LibraryUpdateJob.startNow() / stop()"]
        UI -->|Scanlator Rule & Toasts| Dupe["Duplicated Blacklist Check"]
    end

    subgraph Proposed Architecture
        VM["FeedViewModel"] -->|Controls| LUJ2["LibraryUpdateJob"]
        VM -->|Validates via| DUC["ValidateChapterDownloadUseCase"]
        Screen["FeedScreen (Top-Level)"] -->|collectAsStateWithLifecycle()| VM
        Screen -->|Evaluated Immutable States| Wrapper["Stateless FeedWrapper\n(state, onAction)"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Shared Domain `ValidateChapterDownloadUseCase`

```kotlin
class ValidateChapterDownloadUseCase {
    sealed interface DownloadEligibility {
        object Eligible : DownloadEligibility
        data class UnsupportedGroup(val groupName: String) : DownloadEligibility
        object Unavailable : DownloadEligibility
    }

    operator fun invoke(scanlator: String?, isUnavailable: Boolean): DownloadEligibility {
        if (scanlator != null && MdConstants.UnsupportedOfficialGroupList.contains(scanlator)) {
            return DownloadEligibility.UnsupportedGroup(scanlator)
        }
        if (isUnavailable) {
            return DownloadEligibility.Unavailable
        }
        return DownloadEligibility.Eligible
    }
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Hoisting State Collection in `FeedScreen`

```kotlin
@Composable
fun FeedScreen(
    navigationRail: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    feedViewModel: FeedViewModel,
    mainDropdown: AppBar.MainDropdown,
    mainDropdownShowing: Boolean,
    openManga: (Long) -> Unit,
    windowSizeClass: WindowSizeClass,
) {
    // Collect once at screen root with lifecycle awareness
    val feedState by feedViewModel.feedScreenState.collectAsStateWithLifecycle()
    val updatesState by feedViewModel.updatesScreenPagingState.collectAsStateWithLifecycle()
    val historyState by feedViewModel.historyScreenPagingState.collectAsStateWithLifecycle()
    val summaryState by feedViewModel.summaryScreenPagingState.collectAsStateWithLifecycle()

    FeedWrapper(
        feedScreenState = feedState,
        updatesScreenState = updatesState,
        historyScreenState = historyState,
        summaryScreenState = summaryState,
        onDownloadChapter = feedViewModel::downloadChapter,
        onToggleLibraryUpdate = feedViewModel::toggleLibraryUpdate,
        ...
    )
}
```

### 4.2 Decoupling `FeedWrapper`

```kotlin
@Composable
private fun FeedWrapper(
    feedScreenState: FeedScreenState,
    updatesScreenState: UpdatesScreenPagingState,
    historyScreenState: HistoryScreenPagingState,
    summaryScreenState: SummaryScreenPagingState,
    onDownloadChapter: (ChapterItem, FeedManga, MangaConstants.DownloadAction) -> Unit,
    onToggleLibraryUpdate: (Boolean) -> Unit,
    ...
)
```

No `StateFlow` types pass into `FeedWrapper`. The child composable becomes stateless and previewable.

---

## 5. Technical Footprint & Integration

1. **[`FeedScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt)**: Replace `collectAsState()` with `collectAsStateWithLifecycle()`. Remove `LibraryUpdateJob` imports and the download validation branch.
2. **[`FeedViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/feed/FeedViewModel.kt)**: Implement `toggleLibraryUpdate(start: Boolean)` and inject `ValidateChapterDownloadUseCase`.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 2 (Screen Jobs & Workflow Decoupling) — Step 7**  
> **Prerequisites:** Step 1 ([`decouple_presentation_repositories_proposal.md`](decouple_presentation_repositories_proposal.md)) — Move `FeedRepository` to `org.nekomanga.data.repository` and return domain entities before refactoring `FeedScreen`.  
> **Unlocks:** None (Completes Feed screen updates).  
>
> Decoupling `FeedScreen` isolates the UI from `LibraryUpdateJob`, removes `StateFlow` prop-drilling, and routes chapter download validation through `ValidateChapterDownloadUseCase`.

- [x] **Step 1**: Implement `ValidateChapterDownloadUseCase` and add unit tests.
- [x] **Step 2**: Add `toggleLibraryUpdate()` to `FeedViewModel`.
- [x] **Step 3**: Update `FeedViewModel.downloadChapter()` to validate eligibility and emit feedback.
- [x] **Step 4**: Refactor `FeedScreen.kt` to hoist `collectAsStateWithLifecycle()` calls and pass plain models to `FeedWrapper`.
- [x] **Step 5**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
