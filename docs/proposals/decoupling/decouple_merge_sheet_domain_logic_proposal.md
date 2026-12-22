# Technical Proposal: Decoupling MergeSheet from Domain Source Resolvers & Business Rules

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 12 (Priority: High / Subdomain Controller Contract)  
**Prerequisites:** None  
**Downstream Dependents:** Step 14 ([`decouple_manga_details_share_and_header_proposal.md`](decouple_manga_details_share_and_header_proposal.md)), Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md))  
**Implementation State:** 🟢 Implemented (`GetAvailableMergeSourcesUseCase` and `MergeSheetUiModels` extracted, `Injekt.get()` and merge filtering removed from `MergeSheet`, `MergeSheetUiState` computed reactively in `MangaViewModel`, and `@Preview` composables added)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`MergeSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/MergeSheet.kt), the sheet composable accesses the dependency injection container directly:
> - Line 140: `MergeType.getSource(mergedManga.mergeType, Injekt.get())` in `MergedItem` `onOpenWebView`.
> - Line 207: `MergeType.getSource(validMergeType, Injekt.get())` in `MergeLogo` `onLongClick`.
> - Line 247: `MergeType.getSource(selectedMergeType, Injekt.get())` in `SuccessResults` `mergeMangaLongClick`.
>
> Also, [`MergeSelectionSheet`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/MergeSheet.kt#L159-L230) runs domain business logic inside Compose:
> - Calculates active merge IDs and filters merge types using the `multiMerge` rule:
>   ```kotlin
>   val mergedTypeIds = isMergedManga.mergedMangaList.map { it.mergeType.id }.toSet()
>   validMergeTypes.filter { mergeType -> mergeType.multiMerge || !mergedTypeIds.contains(mergeType.id) }
>   ```
> - Filters existing URLs from `isMergedManga.mergedMangaList` for search queries.
>
> **What This Proposal Solves:**
> Remove all `Injekt.get()` calls, URL resolution, and merge filtering from the UI composables. Make the sheet stateless so it accepts pre-computed UI models. Move domain logic and source resolution to a UseCase and ViewModel.

---

## 1. Executive Summary & Vision

Jetpack Compose composables must only render UI state. They must not call service locators or run business filters. Calling `Injekt.get<SourceManager>()` in a Composable breaks Android Studio `@Preview`. It also blocks unit tests and couples the UI to data source classes.

### The Objective
Decouple [`MergeSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/MergeSheet.kt) from domain dependencies:
1. Remove all `Injekt.get()` calls from Compose lambdas.
2. Move merge availability filtering (`multiMerge` rules) into a UseCase.
3. Pass resolved URLs and event callbacks (`onOpenSourceUrl(url, title)`) instead of resolving sources on the UI thread.
4. Add standalone `@Preview` support for merge selection states.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Architecture [Current Tightly Coupled Flow]
        UI1["MergeSheet Composable"] -->|Injekt.get()| SM["SourceManager / Injekt"]
        UI1 -->|MergeType.getSource()| SR["MergedServerSource"]
        UI1 -->|Filters multiMerge| BL["In-Composable Business Rules"]
    end

    subgraph Proposed Decoupled Architecture [Clean Unidirectional Data Flow]
        VM["MangaViewModel / MergeViewModel"] -->|Invokes| UC["GetAvailableMergeSourcesUseCase"]
        UC -->|Returns| MS["Immutable MergeSheetUiState"]
        MS -->|Emits State| UI2["Stateless MergeSheet Composable"]
        UI2 -->|onSelectSource(type)| VM
        UI2 -->|onOpenWebView(url, title)| Nav["Navigation / Custom Tabs"]
    end
```

---

## 3. Proposed UI Models & Domain Contracts

### 3.1 Pure UI State Models

```kotlin
@Immutable
data class MergeSheetUiState(
    val isMerged: Boolean = false,
    val mergedItems: List<MergedItemUiModel> = emptyList(),
    val availableSources: List<MergeSourceUiModel> = emptyList(),
    val searchResults: MergeSearchResult = MergeSearchResult.Initial,
    val selectedSource: MergeSourceUiModel? = null,
)

