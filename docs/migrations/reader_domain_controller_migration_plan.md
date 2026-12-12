# Architectural Migration Plan: Reader Navigation & Domain Controller Decoupling

> **Document Type**: Architecture & Engineering Migration Specification  
> **Status**: Active / In Progress  
> **Target Path**: `docs/migrations/reader_domain_controller_migration_plan.md`  
> **Target Milestone**: Pure Compose Reader Architecture & Domain Controller Decoupling  

---

## 1. Executive Summary & Objective

Neko migrated its reader UI from XML `Activity` and `Fragment` layouts to **Jetpack Compose**.

The UI now renders with Compose [`HorizontalPager`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt), [`VerticalPager`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt), and [`LazyColumn`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposeWebtoonViewer.kt). However, legacy Tachiyomi `ViewPager` and `RecyclerView` code still runs underneath. This creates a dual pagination model. Legacy adapters (`PagerViewerAdapter`, `WebtoonAdapter`) compute navigation state and chapter transitions, while Compose observes and displays them.

### Core Objectives
1. **Remove Headless View Artifacts**: Delete invisible Android `ViewPager` and `RecyclerView` allocations that run extra layout and scroll passes.
2. **Type-Safe Domain Models**: Replace untyped `List<Pair<Any, Any?>>` collections and runtime `is` / `as?` casts with immutable `sealed interface` hierarchies.
3. **Chapter Transition Tap & Gesture Parity**: Support single-tap chapter jumps and menu toggles on transition pages in all reading directions (LTR, RTL, Vertical, Webtoon).
4. **Decoupled Domain Controllers**: Move page math, double-page splitting, and chapter preloading into pure Kotlin domain controllers. Keep these controllers free of Android framework classes (`Context`, `Activity`, `View`).
5. **State Hoisting & Single Source of Truth**: Store transient UI state in [`ReaderViewModel`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt) with `SavedStateHandle` to survive process death.

---

## 2. Architecture: Current vs. Target State

### Current Architecture (Hybrid Dual-Headed Controller)

```mermaid
graph TD
    subgraph UI ["Compose Presentation Layer"]
        CPV["ComposePagerViewer / ComposeWebtoonViewer"]
        RTP["ReaderTransitionPage\n(PointerInput Tap Detection)"]
    end

    subgraph DualSync ["Dual-Headed State Sync"]
        CPV <-->|requestedPagePosition / snapshotFlow| PV["PagerViewer / WebtoonViewer"]
        PV -->|pager.setCurrentItem| LegacyView["Invisible ViewPager / RecyclerView\n(Phantom Allocations)"]
    end

    subgraph LegacyAdapter ["Legacy Adapter Math"]
        PV <--> PVA["PagerViewerAdapter / WebtoonAdapter\n(Untyped List<Pair<Any, Any?>>)"]
    end

    subgraph VM ["ViewModel & Domain"]
        PV --> RVM["ReaderViewModel / ChapterLoader"]
    end
```

### Target Architecture (Pure Domain Controller Engine)

```mermaid
graph TD
    subgraph Presentation ["1. Pure Compose Presentation Layer"]
        Screen["ReaderScreen (Stateless)"]
        Pager["HorizontalPager / VerticalPager / LazyColumn"]
        Transition["ReaderTransitionPage (rememberUpdatedState)"]
        Overlays["ReaderAppBar, BottomControls, Sheets"]
    end

    subgraph StateAndVM ["2. State Management & ViewModel"]
        RVM["ReaderViewModel\n(Single Source of Truth)"]
        SSH["SavedStateHandle\n(Process Death Persistence)"]
        UiState["StateFlow<ReaderUiState>\n(Immutable State Models)"]
        RVM <--> SSH
        RVM --> UiState
    end

    subgraph Domain ["3. Pure Domain Controllers (No Android Views)"]
        RDC["ReaderDomainController"]
        Splitter["PageSplitCalculator"]
        PreloadMgr["PreloadCoordinator"]
        RDC --> Splitter
        RDC --> PreloadMgr
    end

    subgraph Data ["4. Repository & Loader Layer"]
        Loader["ChapterLoader"]
        Downloader["DownloadManager (queueState Flow)"]
    end

    UiState --> Screen
    Screen -->|ReaderAction Intent| RVM
    RVM <--> RDC
    RDC <--> Loader
    Downloader --> UiState
```

