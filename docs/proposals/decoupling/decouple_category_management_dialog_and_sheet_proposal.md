# Technical Proposal: Decoupling Category Management Dialogs & Sheets from Validation & Diff Logic

**Status:** Completed / Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 1 (Architectural Foundations & Isolated Wins) — Step 2 (Priority: High / Core Domain)  
**Prerequisites:** None  
**Downstream Dependents:** [`decouple_library_screen_job_dispatching_proposal.md`](decouple_library_screen_job_dispatching_proposal.md)  
**Implementation State:** 🟢 Completed (Extracted UseCases, stateless components, ID lookup)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`AddEditCategoryDialog.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/dialog/AddEditCategoryDialog.kt) and [`EditCategorySheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/EditCategorySheet.kt), UI composables hold validation rules, set math, and plural string logic:
> - In **`AddEditCategoryDialog.kt` (lines 62–100)**:
>   - Receives `currentCategories: List<CategoryItem>`.
>   - Runs duplicate name checks inside `onValueChange`:
>     `validCategory = currentCategories.none { it.name.equals(categoryText.text, true) }`.
>   - Evaluates complex boolean validation logic across `isError`, `supportingText`, and `confirmButton.enabled`:
>     `!categoryText.text.isBlank() && (!validCategory && categorySelected.isBlank() || (!validCategory && categoryText.text != categorySelected))`.
> - In **`EditCategorySheet.kt` (lines 176–228)**:
>   - Embeds the domain helper `calculateText(...)` in the UI file.
>   - Runs set operations (`initialIds.contains`, differences, intersections) to detect added, removed, kept, or moved categories.
>   - Resolves plural strings (`R.plurals.category_plural`) and updates mutable UI state (`acceptText.value`) on each checkbox toggle.
> - In **[`AddEditCategoriesScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AddEditCategoriesScreen.kt#L97-L120)**:
>   - Uses category names as keys and finds category IDs with linear name scans:
>     `val id = nonSystemCategories.first { it.name.equals(editCategoryName, true) }.id`.
>
> **What This Proposal Solves:**
> Extract pure domain UseCases (`ValidateCategoryNameUseCase` and `CalculateCategoryDiffUseCase`). Decouple dialogs and sheets from domain entity lists. Make `AddEditCategoryDialog` and `EditCategorySheet` stateless, previewable UI components.

---

## 1. Executive Summary & Vision

UI dialogs and bottom sheets must handle only layout, input capture, and visual feedback. Putting string normalization, uniqueness checks, set diffing, and plural formatting in Composable functions breaks the Single Responsibility Principle. It also creates hard-to-test UI code.

### The Objective
Decouple category editing components:
1. Extract a unit-tested `ValidateCategoryNameUseCase` for duplicate checks and validation errors.
2. Extract a `CalculateCategoryDiffUseCase` that determines Add, Move, Remove, or Keep and outputs localized button labels.
3. Make `AddEditCategoryDialog` stateless by passing `text`, `errorText`, and `canConfirm`.
4. Update `AddEditCategoriesScreen` to reference categories by ID instead of name lookups.

---

## 2. Architectural Design

```mermaid
flowchart LR
    subgraph Current Architecture
        Dialog["AddEditCategoryDialog"] -->|Iterates & Validates| Cats["List<CategoryItem>"]
        Sheet["EditCategorySheet"] -->|calculateText() Set Math| Plurals["Quantity Strings & Diffing"]
    end

    subgraph Proposed Decoupled Architecture
        Input["User Types in Dialog"] --> VM["CategoryViewModel"]
        VM --> VUC["ValidateCategoryNameUseCase"]
        VUC -->|Emits State| DialogUI["Stateless AddEditCategoryDialog\n(text, errorText, canSave)"]

        Toggle["User Checks Category in Sheet"] --> VM
        VM --> DUC["CalculateCategoryDiffUseCase"]
        DUC -->|Emits State| SheetUI["Stateless EditCategorySheet\n(categories, confirmButtonText)"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Category Validation UseCase

```kotlin
class ValidateCategoryNameUseCase {
    sealed interface ValidationResult {
        object Valid : ValidationResult
        object Empty : ValidationResult
        object Duplicate : ValidationResult
    }

    operator fun invoke(
        name: String,
        existingNames: Collection<String>,
        currentName: String = "",
    ): ValidationResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return ValidationResult.Empty
        if (trimmed.equals(currentName.trim(), ignoreCase = true)) return ValidationResult.Valid
        val isDuplicate = existingNames.any { it.trim().equals(trimmed, ignoreCase = true) }
        return if (isDuplicate) ValidationResult.Duplicate else ValidationResult.Valid
    }
}
```

### 3.2 Category Diff UseCase

```kotlin
class CalculateCategoryDiffUseCase {
    data class DiffResult(
        val actionType: CategoryActionType,
        val targetName: String?,
        val count: Int,
    )

    enum class CategoryActionType {
        Add,
        Move,
        Remove,
        Keep,
    }

    operator fun invoke(
        initialCategoryIds: Set<Int>,
        selectedCategoryIds: Set<Int>,
        idToNameMap: Map<Int, String>,
        isAddingToLibrary: Boolean,
    ): DiffResult {
        val sameIds = selectedCategoryIds.intersect(initialCategoryIds)
        val addedIds = selectedCategoryIds - initialCategoryIds
        val removedIds = initialCategoryIds - selectedCategoryIds

        val actionType = when {
            isAddingToLibrary || (initialCategoryIds.isNotEmpty() && addedIds.isNotEmpty() && sameIds.size == initialCategoryIds.size) -> CategoryActionType.Add
            removedIds.isNotEmpty() && addedIds.isEmpty() -> CategoryActionType.Remove
            addedIds.isEmpty() && sameIds.size == initialCategoryIds.size -> CategoryActionType.Keep
            else -> CategoryActionType.Move
        }

        val targetName = when {
            sameIds.size == 1 && actionType == CategoryActionType.Keep -> idToNameMap[sameIds.first()]
            addedIds.size == 1 -> idToNameMap[addedIds.first()]
            else -> null
        }

        val count = when (actionType) {
            CategoryActionType.Add -> addedIds.size
            CategoryActionType.Remove -> removedIds.size
            else -> selectedCategoryIds.size
        }

        return DiffResult(actionType, targetName, count)
    }
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Stateless `AddEditCategoryDialog`

```kotlin
@Composable
fun AddEditCategoryDialog(
    themeColorState: ThemeColorState = defaultThemeColorState(),
    title: String,
    text: String,
    errorText: String? = null,
    canConfirm: Boolean = false,
    onTextChanged: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
)
```
- Does not receive `currentCategories: List<CategoryItem>`.
- Does not evaluate boolean validation expressions internally.
- Supports `@Preview` for default, error, and editing states.

### 4.2 Streamlining `EditCategorySheet`
- Remove lines 176–228 (`calculateText(...)`).
- Pass `confirmButtonText: String` directly into `EditCategorySheet`.
- Emit `onCategoryToggled(categoryId: Int, isChecked: Boolean)` on checkbox toggle.

---

## 5. Technical Footprint & Integration

1. **[`AddEditCategoryDialog.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/dialog/AddEditCategoryDialog.kt)**: Hoist state to the caller and remove `currentCategories`.
2. **[`EditCategorySheet.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/sheets/EditCategorySheet.kt)**: Remove `calculateText` and `acceptText` mutable state.
3. **[`AddEditCategoriesScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AddEditCategoriesScreen.kt)**: Replace `editCategoryName: String` with `selectedCategoryId: Int?` as dialog trigger state.
4. **New Unit Tests**: Add unit tests for `ValidateCategoryNameUseCase` and `CalculateCategoryDiffUseCase`.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 1 (Architectural Foundations & Isolated Wins) — Step 2**  
> **Prerequisites:** None.  
> **Unlocks:** Step 6 ([`decouple_library_screen_job_dispatching_proposal.md`](decouple_library_screen_job_dispatching_proposal.md)).  
>
> Extracting pure domain UseCases (`ValidateCategoryNameUseCase`, `CalculateCategoryDiffUseCase`) and making category dialogs and sheets stateless defines clean category contracts. Both Category Settings and the Library Screen can reuse these contracts.

- [x] **Step 1**: Implement `ValidateCategoryNameUseCase` and unit tests.
- [x] **Step 2**: Implement `CalculateCategoryDiffUseCase` and unit tests.
- [x] **Step 3**: Refactor `AddEditCategoryDialog` to be stateless and add `@Preview`.
- [x] **Step 4**: Remove `calculateText` from `EditCategorySheet.kt` and hoist button string to ViewModel.
- [x] **Step 5**: Update `AddEditCategoriesScreen.kt` to identify categories by ID.
- [x] **Step 6**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
