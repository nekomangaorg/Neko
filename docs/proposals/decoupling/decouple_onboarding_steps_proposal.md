# Technical Proposal: Decoupling Onboarding Steps from Service Locators, Direct Preferences & Activity Lifecycle

**Status:** Completed / Landed  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Architectural Decoupling  
**Execution Order:** Phase 1 (Architectural Foundations & Isolated Wins) — Step 4 (Priority: Low-Medium / Isolated Flow)  
**Prerequisites:** None (Self-Contained Onboarding Wizard)  
**Downstream Dependents:** None (Independent Leaf Flow)  
**Implementation State:** 🟢 Decoupled (Stateless steps with UI state models, OnboardingViewModel, and lifecycle-bounded Compose collections)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`StorageStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/StorageStep.kt#L31-L98) and [`ThemeStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt#L24-L97):
> - **Service Locator Inside UI Components**:
>   - In [`StorageStep.kt:L33`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/StorageStep.kt#L33):  
>     `private val storagePref = Injekt.get<StoragePreferences>().baseStorageDirectory()`
>   - In [`ThemeStep.kt:L27`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt#L27):  
>     `private val preferences: PreferencesHelper = Injekt.get()`
> - **Internal Mutable State & File Picker Launching**:
>   - `StorageStep` holds mutable state (`private var _isComplete by mutableStateOf(false)`) and collects flows inside `LaunchedEffect`:
>     ```kotlin
>     LaunchedEffect(Unit) {
>         storagePref.changes().collectLatest { _isComplete = storagePref.isSet() }
>     }
>     ```
> - **Direct Preferences Mutation & Activity Recreation**:
>   - In [`ThemeStep.kt:L78-L96`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt#L78-L96), button clicks update `preferences.darkTheme().set(theme)` and `preferences.nightMode().set(nightMode)` directly. They also recreate the Activity directly:
>     ```kotlin
>     (context as? Activity)?.let { activity -> ActivityCompat.recreate(activity) }
>     ```
>
> **What This Proposal Solves:**
> Remove all `Injekt.get()` calls, internal mutable state, preference writes, and `ActivityCompat.recreate()` calls from `StorageStep` and `ThemeStep`. Move state and actions into `OnboardingViewModel` to enable stateless `@Preview`s and unit tests.

---

## 1. Executive Summary & Vision

Onboarding steps guide new users through app setup. Coupling step classes to `Injekt`, `PreferencesHelper`, `StoragePreferences`, and `ActivityCompat` breaks separation of concerns. It also prevents isolated `@Preview` rendering.

### The Objective
Decouple [`StorageStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/StorageStep.kt) and [`ThemeStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt):
1. Remove all `Injekt.get()` calls from step classes.
2. Move storage validation and completion status to `OnboardingViewModel`.
3. Move theme updates and Activity recreation triggers to the ViewModel and host container.
4. Define immutable UI models (`StorageStepUiState`, `ThemeStepUiState`) and action callbacks.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Coupled Flow
        Step1["StorageStep"] -->|Injekt.get()| SP["StoragePreferences"]
        Step1 -->|Internal state| MutState["_isComplete mutableStateOf"]
        Step2["ThemeStep"] -->|Injekt.get()| Prefs["PreferencesHelper"]
        Step2 -->|Mutates directly| MutPref["preferences.nightMode().set()"]
        Step2 -->|Direct Activity call| Recreate["ActivityCompat.recreate(activity)"]
    end

    subgraph Proposed Decoupled Architecture
        OVM["OnboardingViewModel"] -->|Collects Prefs| State["OnboardingUiState (Storage & Theme States)"]
        State --> Host["OnboardingScreen (Host)"]
        Host -->|Passes StorageStepUiState| SStep["Stateless StorageStep"]
        Host -->|Passes ThemeStepUiState| TStep["Stateless ThemeStep"]
        SStep -->|onSelectStorageClicked| Host
        TStep -->|onThemeSelected(theme, isDark)| OVM
        OVM -->|Dispatches Single Event| RecreateEvent["SingleLiveEvent.RecreateActivity"]
        RecreateEvent --> Host
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Immutable Step UI States

```kotlin
@Immutable
data class StorageStepUiState(
    val currentStoragePath: String,
    val isStorageConfigured: Boolean,
)

@Immutable
data class ThemeStepUiState(
    val lightTheme: Themes,
    val darkTheme: Themes,
    val nightMode: Int,
    val followSystemTheme: Boolean,
)
```

### 3.2 Sealed Onboarding Actions

```kotlin
sealed interface OnboardingAction {
    data object RequestStoragePicker : OnboardingAction
    data class SelectTheme(val theme: Themes, val isDark: Boolean) : OnboardingAction
    data class SetNightMode(val nightMode: Int) : OnboardingAction
    data class SetFollowSystemTheme(val follow: Boolean) : OnboardingAction
    data object OpenStorageHelpLink : OnboardingAction
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Stateless StorageStep Composable

```kotlin
@Composable
fun StorageStepContent(
    uiState: StorageStepUiState,
    onSelectStorage: () -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(Size.medium).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Size.small),
    ) {
        Text(
            text = stringResource(
                R.string.onboarding_storage_info,
                stringResource(R.string.app_name),
                uiState.currentStoragePath,
            )
        )

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = onSelectStorage,
        ) {
            Text(stringResource(R.string.onboarding_storage_action_select))
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = Size.small),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        Text(
            text = stringResource(
                R.string.onboarding_storage_help_info,
                stringResource(R.string.app_name),
            )
        )
        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenHelp,
        ) {
            Text(stringResource(R.string.onboarding_storage_help_action))
        }
    }
}
```

### 4.2 Stateless ThemeStep Composable

```kotlin
@Composable
fun ThemeStepContent(
    uiState: ThemeStepUiState,
    onThemeSelected: (Themes, Boolean) -> Unit,
    onFollowSystemToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(Size.medium)) {
        ThemeSelector(
            currentTheme = if (uiState.followSystemTheme) uiState.lightTheme else uiState.lightTheme,
            onThemeChange = { onThemeSelected(it, false) },
            darkThemeSelector = false,
        )
        Gap(Size.small)
        ThemeSelector(
            currentTheme = uiState.darkTheme,
            onThemeChange = { onThemeSelected(it, true) },
            darkThemeSelector = true,
        )
        ThemeFollowSystemSwitch(
            modifier = Modifier.padding(vertical = Size.small),
            nightMode = uiState.nightMode,
            onToggle = onFollowSystemToggle,
        )
    }
}
```

---

## 5. Technical Footprint & Integration

1. **[`StorageStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/StorageStep.kt)**:
   - Remove `Injekt.get<StoragePreferences>()` and `_isComplete by mutableStateOf(false)`.
   - Extract UI into stateless `StorageStepContent`.
