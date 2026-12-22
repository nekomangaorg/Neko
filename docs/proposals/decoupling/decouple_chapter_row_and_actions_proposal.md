# Technical Proposal: Decoupling ChapterRow & Chapter Actions from Domain Logic and Database Entities

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 13 (Priority: Critical / High-Frequency UI & Domain Action)  
**Prerequisites:** Step 8 ([`decouple_download_screen_and_chapter_row_proposal.md`](decouple_download_screen_and_chapter_row_proposal.md)) recommended  
**Downstream Dependents:** Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md))  
**Implementation State:** 🟢 Implemented (`OpenChapterUseCase`, `ChapterRowUiModel`, `ChapterUiAction`, `MangaUiEvent`, and stateless `ChapterRow`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`MangaScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt#L298-L364), Composable callback lambdas run domain rules and entity conversions:
> - **Lines 298–310 (`chapterActions.download`)**: Checks `MdConstants.UnsupportedOfficialGroupList.contains(chapter.scanlator)` and shows hardcoded toasts.
> - **Lines 314–351 (`openNext` and `open`)**:
>   1. Convert domain chapter to legacy database model: `simpleChapter.toDbChapter()`.
>   2. Query domain manga: `mangaViewModel.getManga()`.
>   3. Check scanlator blacklists: `MdConstants.UnsupportedOfficialGroupList.contains(...)`.
>   4. Check download status via domain service: `chapter.isAvailable(mangaViewModel.downloadManager, manga)`.
>   5. Launch `ReaderActivity.newIntent(context, manga, chapter)` inside the Composable lambda with hardcoded toast strings.
> - In [`ChapterRow.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/ChapterRow.kt#L172-L255), each list row:
>   - Builds dropdown menus dynamically inside `remember` blocks.
>   - Runs date formatting (`ChapterUtil.relativeDate`), plural resolution (`R.plurals.pages_left`), and domain checks (`isMergedChapter()`, `isLocalSource()`) on the UI thread during rendering.
>
> **What This Proposal Solves:**
> Decouple chapter opening, downloading, and row rendering. Move scanlator checks, availability checks, and Reader intent preparation into `OpenChapterUseCase`. Make `ChapterRow` a stateless component that reads an immutable `ChapterRowUiModel`.

---

## 1. Executive Summary & Vision

The chapter list item renders frequently in a manga reader app. Running `toDbChapter()`, checking `DownloadManager` availability, and formatting plurals on every scroll lowers frame rates. It also spreads domain rules across Compose callbacks.

### The Objective
Decouple [`ChapterRow.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/ChapterRow.kt) and [`MangaScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt):
1. Move chapter availability and scanlator checks from Compose into `OpenChapterUseCase`.
2. Remove legacy database conversions (`toDbChapter()`) from presentation layers.
3. Define an immutable `ChapterRowUiModel` with pre-formatted strings, badges, and action states.
4. Route all chapter interactions through one sealed `ChapterUiAction` callback.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph Current Coupled Flow
        Row1["ChapterRow (passes ChapterItem)"] --> Screen1["MangaScreen Composable"]
        Screen1 -->|toDbChapter()| DB["Legacy DB Models"]
        Screen1 -->|isAvailable(DownloadManager)| DM["DownloadManager Check in UI"]
        Screen1 -->|Checks Unsupported Groups| UG["Hardcoded Toasts in Compose"]
        Screen1 -->|ReaderActivity.newIntent| RA1["Direct Activity Launch"]
    end

    subgraph Proposed Clean Architecture
        Row2["Stateless ChapterRow"] -->|ChapterUiAction.Open(chapterId)| VM["MangaViewModel"]
        VM --> UC["OpenChapterUseCase"]
        UC -->|Validates Group & Availability| Rules{"Valid & Available?"}
        Rules -->|No| Err["Emit UiText Snackbar/Toast Event"]
        Rules -->|Yes| Intent["Emit LaunchReaderEvent(intentPayload)"]
        Intent --> Screen2["MangaScreen Activity Observer"]
        Screen2 --> RA2["ReaderActivity Launch"]
    end
```

---

## 3. Proposed Domain & UI Models

### 3.1 Immutable `ChapterRowUiModel`

```kotlin
@Immutable
data class ChapterRowUiModel(
    val id: Long,
    val name: String,
    val chapterNumber: Double,
    val formattedSubtitle: String,
    val pagesLeftText: String?,
    val isRead: Boolean,
    val isBookmarked: Boolean,
    val isDownloaded: Boolean,
    val isUnsupportedGroup: Boolean,
    val isUnavailable: Boolean,
    val downloadProgress: Float = 0f,
    val downloadState: ChapterDownloadState = ChapterDownloadState.None,
)

enum class ChapterDownloadState {
    None,
    Queued,
    Downloading,
    Downloaded,
    Error,
}
```

### 3.2 Sealed UI Actions

```kotlin
sealed interface ChapterUiAction {
    data class Open(val chapterId: Long) : ChapterUiAction
    data class Bookmark(val chapterId: Long, val bookmarked: Boolean) : ChapterUiAction
    data class MarkRead(val chapterId: Long, val read: Boolean) : ChapterUiAction
    data class Download(val chapterId: Long, val action: MangaConstants.DownloadAction) : ChapterUiAction
    data class OpenInBrowser(val chapterId: Long) : ChapterUiAction
    data class OpenComment(val chapterId: Long) : ChapterUiAction
    data class BlockScanlator(val type: MangaConstants.BlockType, val scanlator: String) : ChapterUiAction
    data class MarkPrevious(val chapterId: Long, val read: Boolean) : ChapterUiAction
}
```

### 3.3 Extracted `OpenChapterUseCase`

```kotlin
class OpenChapterUseCase(
    private val mangaRepository: MangaRepository,
    private val chapterRepository: ChapterRepository,
    private val downloadManager: DownloadManager,
) {
    sealed interface OpenResult {
        data class Success(val manga: Manga, val chapter: Chapter) : OpenResult
        data class UnsupportedScanlator(val scanlator: String) : OpenResult
        object ChapterUnavailable : OpenResult
    }

    suspend operator fun invoke(mangaId: Long, chapterId: Long): OpenResult = withContext(Dispatchers.Default) {
        val manga = mangaRepository.getManga(mangaId) ?: return@withContext OpenResult.ChapterUnavailable
        val chapter = chapterRepository.getChapter(chapterId) ?: return@withContext OpenResult.ChapterUnavailable
        
        if (chapter.scanlator != null && MdConstants.UnsupportedOfficialGroupList.contains(chapter.scanlator)) {
            return@withContext OpenResult.UnsupportedScanlator(chapter.scanlator)
        }
        
        if (!chapter.isAvailable(downloadManager, manga)) {
            return@withContext OpenResult.ChapterUnavailable
        }
        
        OpenResult.Success(manga, chapter)
    }
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Stateless `ChapterRow`

```kotlin
@Composable
fun ChapterRow(
    model: ChapterRowUiModel,
    themeColor: ThemeColorState,
    shouldHideChapterTitles: Boolean,
    onAction: (ChapterUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Pure rendering without ChapterUtil.relativeDate or plural calculations
}
```

### 4.2 Streamlined `MangaScreen.kt`

Remove complex checks and DB mappings from `MangaScreen.kt`:
```kotlin
chapterActions = ChapterActions(
    open = { chapter -> mangaViewModel.openChapter(chapter.id) },
    openNext = { mangaViewModel.openNextUnreadChapter() },
    download = { chapters, action -> mangaViewModel.downloadChapters(chapters.map { it.id }, action) },
    ...
)
```

The screen observer handles one navigation event:
```kotlin
when (event) {
    is MangaUiEvent.OpenReader -> {
        context.startActivity(ReaderActivity.newIntent(context, event.manga, event.chapter))
    }
    is MangaUiEvent.ShowNotice -> {
        context.toast(event.message.asString(context))
    }
}
```

---

## 5. Technical Footprint & Integration

1. **[`ChapterRow.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/ChapterRow.kt)**: Replace 8 lambda callbacks with one `(ChapterUiAction) -> Unit` callback. Accept `ChapterRowUiModel`.
2. **[`MangaScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt)**: Remove lines 298–364. Route chapter opening and downloads to `MangaViewModel`.
3. **[`MangaViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaViewModel.kt)**: Inject `OpenChapterUseCase` and emit `OpenReader` events.
4. **New UseCase**: Add `OpenChapterUseCaseTest` to test all availability and official group branches.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 13**  
> **Prerequisites:** Step 8 ([`decouple_download_screen_and_chapter_row_proposal.md`](decouple_download_screen_and_chapter_row_proposal.md)) recommended for shared download state representation.  
> **Unlocks:** Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md)) — directly forms the interface contract for `MangaChapterController`.  
>
> Decoupling `ChapterRow` into `ChapterRowUiModel` and `ChapterUiAction`, and extracting `OpenChapterUseCase`, defines the contract for `MangaChapterController`.

- [x] **Step 1**: Implement `OpenChapterUseCase` and add unit tests for supported and unsupported scanlators.
- [x] **Step 2**: Create `ChapterRowUiModel` and `ChapterUiAction`.
- [x] **Step 3**: Move relative date, status text, and plural resolution to a background mapper in `MangaViewModel`.
- [x] **Step 4**: Refactor `ChapterRow.kt` to be stateless and add `@Preview`.
- [x] **Step 5**: Update `MangaScreen.kt` to delegate chapter opening to `MangaViewModel`.
- [x] **Step 6**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
