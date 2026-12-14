# Technical Proposal: Decoupling TrackingSheet from Domain Models, Functional Providers & Dialog State Multiplexing

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 11 (Priority: High / Subdomain Controller Contract)  
**Prerequisites:** None  
**Downstream Dependents:** Step 14 ([`decouple_manga_details_share_and_header_proposal.md`](decouple_manga_details_share_and_header_proposal.md)), Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md))  
**Implementation State:** 🟢 Implemented (Lambda providers and domain object matching replaced by `TrackingSheetUiState` and `TrackServiceCardUiModel`, status/score/date formatting and dialog state hoisted to `MangaViewModel`, `TrackingUiAction` wired, and Compose `@Preview`s added)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`TrackingSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingSheet.kt), the sheet composable couples directly to domain models and manages multiple dialog states internally:
> - **Lines 64–65**: Accepts lambda providers instead of immutable data models:
>   `servicesProvider: () -> List<TrackServiceItem>`, `tracksProvider: () -> List<TrackItem>`.
> - **Lines 150–157**: Matches items and creates domain objects inside the Composable rendering loop:
>   ```kotlin
>   servicesProvider().forEach { service ->
>       val track = tracksProvider().firstOrNull { it.trackServiceId == service.id }
>       val trackAndService = if (track != null) TrackAndService(track, service) else null
>   ```
> - **Lines 76–82**: Holds 6 separate mutable dialog states inside the sheet: `statusDialog`, `scoreDialog`, `removeTrackDialog`, `chapterTrackDialog`, `calendarStartTrackDialog`, and `calendarFinishedTrackDialog`.
> - **Lines 124–144**: Creates domain objects (`TrackingDate`, `ReadingDate`) inside UI click handlers.
> - Depends on `java.text.DateFormat` and passes date formatting to child composables.
>
> **What This Proposal Solves:**
> Replace lambda providers in `TrackingSheet` with `List<TrackServiceCardUiModel>`. Format dates and score labels in the ViewModel, and move dialog state into a single hoisted UI state model.

---

## 1. Executive Summary & Vision

Bottom sheets in Jetpack Compose must receive an immutable list of cards and emit user events upward. Managing internal dialog states, searching across lists, and creating domain models (`TrackAndService`, `TrackingDate`) makes the sheet hard to maintain. It also prevents previews and causes recomposition bugs.

### The Objective
Decouple [`TrackingSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingSheet.kt):
1. Replace `servicesProvider` and `tracksProvider` with an evaluated UI model list.
2. Format track statuses, scores, and dates in `MangaViewModel`.
3. Combine the 6 dialog states into one hoisted `ActiveTrackingDialog` sealed model.
4. Make `TrackingSheet` stateless and support `@Preview`.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Architecture
        Sheet["TrackingSheet Composable"] -->|Invokes| P1["servicesProvider()"]
        Sheet -->|Invokes| P2["tracksProvider()"]
        Sheet -->|firstOrNull Matching| M["TrackAndService Construction"]
        Sheet -->|Manages 6 States| D["Status, Score, Remove, Chapter, StartDate, FinishDate Dialogs"]
    end

    subgraph Proposed Architecture
        VM["MangaViewModel"] --> Map["Pre-maps Track & Service + Formats Dates"]
        VM -->|Emits StateFlow| UI["Stateless TrackingSheet"]
        UI -->|Displays| Cards["List<TrackServiceCardUiModel>"]
        UI -->|Emits Event| Act["onTrackingAction(TrackingUiAction)"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Immutable Tracking UI Models

```kotlin
@Immutable
data class TrackingSheetUiState(
    val services: List<TrackServiceCardUiModel> = emptyList(),
    val activeDialog: TrackingDialogUiState? = null,
)

@Immutable
data class TrackServiceCardUiModel(
    val serviceId: Int,
    val serviceName: String,
    val logoDrawableRes: Int,
    val isTracked: Boolean,
    val statusText: String?,
    val scoreText: String?,
    val chapterText: String?,
    val startDateText: String?,
    val finishDateText: String?,
    val trackingUrl: String?,
)

sealed interface TrackingDialogUiState {
    data class Status(val serviceId: Int, val currentStatus: Int) : TrackingDialogUiState
    data class Score(val serviceId: Int, val currentScore: Float) : TrackingDialogUiState
    data class Chapter(val serviceId: Int, val currentChapter: Int) : TrackingDialogUiState
    data class Remove(val serviceId: Int, val serviceName: String) : TrackingDialogUiState
    data class DatePicker(val serviceId: Int, val isStartDate: Boolean, val timestamp: Long) : TrackingDialogUiState
}
```

### 3.2 Unified UI Actions

```kotlin
sealed interface TrackingUiAction {
    data class OpenLink(val url: String) : TrackingUiAction
    data class SearchTracker(val serviceId: Int) : TrackingUiAction
    data class ShowDialog(val dialog: TrackingDialogUiState) : TrackingUiAction
    object DismissDialog : TrackingUiAction
    data class UpdateStatus(val serviceId: Int, val newStatus: Int) : TrackingUiAction
    data class UpdateScore(val serviceId: Int, val newScore: Float) : TrackingUiAction
    data class UpdateChapter(val serviceId: Int, val newChapter: Int) : TrackingUiAction
    data class UpdateDate(val serviceId: Int, val isStartDate: Boolean, val timestamp: Long) : TrackingUiAction
    data class RemoveTracking(val serviceId: Int, val alsoRemoveRemote: Boolean) : TrackingUiAction
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Stateless `TrackingSheet` Signature

```kotlin
@Composable
fun TrackingSheet(
    themeColor: ThemeColorState,
    uiState: TrackingSheetUiState,
    onAction: (TrackingUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    BaseSheet(themeColor = themeColor) {
        // Render single active dialog if non-null
        uiState.activeDialog?.let { dialog ->
            TrackingDialogRenderer(dialog = dialog, themeColor = themeColor, onAction = onAction)
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Size.small),
        ) {
            uiState.services.forEach { serviceModel ->
                TrackingServiceCard(
                    model = serviceModel,
                    themeColor = themeColor,
                    onAction = onAction,
                )
            }
        }
    }
}
```

---

## 5. Technical Footprint & Integration

1. **[`TrackingSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingSheet.kt)**: Remove lines 60–194 and replace them with a declarative renderer.
2. **[`MangaConstants.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaConstants.kt)**: Integrate `TrackingSheetUiState` into `MangaScreenTrackState`.
3. **[`MangaViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaViewModel.kt)**: Map `TrackItem` and `TrackServiceItem` to `TrackServiceCardUiModel`.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 11**  
> **Prerequisites:** None.  
> **Unlocks:** Step 14 ([`decouple_manga_details_share_and_header_proposal.md`](decouple_manga_details_share_and_header_proposal.md)) for header tracking count badge and Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md)) — directly forms the interface contract for `MangaTrackingController`.  
>
> Decoupling `TrackingSheet` replaces 6 mutable dialog states, lambda providers, and domain conversions with `TrackingSheetUiState` and `TrackingUiAction`. This defines the contract for `MangaTrackingController`.

- [x] **Step 1**: Define `TrackingSheetUiState`, `TrackServiceCardUiModel`, and `TrackingUiAction`.
- [x] **Step 2**: Move tracking status formatting and date formatting to `MangaViewModel`.
- [x] **Step 3**: Consolidate dialog visibility into `TrackingDialogUiState` hoisted in `MangaViewModel`.
- [x] **Step 4**: Refactor `TrackingSheet.kt` into a stateless component and add `@Preview`.
- [x] **Step 5**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
