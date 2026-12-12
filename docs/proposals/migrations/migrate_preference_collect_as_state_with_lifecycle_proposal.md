# Technical Proposal: Migrating Preference Flow Collections to Lifecycle-Aware `collectAsStateWithLifecycle()`

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x UI Lifecycle Modernization & Battery Preservation  
**Execution Order:** Cross-Cutting Infrastructure / Compose Modernization  
**Prerequisites:** Addition of [`Preference<T>.collectAsStateWithLifecycle()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/extensions/PreferenceExtensions.kt) in `ref/rock-solid-webtoon-compose-viewer`  
**Related Proposals:** [`decouple_settings_screens_jobs_and_io_proposal.md`](../decoupling/decouple_settings_screens_jobs_and_io_proposal.md)  
**Implementation State:** 🟡 Partially Implemented (Core extension landed in `PreferenceExtensions.kt`; `ComposeWebtoonViewer.kt` migrated; 14 files / 50+ sites pending migration)  

---

## 📌 Executive Summary & Motivation

In Jetpack Compose, flow collection must follow the host `LifecycleOwner` state. Collecting flows while an Activity or Composable is invisible wastes CPU cycles, drains battery, and triggers extra layout work.

Neko enforces this rule in `.agents/AGENTS.md`:
> **Always use `collectAsStateWithLifecycle()`**: When collecting `StateFlow` or `Flow` streams inside Jetpack Compose, always use `collectAsStateWithLifecycle()` from `androidx.lifecycle.compose` to ensure safe, lifecycle-bounded coroutine execution.

However, Neko's presentation layer still uses a legacy Compose extension in [`PreferenceExtensions.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/extensions/PreferenceExtensions.kt):

```kotlin
@Composable
fun <T> Preference<T>.collectAsState(): State<T> {
    val flow = remember(this) { changes() }
    return flow.collectAsState(initial = get())
}
```

This extension calls `androidx.compose.runtime.collectAsState()`. That binds its coroutine to the **Composition** instead of the host **`Lifecycle`**. When the user backgrounds the app, locks the device, or switches tabs, the collector stays active. Any background write to SharedPreferences or DataStore (such as library updates, downloads, or backups) triggers flow emissions and Compose recompositions.

### The Objective
Migrate all appropriate Composable preference collectors from `Preference<T>.collectAsState()` to `Preference<T>.collectAsStateWithLifecycle()`. Deprecate the old extension and add checks to prevent regressions.

---

## 2. Architectural Comparison: Composition vs. Lifecycle Binding

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant Activity as ReaderActivity / SettingsScreen
    participant Lifecycle as Android Lifecycle (LifecycleOwner)
    participant Legacy as Preference.collectAsState()
    participant Modern as Preference.collectAsStateWithLifecycle()
    participant PrefFlow as Preference.changes() Flow

    Note over Activity, PrefFlow: App in Foreground (State: RESUMED)
    PrefFlow-->>Legacy: Emits pref change -> Recomposes
    PrefFlow-->>Modern: Emits pref change -> Recomposes

    User->>Activity: Presses Home / Screen Turns Off
    Activity->>Lifecycle: Transitions to ON_STOP / STOPPED

    Note over Activity, PrefFlow: Background State (Screen Invisible)
    PrefFlow-->>PrefFlow: Background sync updates Preference
    PrefFlow-->>Legacy: ⚠️ Emits flow update, wastes CPU & keeps coroutine running!
    Modern--xModern: 🛑 Coroutine cancelled at ON_STOP (Zero CPU / Zero Battery Drain)

    User->>Activity: Returns to App
    Activity->>Lifecycle: Transitions to ON_START / STARTED
    Modern->>PrefFlow: Resubscribes with latest get() value immediately
    PrefFlow-->>Modern: Emits updates normally
