# Technical Proposal: Decoupling LibraryScreen from Background Jobs, Database Entity Mapping & Share Logic

**Status:** Implemented / Landed  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 2 (Screen Jobs & Workflow Decoupling) — Step 6 (Priority: High / Screen Architecture)  
**Prerequisites:** Step 2 ([`decouple_category_management_dialog_and_sheet_proposal.md`](decouple_category_management_dialog_and_sheet_proposal.md)), Step 5 ([`decouple_settings_screens_jobs_and_io_proposal.md`](decouple_settings_screens_jobs_and_io_proposal.md))  
**Downstream Dependents:** None  
**Implementation State:** 🟢 Implemented (`UpdateLibraryUseCase` extracted, `LibraryViewModel` exposes `refreshCategory(categoryId)` & `LibraryScreenEvent.ShareManga`, and `LibraryScreen` collects events & state lifecycle-safely)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`LibraryScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/LibraryScreen.kt#L95-L168), UI composables start background jobs, map domain objects to legacy database entities, and read ViewModel state in callbacks:
> - **Lines 95–99 (`updateLibrary`)**: Starts WorkManager jobs directly in Compose:
>   ```kotlin
>   if (!LibraryUpdateJob.isRunning(context)) {
>       LibraryUpdateJob.startNow(context)
>   }
>   ```
> - **Lines 104–115 (`shareManga`)**: Queries ViewModel synchronously (`libraryViewModel.getSelectedMangaUrls()`), builds an Android `Intent(Intent.ACTION_SEND)`, and starts the chooser inside the callback.
> - **Lines 152–168 (`categoryRefreshClick`)**:
>   1. Calls `LibraryUpdateJob.startNow(context, ...)` directly.
>   2. Maps the domain model to a legacy database model: `categoryItem.toDbCategory()`.
>   3. Reads `libraryViewModel.libraryScreenState.value.items` inside the callback to filter items and map them with `it.toLibraryManga()`.
>
> **What This Proposal Solves:**
> Remove all `LibraryUpdateJob` calls, legacy database mappings (`toDbCategory()`, `toLibraryManga()`), and direct state-value reads from `LibraryScreen.kt`. Emit plain events (`onUpdateLibrary`, `onRefreshCategory(id)`) from the Composable. Let the ViewModel and UseCase manage scheduling and conversion.

---

## 1. Executive Summary & Vision

Jetpack Compose screens must never schedule background workers, use Android `Context` to start WorkManager tasks, or run domain-to-database conversions. Reading `libraryViewModel.libraryScreenState.value` in a lambda breaks reactive patterns. It also risks race conditions during concurrent state updates.

### The Objective
Decouple [`LibraryScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/LibraryScreen.kt):
1. Extract `UpdateLibraryUseCase` to wrap `LibraryUpdateJob` calls.
2. Hoist category refresh logic into `LibraryViewModel.refreshCategory(categoryId: Int)`.
3. Remove `categoryItem.toDbCategory()` and `libraryItem.toLibraryManga()` from presentation code.
4. Handle share intent creation through ViewModel one-off events.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Coupled Execution
        UI1["LibraryScreen Composable"] -->|toDbCategory()| DB1["Legacy DBCategory"]
        UI1 -->|toLibraryManga()| DB2["Legacy DBLibraryManga"]
        UI1 -->|Direct Call| LUJ1["LibraryUpdateJob.startNow(context)"]
        UI1 -->|Direct Query| ST["libraryViewModel.libraryScreenState.value"]
    end

    subgraph Proposed Decoupled Flow
        UI2["Stateless LibraryScreen"] -->|onRefreshCategory(categoryId)| VM["LibraryViewModel"]
        VM --> UC["UpdateLibraryUseCase"]
        UC --> LUJ2["LibraryUpdateJob (via Android Job Scheduler / WorkManager)"]
        VM -->> UI2["Emits Updated LibraryScreenState via StateFlow"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Domain `UpdateLibraryUseCase`

```kotlin
class UpdateLibraryUseCase(
    private val context: Context,
    private val categoryRepository: CategoryRepository,
    private val mangaRepository: MangaRepository,
) {
    operator fun invoke(categoryId: Int? = null) {
        if (categoryId == null) {
            if (!LibraryUpdateJob.isRunning(context)) {
                LibraryUpdateJob.startNow(context)
            }
            return
        }

        val category = categoryRepository.getCategory(categoryId) ?: return
        val dbCategory = category.toDbCategory()

        if (category.isDynamic) {
            val mangaToUpdate = mangaRepository.getMangaForCategory(categoryId).map { it.toLibraryManga() }
            LibraryUpdateJob.startNow(context, dbCategory, mangaToUpdate)
        } else {
            LibraryUpdateJob.startNow(context, dbCategory)
        }
    }
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Cleaning up `LibraryScreenActions` in `LibraryScreen.kt`

```kotlin
// Before:
categoryRefreshClick = { categoryItem ->
    LibraryUpdateJob.startNow(
        context = context,
        categoryItem.toDbCategory(),
        mangaToUse = if (categoryItem.isDynamic) {
            libraryViewModel.libraryScreenState.value.items...map { it.toLibraryManga() }
        } else null
    )
}

// After:
categoryRefreshClick = { categoryItem ->
    libraryViewModel.refreshCategory(categoryItem.id)
}
```

```kotlin
// Before:
updateLibrary = {
    if (!LibraryUpdateJob.isRunning(context)) {
        LibraryUpdateJob.startNow(context)
    }
}

// After:
updateLibrary = libraryViewModel::updateLibrary
```

```kotlin
// Before:
shareManga = {
    val urls = libraryViewModel.getSelectedMangaUrls()
    val intent = Intent(Intent.ACTION_SEND)...
    context.startActivity(...)
}

// After:
shareManga = libraryViewModel::shareSelectedManga
```

The host Activity or Screen container collects the share intent from an event stream.

---

## 5. Technical Footprint & Integration

1. **[`LibraryScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/LibraryScreen.kt)**: Remove `LibraryUpdateJob`, `toDbCategory`, and `toLibraryManga` imports.
2. **[`LibraryViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/library/LibraryViewModel.kt)**: Add `refreshCategory(categoryId: Int)` and `updateLibrary()`.
3. **Domain Layer**: Add `UpdateLibraryUseCase` with dependency injection bindings.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 2 (Screen Jobs & Workflow Decoupling) — Step 6**  
> **Prerequisites:** Step 2 ([`decouple_category_management_dialog_and_sheet_proposal.md`](decouple_category_management_dialog_and_sheet_proposal.md)) for category models. Step 5 ([`decouple_settings_screens_jobs_and_io_proposal.md`](decouple_settings_screens_jobs_and_io_proposal.md)) for background job patterns.  
> **Unlocks:** None (Completes Library screen updates).  
>
> Decoupling `LibraryScreen` removes `LibraryUpdateJob` calls, database entity mappings (`toDbCategory`, `toLibraryManga`), and intent creation from UI composables. It uses `UpdateLibraryUseCase` and ViewModel action streams.

- [x] **Step 1**: Implement `UpdateLibraryUseCase` and add unit tests.
- [x] **Step 2**: Add `refreshCategory(categoryId)` and `updateLibrary()` to `LibraryViewModel`.
- [x] **Step 3**: Move share intent creation into the `LibraryViewModel` event pipeline.
- [x] **Step 4**: Remove database mappings and `LibraryUpdateJob` calls from `LibraryScreen.kt`.
- [x] **Step 5**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