---

## 3. Data Model & Type-Safe Hierarchy Contract

Do not evaluate `item is Pair<*, *>` at runtime. Define all reader items and navigation actions as strict sealed hierarchies:

### 3.1 Type-Safe Pager Items

```kotlin
package org.nekomanga.domain.reader.model

import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ReaderPageSplit

sealed interface ReaderItem {
    val key: String

    data class SinglePage(
        val page: ReaderPage,
    ) : ReaderItem {
        override val key: String get() = "page_${page.chapter.chapter.id}_${page.index}_${page.firstHalf}"
    }

    data class DualPageSpread(
        val firstPage: ReaderPage,
        val secondPage: ReaderPage?,
    ) : ReaderItem {
        override val key: String get() = "spread_${firstPage.chapter.chapter.id}_${firstPage.index}_${secondPage?.index}"
    }

    data class SplitPage(
        val originalPage: ReaderPage,
        val split: ReaderPageSplit,
    ) : ReaderItem {
        override val key: String get() = "split_${split.page.chapter.chapter.id}_${split.page.index}_${split.part}"
    }

    data class Transition(
        val transition: ChapterTransition,
    ) : ReaderItem {
        override val key: String get() = when (transition) {
            is ChapterTransition.Prev -> "trans_prev_${transition.from.chapter.id}_${transition.to?.chapter?.id}"
            is ChapterTransition.Next -> "trans_next_${transition.from.chapter.id}_${transition.to?.chapter?.id}"
        }
    }
}
```

### 3.2 Reader Navigation Actions & Intention Contracts

```kotlin
package org.nekomanga.domain.reader.model

import eu.kanade.tachiyomi.data.database.models.Chapter

sealed interface ReaderNavigationAction {
    data object ToggleMenu : ReaderNavigationAction
    data object HideMenu : ReaderNavigationAction
    data object ShowMenu : ReaderNavigationAction
    data object NextPage : ReaderNavigationAction
    data object PreviousPage : ReaderNavigationAction
    data class LoadChapter(val chapter: Chapter) : ReaderNavigationAction
    data class RetryChapterLoad(val chapterId: Long) : ReaderNavigationAction
    data class JumpToPage(val pageIndex: Int, val animated: Boolean) : ReaderNavigationAction
}
```

---

## 4. Phased Migration Roadmap

```mermaid
flowchart LR
    P1["Phase 1: Tap & Direction Parity\n(Complete)"] --> P2["Phase 2: Headless View Extinction\n(In Progress)"]
    P2 --> P3["Phase 3: State Hoisting & SavedState\n(Planned)"]
    P3 --> P4["Phase 4: Native Compose Subsampling\n(Future)"]

    classDef done fill:#2e7d32,stroke:#1b5e20,color:#fff
    classDef current fill:#f57f17,stroke:#e65100,color:#fff
    classDef planned fill:#37474f,stroke:#263238,color:#fff

    class P1 done
    class P2 current
    class P3,P4 planned
```