```

### Key Differences

| Feature | `Preference<T>.collectAsState()` | `Preference<T>.collectAsStateWithLifecycle()` |
| :--- | :--- | :--- |
| **Collection Scope** | Composition lifecycle (stops only on dispose) | Android `LifecycleOwner` (stops on `ON_STOP`, resumes on `ON_START`) |
| **Background Behavior** | Active coroutine; drains battery and handles broadcasts | Paused automatically; cancels coroutine while invisible |
| **Initial Value Source** | Synchronous `Preference.get()` | Synchronous `Preference.get()` (no flicker on resume) |
| **Lifecycle Safety** | Runs background recomposition work | Lifecycle-safe (Android Architecture Standard) |
| **Repository Rule Adherence** | ❌ Violates `AGENTS.md` Compose rule | ✅ Complies with `AGENTS.md` |

---

## 3. Codebase Audit: Comprehensive Usage Inventory

A codebase audit found **14 files** and **over 50 call sites** using `Preference<T>.collectAsState()`. They fall into three categories:

### A. Reader Subsystem (High Impact)

The reader is Neko's most performance-sensitive subsystem. Collecting preferences in backgrounded reader activities or bottom sheets adds unnecessary overhead.

| File | Usages | Collected Preferences | Priority |
| :--- | :---: | :--- | :---: |
| [`ReaderActivity.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt) | 8 | `readerTheme`, `readerBottomButtons`, `cropBorders`, `grayscale`, `defaultOrientationType`, `pageLayout`, `sliderPosition` | **P0** |
| [`ComposePagerViewer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt) | 3 | `animatedPageTransitions`, `readerTheme`, `preloadPageAmount` | **P0** |
| [`PagerPageItem.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/PagerPageItem.kt) | 5 | `imageScaleType`, `doublePageGap`, `invertDoublePages`, `readerThemePref`, `zoomStart` | **P0** |
| [`ReaderSettingsSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderSettingsSheet.kt) | 28+ | `defaultReadingMode`, `readerTheme`, `showPageNumber`, `keepScreenOn`, `alwaysShowChapterTransition`, `cropBordersWebtoon`, `webtoonSidePadding`, `webtoonEnableZoomOut`, `webtoonNav`, `splitTallImages`, `imageScaleType`, `doublePageGap`, `navigateToPan`, `landscapeZoom`, `pagerCutoutBehavior`, etc. | **P1** |
| [`ComposeWebtoonViewer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposeWebtoonViewer.kt) | 6 | `readerTheme`, `webtoonSidePadding`, `animatedPageTransitionsWebtoon`, `webtoonDisableGaps`, `webtoonEnableZoomOut`, `preloadPageAmount` | **Completed** |

> [!NOTE]
> In [`ReaderActivity.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt), `collectAsState` was aliased as `import org.nekomanga.presentation.extensions.collectAsState as preferenceCollectAsState` because `collectAsStateWithLifecycle` was already imported for ViewModel StateFlows.

### B. Settings Screens & Core Preference UI Framework (Broad Impact)

Neko renders settings items with [`PreferenceItem.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/PreferenceItem.kt). Migrating these core components adds lifecycle safety to all settings screens.

| File | Usages | Scope & Description | Priority |
| :--- | :---: | :--- | :---: |
| [`PreferenceItem.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/PreferenceItem.kt) | 5 | `TogglePreference`, `ListPreference`, `MultiChoicePreference`, `BasicListPreference` item wrappers | **P0 (Cascading)** |
| [`SettingsItems.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/SettingsItems.kt) | 1 | Shared settings item preference collectors | **P1** |
| [`AppearanceSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AppearanceSettingsScreen.kt) | 1 | `nightMode` | **P1** |
| [`DataStorageSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt) | 1 | `lastAutoBackupTimestamp` | **P1** |
| [`DownloadSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DownloadSettingsScreen.kt) | 3 | `downloadNewChaptersInCategories`, `excludeCategoriesInDownloadNew`, `downloadNewChapters` | **P1** |
| [`LibrarySettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/LibrarySettingsScreen.kt) | 3 | `updateInterval`, `whichCategoriesToUpdate`, `whichCategoriesToExclude` | **P1** |
| [`ReaderSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/ReaderSettingsScreen.kt) | 5 | `colorEInk16bit`, `imageScaleType`, `pageLayout`, `doublePageRotate`, `readWithVolumeKeys` | **P1** |

### C. Shared Presentation Components & Onboarding

| File | Usages | Description | Priority |
| :--- | :---: | :--- | :---: |
| [`StorageLocation.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/storage/StorageLocation.kt) | 1 | `storageDirPref` directory picker | **P2** |
| [`ThemeSelector.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/theme/ThemeSelector.kt) | 3 | `nightMode`, `darkTheme`, `lightTheme` | **P2** |
| [`ThemeStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt) | 1 | Onboarding `nightMode` selector | **P2** |

---

