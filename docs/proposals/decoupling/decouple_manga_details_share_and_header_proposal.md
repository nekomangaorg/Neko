# Technical Proposal: Decoupling Manga Details Screen from Network Request Building & Share Intent Assembly

**Status:** Implemented  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Compose & Domain Decoupling  
**Execution Order:** Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 14 (Priority: Medium-High / Screen Header & Intent Coordination)  
**Prerequisites:** Step 11 ([`decouple_tracking_sheet_domain_logic_proposal.md`](decouple_tracking_sheet_domain_logic_proposal.md)), Step 12 ([`decouple_merge_sheet_domain_logic_proposal.md`](decouple_merge_sheet_domain_logic_proposal.md))  
**Downstream Dependents:** Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md))  
**Implementation State:** 🟢 Implemented (`PrepareMangaSharePayloadUseCase`, `HeaderActionButtonUiModel`, `HeaderActionButtonMapper`, stateless `ButtonBlock`, and `MangaShareEvent` channel landed)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> In [`MangaScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt), several callbacks run domain logic, build network requests, and do Android file I/O inside Composable coroutine scopes:
> - **Lines 216–253 (`onShareClick`)**:
>   1. Gets the local cache directory via `context.sharedCacheDir()`.
>   2. Saves the cover image asynchronously via `mangaViewModel.shareCover(...)`.
>   3. Calls the MangaDex network request builder inside Compose:
>      `mangaViewModel.sourceManager.mangaDex.mangaDetailsRequest(manga).url.toString()`
>   4. Formats the slug: `url = "$url/" + manga.getSlug()`.
>   5. Builds `Intent.ACTION_SEND` and `ClipData` with custom flags. Then it starts `Intent.createChooser`.
> - **Lines 256–282 (`coverActions.share`)**: Repeats cache lookup, file creation, `ClipData` setup, and intent launching.
> - **Line 215 (`onSimilarClick`)**: Reads the domain entity directly from ViewModel state:
>   `onNavigate(Screens.Similar(mangaViewModel.getManga().uuid()))`.
> - In [`ButtonBlock.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/manga/ButtonBlock.kt#L140-L200), UI logic maps `trackServiceCount` and `mergedCount` to icon assets and string resources inside `remember` blocks.
>
> **What This Proposal Solves:**
> Move URL generation, disk caching, and share payload setup into domain UseCases and ViewModel event channels. Composables receive ready UI models and emit plain UI events. They do not use `SourceManager`, `sharedCacheDir`, or slug utilities.

---

## 1. Executive Summary & Vision

Jetpack Compose UI components must not build network requests, query source managers, or manage cache directories. Doing this couples the UI layer to MangaDex API schemas and filesystem details. It also prevents UI unit tests and leaks Android context references across coroutines.

### The Objective
Decouple [`MangaScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt) and [`ButtonBlock.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/manga/ButtonBlock.kt):
1. Extract `PrepareMangaSharePayloadUseCase` to build share URLs and cached cover URIs.
2. Emit one-off UI events (for example, `MangaUiEvent.ShareIntent(intent)`) from `MangaViewModel`.
3. Move the manga UUID into `MangaScreenMangaState` so Compose does not call `mangaViewModel.getManga().uuid()`.
4. Make [`ButtonBlock.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/manga/ButtonBlock.kt) a stateless renderer that accepts `List<HeaderActionButtonUiModel>`.

---

## 2. Architectural Design

```mermaid
sequenceDiagram
    participant UI as MangaScreen Composable
    participant VM as MangaViewModel
    participant UC as PrepareMangaSharePayloadUseCase
    participant SM as SourceManager / MangaDex

    Note over UI,SM: Current Coupled Flow
    UI->>SM: sourceManager.mangaDex.mangaDetailsRequest(manga)
    UI->>UI: Format slug & assemble Intent in Composable scope

    Note over UI,SM: Proposed Decoupled Flow
    UI->>VM: onShareClicked()
    VM->>UC: invoke(mangaId, artwork)
    UC->>SM: Generate Canonical Web URL
    UC-->>VM: MangaSharePayload(url, title, coverUri)
    VM-->>UI: emit One-off Event: LaunchShareSheet(intent)
    UI->>UI: startActivity(chooser)
```

---

## 3. Proposed Domain & UI Models

### 3.1 Share Payload Domain Model

```kotlin
data class MangaSharePayload(
    val title: String,
    val canonicalUrl: String,
    val coverUri: Uri?,
)
```

### 3.2 Extracted UseCase

```kotlin
class PrepareMangaSharePayloadUseCase(
    private val mangaRepository: MangaRepository,
    private val sourceManager: SourceManager,
    private val coverCache: CoverCache,
) {
    suspend operator fun invoke(mangaId: Long, artwork: Artwork?): Result<MangaSharePayload> = withContext(Dispatchers.IO) {
        val manga = mangaRepository.getManga(mangaId) ?: return@withContext Result.failure(IllegalArgumentException("Manga not found"))
        val baseUrl = sourceManager.mangaDex.mangaDetailsRequest(manga).url.toString()
        val canonicalUrl = "$baseUrl/${manga.getSlug()}"
        val coverUri = artwork?.let { coverCache.getShareableCoverUri(it) }
        
        Result.success(
            MangaSharePayload(
                title = manga.title,
                canonicalUrl = canonicalUrl,
                coverUri = coverUri,
            )
        )
    }
}
```

### 3.3 Header Action Button UI Model

```kotlin
@Immutable
data class HeaderActionButtonUiModel(
    val id: HeaderActionId,
    val icon: ImageVector,
    val label: UiText,
    val isChecked: Boolean = false,
    val isEnabled: Boolean = true,
)

enum class HeaderActionId {
    Favorite,
    Tracking,
    Artwork,
    Similar,
    Merge,
    Links,
    Share,
    Categories,
}
```

---

## 4. UI / Compose Layer Refactoring

### 4.1 Simplifying `MangaScreen.kt`

Remove all network and cache logic from `MangaScreenWrapper`:

```kotlin
// Before: 40+ lines of cacheDir, shareCover, network requests, and Intent builders
onShareClick = {
    scope.launch {
        val dir = context.sharedCacheDir() ?: ...
        val cover = mangaViewModel.shareCover(...)
        var url = mangaViewModel.sourceManager.mangaDex.mangaDetailsRequest(manga)...
    }
}

// After: Clean, single-line delegation
onShareClick = mangaViewModel::shareManga,
onSimilarClick = { onNavigate(Screens.Similar(screenState.manga.uuid)) }
```

The screen listens for a shared UI event with `ObserveAsEvents`:
```kotlin
ObserveAsEvents(flow = mangaViewModel.eventFlow) { event ->
    when (event) {
        is MangaUiEvent.LaunchShareSheet -> {
            context.startActivity(Intent.createChooser(event.intent, context.getString(R.string.share)))
        }
    }
}
```

### 4.2 Simplifying `ButtonBlock.kt`

[`ButtonBlock`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/manga/ButtonBlock.kt) removes tracking count and merge count checks. It accepts:
```kotlin
@Composable
fun ButtonBlock(
    actions: List<HeaderActionButtonUiModel>,
    themeColorState: ThemeColorState,
    hideButtonText: Boolean,
    onActionClick: (HeaderActionId) -> Unit,
)
```

---

## 5. Technical Footprint & Integration

1. **[`MangaScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt)**: Remove lines 216–286. Replace them with ViewModel event triggers.
2. **[`ButtonBlock.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/manga/ButtonBlock.kt)**: Remove tracking and merge counting. Accept `List<HeaderActionButtonUiModel>`.
3. **[`MangaConstants.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaConstants.kt)**: Add `uuid: String` to `MangaScreenMangaState` and `headerActions: List<HeaderActionButtonUiModel>`.
4. **[`MangaViewModel.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaViewModel.kt)**: Inject `PrepareMangaSharePayloadUseCase` and expose `shareManga()` and `shareCover()`.

---

## 6. Implementation Plan & Milestones

### Prerequisites & Sequential Placement
> [!IMPORTANT]
> **Execution Placement:** **Phase 3 (Manga Subdomain Components & Modal Sheets Decoupling) — Step 14**  
> **Prerequisites:** Step 11 ([`decouple_tracking_sheet_domain_logic_proposal.md`](decouple_tracking_sheet_domain_logic_proposal.md)) and Step 12 ([`decouple_merge_sheet_domain_logic_proposal.md`](decouple_merge_sheet_domain_logic_proposal.md)) for header tracking and merge count indicators.  
> **Unlocks:** Step 15 ([`decouple_manga_viewmodel_god_class_proposal.md`](decouple_manga_viewmodel_god_class_proposal.md)).  
>
> Decoupling `ButtonBlock` and extracting `PrepareMangaSharePayloadUseCase` creates stateless header actions and intent delegation. This prepares screen coordination logic before `MangaViewModel` decomposition.

- [x] **Step 1**: Implement and unit-test `PrepareMangaSharePayloadUseCase`.
- [x] **Step 2**: Add `uuid` and `headerActions` to `MangaConstants.MangaDetailScreenState`.
- [x] **Step 3**: Update `MangaViewModel` to emit `LaunchShareSheet` UI events.
- [x] **Step 4**: Refactor `ButtonBlock.kt` to be stateless and support `@Preview`.
- [x] **Step 5**: Clean up `MangaScreen.kt` share and navigation lambdas.
- [x] **Step 6**: Run `./gradlew ktfmtFormat` and `./gradlew testDebugUnitTest`.