### Phase 1: Tap Navigation & Directional Boundary Parity *(Completed)*
- [x] **Transition Page Tap Detection**: Updated [`ReaderTransitionPage`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ReaderTransitionPage.kt) to compute normalized `PointF` coordinates (`0.0f..1.0f`) with `Modifier.pointerInput` and `detectTapGestures`.
- [x] **Navigation Region Integration**: Connected transition page taps to [`ViewerNavigation.getAction()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ViewerNavigation.kt) in [`ComposePagerViewer`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt) and [`ComposeWebtoonViewer`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposeWebtoonViewer.kt).
- [x] **Directional Movement Triggers**: Updated [`PagerViewer.moveRight()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt), [`PagerViewer.moveLeft()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt), and [`R2LPagerViewer`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewers.kt) to load chapters when tapped at outer transition boundaries.

### Phase 2: Headless View Extinction & Domain Controller Extraction *(Current)*
- [ ] **Remove Phantom View Instantiation**: Delete `createPager()` allocations of `L2RViewPager`, `VerticalViewPager`, and `WebtoonRecyclerView` in `PagerViewer` and `WebtoonViewer`.
- [ ] **Replace Legacy Adapter Data Structures**: Migrate [`PagerViewerAdapter.joinedItems`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewerAdapter.kt) from `MutableList<Pair<Any, Any?>>` to `ImmutableList<ReaderItem>`.
- [ ] **Decouple Activity References**: Replace direct `viewer.activity.*` calls with callbacks and event channels sent to [`ReaderViewModel`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderViewModel.kt).
- [ ] **Gesture Lifecycle Stability**: Wrap `onTap` closures in `rememberUpdatedState` inside [`ReaderTransitionPage`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ReaderTransitionPage.kt) to prevent gesture cancellation during recomposition.

### Phase 3: State Hoisting & Process Death Hardening *(Planned)*
- [ ] **Unified Reader UI State**: Hoist transient UI state (`overlayVisible`, `sheetType`, `currentPageIndex`, `activeChapterId`) into one immutable `StateFlow<ReaderUiState>`.
- [ ] **Compose Page Layout Menu & Legacy Popup Removal**: Replace [`ReaderActivity.showPageLayoutMenu()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt#L1652-L1684) (`window.decorView.popupMenu(...)`) with a Compose menu or sheet driven by `ReaderUiState`. Then remove [`View.popupMenu()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/view/ViewExtensions.kt#L100-L140), [`Cascade.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/widget/Cascade.kt), the View-only `libs.cascade` dependency, and the unused `ic_blank_24dp` and `ic_check_24dp` drawables. Update [`docs/reference/vector_icons.md`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/docs/reference/vector_icons.md) to match.
- [ ] **SavedStateHandle Integration**: Save the current chapter ID, page number, and viewer configuration in `SavedStateHandle` to survive process death.
- [ ] **Reactive Download Queue**: Connect download indicators on [`ReaderTransitionPage`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ReaderTransitionPage.kt) directly to `DownloadManager.queueState` flows.

### Phase 4: Native Compose Subsampling Image Engine *(Future Vision)*
- [ ] **Native Tiled Bitmap Decoder**: Implement a Compose `drawWithCache` canvas renderer backed by Kotlin coroutine tile workers.
- [ ] **100% Zero-Interop Tree**: Remove `AndroidView`, `SubsamplingScaleImageView`, and `PagerPageHolder` completely.

---

## 5. Critical Edge Cases & Concurrency Matrix

| Category | Edge Case Scenario | Risk / Failure Mode | Architectural Mitigation |
| :--- | :--- | :--- | :--- |
| **Touch Gestures** | Rapid double-tap or repeated clicks on Next on a Transition page | Duplicate chapter loads and coroutine flooding | `triggerLoadChapter` uses an `isTransitioning` re-entrancy lock with `try/finally`. |
| **Reading Direction** | Reading Right-to-Left (R2L) with Invert Tapping Mode enabled | Reversed tap zones or backward navigation | `ViewerNavigation.getAction()` inverts coordinates first. `R2LPagerViewer` maps Left $\rightarrow$ Next and Right $\rightarrow$ Prev. |
| **Dual Page Mode** | First or last chapter page is a wide double-page spread | Transition card attaches to a half-spread | `setJoinedItems` splits spreads into separate `ReaderItem.Transition` entries before emitting to UI. |
| **Recomposition** | Background download completes while user touches the screen | `pointerInput(onTap)` cancels the active touch gesture | Wrap the tap lambda in `rememberUpdatedState` to decouple the gesture key. |
| **Network Failure** | Next chapter fails to load (offline or API 500 error) | Transition page shows loading spinner forever | `ChapterPreloadStatusSection` observes `ReaderChapter.State.Error` and shows a Retry button. |
| **Process Death** | OS terminates the background activity on a transition page | Reader restores an invalid negative or out-of-bounds index | `SavedStateHandle` saves `activeChapterId` and restores it with `requestedPagePosition`. |

---

## 6. Verification & Quality Gate Checklist

- [x] **Lint & Repo Formatting**: Run `./gradlew ktfmtFormat` and confirm zero diffs.
- [x] **Compile Safety**: Run `./gradlew compileStandardDebugKotlin` and confirm it passes.
- [x] **Unit Testing**: Run `./gradlew testStandardDebugUnitTest` across reader and domain tests.
- [x] **Material 3 Tokens**: Use `org.nekomanga.presentation.theme.Size` tokens for all UI padding and spacing.
- [x] **Stateless Composables**: Pass immutable data models and event lambdas to composables. Do not pass `Activity` instances.