## 4. Where `collectAsStateWithLifecycle()` Is Appropriate vs. Inappropriate

Use these rules to decide where to migrate:

### ✅ Where It IS Appropriate (Must Migrate)
1. **Screen-level Composables**: Migrate any Composable hosted in an Activity, Fragment, or Navigation backstack entry (for example, `ReaderActivity`, `AppearanceSettingsScreen`, `LibrarySettingsScreen`).
2. **Modal Sheets & Dialogs**: Migrate Composables in bottom sheets or dialogs attached to a `LifecycleOwner` (for example, `ReaderSettingsSheet`).
3. **Reusable UI Components**: Migrate UI items rendered inside a lifecycle-backed composition (for example, `ThemeSelector`, `PreferenceItem`).
4. **Reader Page & Viewer Overlays**: Migrate Composable views for reader pages and transitions (for example, `ComposePagerViewer`, `PagerPageItem`).

### ❌ Where It Is NOT Appropriate (Must NOT Use / Exclude)
1. **Non-Composable / Domain / Data Layers**:
   - Never call Composable extensions in `UseCases`, `Repositories`, or `Background Jobs`. Use pure coroutine APIs instead: `preference.changes().collect { ... }`, `preference.get()`, or `preference.set()`.
2. **Custom Offscreen / Headless Compositions**:
   - Without a `LocalLifecycleOwner` (for example, image generation, canvas snapshots, or headless tests), `collectAsStateWithLifecycle()` throws `IllegalStateException`. Use synchronous `preference.get()` or a constant state instead.
3. **Composables Requiring Instantaneous Resumption Without Lifecycle Restarts**:
   - The default `minActiveState = Lifecycle.State.STARTED` handles multi-window mode. If a component must observe only while focused, pass `Lifecycle.State.RESUMED` explicitly.

---

## 5. Implementation Specification

### 5.1 Extension Function Definition