2. **[`ThemeStep.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/onboarding/ThemeStep.kt)**:
   - Remove `Injekt.get<PreferencesHelper>()`.
   - Remove `ActivityCompat.recreate(activity)` from UI code. Emit a recreation event through the ViewModel channel.
   - Extract UI into stateless `ThemeStepContent`.
3. **`OnboardingViewModel.kt`**:
   - Manage `StorageStepUiState` and `ThemeStepUiState` flows.
   - Handle storage permission callbacks, picker callbacks, and theme updates.
4. **New Previews**: Add `@Preview` for `StorageStepContent` and `ThemeStepContent` with mock light/dark themes.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 1 (Architectural Foundations & Isolated Wins) — Step 4**  
> **Prerequisites:** None (Self-Contained).  
> **Unlocks:** None (Independent Leaf Flow).  
>
> Decoupling `StorageStep` and `ThemeStep` from `Injekt.get()`, `PreferencesHelper`, and `ActivityCompat.recreate()` turns onboarding into stateless composables. This change has no impact on other core workflows.

- [x] **Step 1**: Define `StorageStepUiState` and `ThemeStepUiState` models.
- [x] **Step 2**: Add state flows and theme update handlers to `OnboardingViewModel`.
- [x] **Step 3**: Refactor `StorageStep.kt` to be stateless and remove `Injekt.get()`.
- [x] **Step 4**: Refactor `ThemeStep.kt` to be stateless, removing `Injekt` and direct `ActivityCompat.recreate()`.
- [x] **Step 5**: Add Compose previews for each onboarding step.
- [x] **Step 6**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
