# Technical Proposal: Decoupling DownloadScreen and DownloadChapterRow from Domain Grouping & Legacy Download States

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x UI Decoupling  
**Execution Order:** Phase 2 (Screen Jobs & Workflow Decoupling) — Step 8 (Priority: Medium / UI Row Decoupling)  
**Prerequisites:** None  
**Downstream Dependents:** Step 13 ([`decouple_chapter_row_and_actions_proposal.md`](decouple_chapter_row_and_actions_proposal.md))  
**Implementation State:** 🟢 Implemented (Scanlator grouping hoisted out of `DownloadScreen`, `DownloadScreenUiModel` and `DownloadRowUiModel` with `DownloadDisplayState` decouple rows from `Download.State`, dropdown items memoized, and Compose `@Preview`s added)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`DownloadScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt#L48-L65) and [`DownloadChapterRow.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadChapterRow.kt#L100-L180):
> - **In-Composable Grouping & Scanlator Parsing**:
>   ```kotlin
>   // DownloadScreen.kt: Lines 57–63
>   val downloadGroup =
>       remember(downloads) {
>           downloads.groupBy {
>               MergeType.getMergeTypeFromName(it.chapterItem.chapter.scanlator)?.scanlatorName
>                   ?: MdConstants.name
>           }
>       }
>   ```
>   The UI layer runs domain grouping rules and scanlator string extraction inside the Composable using `remember(downloads)`.
> - **Legacy State Inspection in Row**:
>   ```kotlin
>   // DownloadChapterRow.kt: Line 127
>   when (download.chapterItem.downloadState == Download.State.QUEUE) {
>       true -> LinearWavyProgressIndicator(...)
>       false -> { val animatedProgress by animateFloatAsState(...) ... }
>   }
>   ```
>   The row checks `Download.State.QUEUE` from `eu.kanade.tachiyomi.data.download.model.Download` to choose the progress indicator animation.
> - **Allocation of Dropdown Menus on Recomposition**:
>   In [`DownloadChapterRow.kt:L185-L250`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadChapterRow.kt#L185-L250), `getDropDownItems(...)` allocates a multi-level list of `SimpleDropDownItem.Parent` and `SimpleDropDownItem.Action` objects with nested closures on every recomposition.
>
> **What This Proposal Solves:**
> Move scanlator grouping into `DownloadViewModel` or a domain interactor. Map items into an immutable `DownloadScreenUiModel`. Replace `Download.State` checks with `DownloadDisplayState`. Avoid repeated menu allocations.

---

## 1. Executive Summary & Vision

Jetpack Compose screens must handle only visual rendering and layout. Grouping collections, parsing scanlators with `MergeType`, and reading download engine states couples UI code to the data layer. It also increases recomposition overhead.

### The Objective
Decouple [`DownloadScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt) and [`DownloadChapterRow.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadChapterRow.kt):
1. Hoist `groupBy` logic to `DownloadViewModel` and emit pre-grouped section models.
2. Define an immutable `DownloadRowUiModel` with pre-computed progress, formatted titles, and display states.
3. Decouple the progress indicator from `Download.State` with `DownloadDisplayState` (`Queued`, `Downloading(progress)`, `Error`).
4. Add standalone `@Preview`s for download rows and grouped sections without database models.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Coupled Flow
        RawDownloads["List<DownloadItem>"] --> Screen["DownloadScreen Composable"]
        Screen -->|remember(downloads)| Grouping["downloads.groupBy { MergeType.getMergeTypeFromName(...) }"]
        Grouping --> Row["DownloadChapterRow Composable"]
        Row -->|Inspects| LegacyEnum["Download.State.QUEUE"]
        Row -->|Allocates| InlineMenu["getDropDownItems() allocation on recompose"]
    end

    subgraph Proposed Decoupled Flow
        RawDownloads2["DownloadManager & Repositories"] --> VM["DownloadViewModel"]
        VM -->|Groups & Formats| UiModel["DownloadScreenUiModel (Pre-grouped Sections)"]
        UiModel --> Screen2["Stateless DownloadScreen"]
        Screen2 --> Row2["Stateless DownloadChapterRow"]
        Row2 -->|Renders| CleanState["DownloadRowUiModel with DownloadDisplayState"]
        Row2 -->|Emits| Actions["DownloadRowAction (MoveTop, MoveBottom, Cancel)"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Immutable Download UI State Models

```kotlin
@Immutable
data class DownloadScreenUiModel(
    val sections: List<DownloadSectionUiModel> = emptyList(),
    val isDownloaderRunning: Boolean = false,
    val totalDownloadsCount: Int = 0,
)

@Immutable
data class DownloadSectionUiModel(
    val sourceName: String,
    val items: List<DownloadRowUiModel>,
)

@Immutable
data class DownloadRowUiModel(
    val downloadId: Long,
    val mangaTitle: String,
    val chapterName: String,
    val displayState: DownloadDisplayState,
    val isFirst: Boolean,
    val isLast: Boolean,
)

@Immutable
sealed interface DownloadDisplayState {
    data object Queued : DownloadDisplayState
    data class Downloading(val progress: Float) : DownloadDisplayState
    data object Paused : DownloadDisplayState
    data class Error(val message: String?) : DownloadDisplayState
}
```

### 3.2 Sealed Actions

```kotlin
sealed interface DownloadRowAction {
    data class MoveDownload(val downloadId: Long, val direction: MoveDownloadDirection) : DownloadRowAction
    data class MoveSeries(val downloadId: Long, val direction: MoveDownloadDirection) : DownloadRowAction
    data class CancelSeries(val downloadId: Long) : DownloadRowAction
    data class DeleteDownload(val downloadId: Long) : DownloadRowAction
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Pure Stateless DownloadScreen

```kotlin
@Composable
fun DownloadScreen(
    uiModel: DownloadScreenUiModel,
    contentPadding: PaddingValues,
    onRowAction: (DownloadRowAction) -> Unit,
    onClearSource: (sourceName: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberLazyListState()

    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(horizontal = Size.small),
        state = scrollState,
        contentPadding = contentPadding,
    ) {
        uiModel.sections.forEach { section ->
            item(key = section.sourceName) {
                DownloadSourceHeader(
                    sourceName = section.sourceName,
                    itemCount = section.items.size,
                    onClear = { onClearSource(section.sourceName) },
                )
            }
            items(section.items, key = { it.downloadId }) { rowModel ->
                DownloadChapterRow(
                    model = rowModel,
                    onAction = onRowAction,
                )
            }
        }
    }
}
```

### 4.2 Streamlined DownloadChapterRow

```kotlin
@Composable
fun DownloadChapterRow(
    model: DownloadRowUiModel,
    onAction: (DownloadRowAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Pure rendering based on model.displayState without querying Download.State.QUEUE
    val progress = when (val state = model.displayState) {
        is DownloadDisplayState.Queued -> 0f
        is DownloadDisplayState.Downloading -> state.progress
        else -> 0f
    }
    // ...
}
```

---

## 5. Technical Footprint & Integration

1. **[`DownloadScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt)**:
   - Remove lines 57–63 (`remember(downloads) { downloads.groupBy { ... } }`).
   - Accept `DownloadScreenUiModel` instead of `List<DownloadItem>`.
2. **[`DownloadChapterRow.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/download/DownloadChapterRow.kt)**:
   - Remove `import eu.kanade.tachiyomi.data.download.model.Download`.
   - Replace `download: DownloadItem` with `DownloadRowUiModel`.
   - Hoist or memoize dropdown actions.
3. **[`FeedViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/feed/FeedViewModel.kt)** (or `DownloadViewModel`):
   - Group items in `StateFlow` by combining downloads and scanlator data.
4. **New Previews**: Add `@Preview`s for `DownloadChapterRow` in Queued, Downloading, and Error states.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 2 (Screen Jobs & Workflow Decoupling) — Step 8**  
> **Prerequisites:** None.  
> **Unlocks:** Step 13 ([`decouple_chapter_row_and_actions_proposal.md`](decouple_chapter_row_and_actions_proposal.md)).  
>
> Decoupling `DownloadScreen` and `DownloadChapterRow` moves scanlator grouping to the ViewModel layer. It isolates composables from `Download.State` and defines clean UI models for `ChapterRow` decoupling.

- [x] **Step 1**: Define `DownloadScreenUiModel`, `DownloadRowUiModel`, and `DownloadDisplayState`.
- [x] **Step 2**: Implement mapping and grouping logic in the ViewModel layer.
- [x] **Step 3**: Refactor `DownloadScreen.kt` to read the pre-grouped UI model.
- [x] **Step 4**: Refactor `DownloadChapterRow.kt` to read `DownloadRowUiModel` and remove the `Download.State` import.
- [x] **Step 5**: Add `@Preview`s for download rows in each state.
- [x] **Step 6**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