The extension in [`PreferenceExtensions.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/extensions/PreferenceExtensions.kt) provides lifecycle-bounded collection:

```kotlin
package org.nekomanga.presentation.extensions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tachiyomi.core.preference.Preference

/**
 * Collects values from this [Preference] as Compose [State] bounded by the current [LifecycleOwner].
 *
 * Automatically stops collecting when the lifecycle drops below [minActiveState] (default [Lifecycle.State.STARTED])
 * to prevent background CPU and battery drain.
 */
@Composable
fun <T> Preference<T>.collectAsStateWithLifecycle(
    minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
): State<T> {
    val flow = remember(this) { changes() }
    return flow.collectAsStateWithLifecycle(initialValue = get(), minActiveState = minActiveState)
}

/**
 * @deprecated Use [collectAsStateWithLifecycle] to ensure flow collection pauses when the screen is in the background.
 */
@Deprecated(
    message = "Use collectAsStateWithLifecycle() to ensure lifecycle-bounded collection and prevent background battery drain",
    replaceWith = ReplaceWith("collectAsStateWithLifecycle()"),
    level = DeprecationLevel.WARNING,
)
@Composable
fun <T> Preference<T>.collectAsState(): State<T> {
    val flow = remember(this) { changes() }
    return androidx.compose.runtime.collectAsState(initial = get())
}
```

### 5.2 Migration Pattern Examples

#### Case A: Direct Import Replacement (Standard Screen / Component)

```diff
- import org.nekomanga.presentation.extensions.collectAsState
+ import org.nekomanga.presentation.extensions.collectAsStateWithLifecycle

  @Composable
  fun ThemeSelector(preferences: UiPreferences) {
-     val nightMode by preferences.nightMode().collectAsState()
-     val darkAppTheme by preferences.darkTheme().collectAsState()
-     val lightAppTheme by preferences.lightTheme().collectAsState()
+     val nightMode by preferences.nightMode().collectAsStateWithLifecycle()
+     val darkAppTheme by preferences.darkTheme().collectAsStateWithLifecycle()
+     val lightAppTheme by preferences.lightTheme().collectAsStateWithLifecycle()
  }
```

#### Case B: De-aliasing in `ReaderActivity.kt`

```diff
- import org.nekomanga.presentation.extensions.collectAsState as preferenceCollectAsState
+ import org.nekomanga.presentation.extensions.collectAsStateWithLifecycle as preferenceCollectAsStateWithLifecycle

- val readerTheme by readerPreferences.readerTheme().preferenceCollectAsState()
+ val readerTheme by readerPreferences.readerTheme().preferenceCollectAsStateWithLifecycle()
```

#### Case C: Core Preference Item Framework (`PreferenceItem.kt`)

```diff
  @Composable
  fun TogglePreference(item: Preference.PreferenceItem.TogglePreference) {
-     val value by item.pref.collectAsState()
+     val value by item.pref.collectAsStateWithLifecycle()
      ...
  }
```

---

## 6. Phased Migration Plan

```mermaid
graph TD
    subgraph M1["Phase 1: Foundation (Done)"]
        F1["PreferenceExtensions.kt: Add collectAsStateWithLifecycle()"]
        F2["ComposeWebtoonViewer.kt: Migrate viewer preferences"]
        F3["PreferenceExtensions.kt: Mark collectAsState() @Deprecated"]
    end

    subgraph M2["Phase 2: Reader Subsystem Alignment"]
        R1["ReaderActivity.kt (8 call sites)"]
        R2["ComposePagerViewer.kt (3 call sites)"]
        R3["PagerPageItem.kt (5 call sites)"]
        R4["ReaderSettingsSheet.kt (28+ call sites)"]
    end

    subgraph M3["Phase 3: Settings Framework & Shared Components"]
        S1["PreferenceItem.kt (Core toggle, list, multi-choice)"]
        S2["SettingsItems.kt & Screen Composables"]
        S3["ThemeSelector.kt, StorageLocation.kt, ThemeStep.kt"]
    end

    subgraph M4["Phase 4: Enforcement & Cleanup"]
        E1["Escalate DeprecationLevel to ERROR"]
        E2["Remove unconstrained collectAsState()"]
        E3["Verify with ktfmtCheck and testDebugUnitTest"]
    end

    M1 --> M2
    M2 --> M3
    M3 --> M4
```

### Milestone Breakdown

1. **Phase 1: Foundation (Completed in `ref/rock-solid-webtoon-compose-viewer`)**
   - Added `Preference<T>.collectAsStateWithLifecycle()` to [`PreferenceExtensions.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/extensions/PreferenceExtensions.kt).
   - Migrated all preference collectors in [`ComposeWebtoonViewer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposeWebtoonViewer.kt).
   - Verified that `./gradlew ktfmtCheck` and `./gradlew ktfmtFormat` pass.

2. **Phase 2: Reader Subsystem Migration (Target: Next Reader Stabilization PR)**
   - Migrate [`ReaderActivity.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt).
   - Migrate [`ComposePagerViewer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/ComposePagerViewer.kt) and [`PagerPageItem.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/viewer/PagerPageItem.kt).
   - Migrate [`ReaderSettingsSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/reader/ReaderSettingsSheet.kt) (can be batched with Step R6 of the reader track).

3. **Phase 3: Settings Framework & Shared Components (Target: Settings Modernization PR)**
   - Migrate [`PreferenceItem.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/PreferenceItem.kt) and [`SettingsItems.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/SettingsItems.kt).
   - Migrate Settings sub-screens ([`AppearanceSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AppearanceSettingsScreen.kt), [`DataStorageSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt), [`DownloadSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DownloadSettingsScreen.kt), [`LibrarySettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/LibrarySettingsScreen.kt), [`ReaderSettingsScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/ReaderSettingsScreen.kt)).
   - Migrate [`ThemeSelector.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/theme/ThemeSelector.kt), [`StorageLocation.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/storage/StorageLocation.kt), and [`ThemeStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt).

4. **Phase 4: Deprecation Enforcement & Guardrails**
   - Add `@Deprecated(level = DeprecationLevel.WARNING)` to `Preference<T>.collectAsState()`.
   - After downstream PRs land, raise the level to `DeprecationLevel.ERROR` and remove the old implementation.

---

## 7. Verification & Testing Strategy

1. **Unit Testing**:
   - Verify that `Preference<T>.collectAsStateWithLifecycle()` emits the initial `get()` value.
   - Verify with Compose UI tests that `preference.set(newValue)` updates the Composable state.
2. **Lifecycle Pause Verification**:
   - Verify that pausing the lifecycle stops collection. Verify that resuming restarts collection with the latest value.
3. **Static Analysis**:
   - Run `./gradlew ktfmtCheck` and `./gradlew detekt` to block new calls to unconstrained `collectAsState()`.
