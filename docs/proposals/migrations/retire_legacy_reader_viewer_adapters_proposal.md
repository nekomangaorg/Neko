# Technical Proposal: Retire Legacy `BaseViewer` / `PagerViewer` / `WebtoonViewer` Adapter Shell

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x / 4.0 Reader Architecture  
**Implementation State:** 🟡 Partially Present Baseline (Compose Viewers Live in `ComposePagerViewer.kt` & `ComposeWebtoonViewer.kt`; Legacy Imperative Shell Still Wraps Them)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko has already moved actual page rendering into Jetpack Compose via [`ComposePagerViewer.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt) and [`ComposeWebtoonViewer.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposeWebtoonViewer.kt). However, [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt) still instantiates and calls imperative viewer wrappers: [`BaseViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/BaseViewer.kt), [`PagerViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt) (`L2RPagerViewer`, `R2LPagerViewer`, `VerticalPagerViewer`), and [`WebtoonViewer.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webtoon/WebtoonViewer.kt), which still hold direct `ReaderActivity` references and `Injekt.get()` calls.
>
> **Coordination Note**: Aligns directly with [Reader Domain Controller Migration Plan](../../migrations/reader_domain_controller_migration_plan.md) and Phase 6 Step 20 of [docs/proposals/README.md](../README.md).
>
> **What This Proposal Adds:**
> This proposal eliminates the legacy imperative `BaseViewer` adapter shell so `ReaderActivity` renders `ComposePagerViewer` and `ComposeWebtoonViewer` directly from `ReaderViewModel`'s unidirectional Compose state and event flows.

---

## 1. Executive Summary & Vision

Keeping the imperative `BaseViewer` / `PagerViewer` / `WebtoonViewer` classes around Compose viewers creates double state ownership: `ReaderActivity` pushes chapters and commands into `BaseViewer`, `BaseViewer` holds `Activity` references and mutates controllers, and the Compose viewers then observe those controllers. Retiring this shell simplifies reader lifecycle, removes Activity leaks, and makes reader navigation, page transitions, and future features (auto-scroll, foldable hinge layouts) purely Compose-native.

### The Objective
Delete `BaseViewer`, `PagerViewer`, `PagerViewers`, `WebtoonViewer`, `PagerConfig`, and `WebtoonConfig` imperative wrappers by routing `ReaderViewModel` state and commands straight into `ReaderScreen` -> `ComposePagerViewer` / `ComposeWebtoonViewer`.

---

## 2. Architectural Comparison

```mermaid
flowchart TD
    subgraph Before["Current (Double Bridge)"]
        RA1[ReaderActivity] --> BV["BaseViewer (PagerViewer / WebtoonViewer)"]
        BV --> Ctrl1["ReaderPagerController / ReaderWebtoonController"]
        Ctrl1 --> CV1["ComposePagerViewer / ComposeWebtoonViewer"]
        BV -.->|"Holds Activity Ref & Injekt.get()"| RA1
    end

    subgraph After["Target (Direct Unidirectional Compose)"]
        RA2["ReaderActivity (Thin Host)"] --> RS[ReaderScreen Composable]
        RVM[ReaderViewModel] -->|"ReaderUiState (StateFlow)"| RS
        RVM -->|"ReaderNavCommand (SharedFlow)"| RS
        RS -->|"readingMode = Pager"| CPV[ComposePagerViewer]
        RS -->|"readingMode = Webtoon"| CWV[ComposeWebtoonViewer]
        CPV -->|"Callbacks (onPageChanged, onMenuToggle)"| RVM
        CWV -->|"Callbacks (onPageChanged, onMenuToggle)"| RVM
    end
```

---

## 3. Migration Steps

1. **Move Viewer Config Flows into `ReaderViewModel`**:
   - Fold `PagerConfig` and `WebtoonConfig` preference observations into `ReaderViewModel` (producing existing immutable `PagerViewerConfigUiModel` and `WebtoonViewerConfigUiModel` via `collectAsStateWithLifecycle()`).
2. **Replace Imperative Viewer Method Calls with `ReaderNavCommand` Events**:
   - Convert `viewer.moveToPage(page)`, `viewer.handleKeyEvent(event)`, `viewer.setChapters(chapters)`, and `viewer.destroy()` into reactive state updates (`ViewerChapters` in `ReaderUiState`) and one-shot `ReaderNavCommand` emissions collected inside `ComposePagerViewer` / `ComposeWebtoonViewer`.
3. **Hoist `ReaderScreen` Composable**:
   - Introduce a root `ReaderScreen` composable inside `ReaderActivity.setContent {}` that switches cleanly between `ComposePagerViewer` and `ComposeWebtoonViewer` based on `uiState.readingModeType` without imperatively adding/removing Android `ComposeView` containers.
4. **Delete Legacy Imperative Shell**:
   - Remove `BaseViewer.kt`, `PagerViewer.kt`, `PagerViewers.kt`, `WebtoonViewer.kt`, `PagerConfig.kt`, `WebtoonConfig.kt`, and `ViewerConfig.kt`.

---

## 4. Verification Plan

- [ ] **Step 1**: Audit every call to `viewer?.` inside [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt) and map each to `ReaderUiState` or `ReaderNavCommand`.
- [ ] **Step 2**: Migrate Pager viewer (`LTR`, `RTL`, `Vertical`) to direct `ReaderScreen` hosting first, verifying double-page spreads, wide-page split, tap zones, volume keys, and chapter transitions.
- [ ] **Step 3**: Migrate Webtoon viewer (`Webtoon`, `Continuous Vertical`) to direct `ReaderScreen` hosting, verifying tall-image splitting, zoom-out, side padding, and overscroll chapter transitions.
- [ ] **Step 4**: Delete legacy viewer shell files and run `./gradlew testDebugUnitTest lintDebug assembleDebug` plus LeakCanary verification across repeated reader open/close cycles.