@Immutable
data class MergedItemUiModel(
    val id: Long,
    val title: String,
    val sourceName: String,
    val coverUrl: String,
    val webUrl: String,
    val mergeType: MergeType,
)

@Immutable
data class MergeSourceUiModel(
    val mergeType: MergeType,
    val name: String,
    val iconRes: Int,
    val homeUrl: String,
    val isAvailable: Boolean = true,
)
```

### 3.2 Extracted UseCase

```kotlin
class GetAvailableMergeSourcesUseCase(
    private val sourceManager: SourceManager,
) {
    operator fun invoke(
        validMergeTypes: List<MergeType>,
        currentlyMergedTypes: Set<Int>,
    ): List<MergeSourceUiModel> {
        return validMergeTypes.map { mergeType ->
            val source = MergeType.getSource(mergeType, sourceManager)
            val homeUrl = if (mergeType.baseUrl.isNotEmpty()) {
                mergeType.baseUrl
            } else if (source is MergedServerSource) {
                source.hostUrl()
            } else {
                ""
            }
            MergeSourceUiModel(
                mergeType = mergeType,
                name = mergeType.name,
                iconRes = mergeType.toDrawableRes(),
                homeUrl = homeUrl,
                isAvailable = mergeType.multiMerge || !currentlyMergedTypes.contains(mergeType.id),
            )
        }
    }
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Stateless Composable Signature

Refactor [`MergeSheet`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/MergeSheet.kt) to accept resolved models and plain event callbacks:

```kotlin
@Composable
fun MergeSheet(
    themeColorState: ThemeColorState,
    uiState: MergeSheetUiState,
    onSelectSource: (MergeType) -> Unit,
    onRemoveMerge: (MergedItemUiModel) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectMergeCandidate: (SourceMergeManga) -> Unit,
    onOpenUrl: (url: String, title: String) -> Unit,
    onBack: () -> Unit,
)
```

### 4.2 Removing UI Calculations
- In `MergedItem`, `onOpenWebView` uses the pre-calculated `mergedItem.webUrl` directly:
  ```kotlin
  onOpenWebView = { onOpenUrl(mergedManga.webUrl, mergedManga.title) }
  ```
- In `MergeLogo`, `onLongClick` reads `source.homeUrl` from `MergeSourceUiModel`. It does not inspect or cast `MergedServerSource`.

---

## 5. Technical Footprint & Integration

1. **[`MergeSheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/MergeSheet.kt)**: Remove all `Injekt.get()` and business filtering.
2. **[`MangaConstants.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaConstants.kt)**: Update `MangaScreenMergeState` to wrap pre-computed UI models.
3. **[`MangaViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaViewModel.kt)**: Inject `GetAvailableMergeSourcesUseCase` and compute `MergeSheetUiState`.
4. **New Preview**: Add `MergeSheetPreview` with mock states for zero, one, and multiple merged sources.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 12**  
> **Prerequisites:** None.  
> **Unlocks:** Step 14 ([`decouple_manga_details_share_and_header_proposal.md`](decouple_manga_details_share_and_header_proposal.md)) for header merge count badge and Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md)) — directly forms the interface contract for `MangaMergeController`.  
>
> Decoupling `MergeSheet` removes `Injekt.get<SourceManager>()` and source resolution from Compose. It adds `GetAvailableMergeSourcesUseCase` and defines the contract for `MangaMergeController`.

- [x] **Step 1**: Define `MergeSheetUiState`, `MergedItemUiModel`, and `MergeSourceUiModel` in `org.nekomanga.presentation.components.sheets`.
- [x] **Step 2**: Create and unit-test `GetAvailableMergeSourcesUseCase`.
- [x] **Step 3**: Update `MangaViewModel` to compute `MergeSourceUiModel` with resolved web URLs.
- [x] **Step 4**: Refactor `MergeSheet.kt` and `MergeSelectionSheet` to consume UI state and remove `Injekt`.
- [x] **Step 5**: Add `@Preview` annotations for `MergeSheet` variants.
- [x] **Step 6**: Verify with `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
