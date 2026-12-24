# Architecture & Technical Proposals

This directory contains technical proposals, architecture specs, and migration plans for Neko.

Proposals are grouped by subsystem and scope:

- [🧩 Subsystem & UI Decoupling (`decoupling/`)](#subsystem--ui-decoupling-decoupling)
- [✨ Features & Enhancements (`features/`)](#features--enhancements-features)
- [🔄 Migrations (`migrations/`)](#migrations-migrations)

---

## 🧩 Subsystem & UI Decoupling (`decoupling/`)

These proposals split God classes, move business logic out of Compose UI, fix layer inversion, and remove service locator calls.

### Subsystem Decoupling Dependency & Execution Graph

```mermaid
flowchart TD
    subgraph P1["Phase 1: Foundations & Isolated Wins"]
        S1["Step 1: Decouple Presentation Repositories"]
        S2["Step 2: Category Dialog & Sheet"]
        S3["Step 3: Statistics Aggregation"]
        S4["Step 4: Onboarding Steps"]
    end

    subgraph P2["Phase 2: Screen Jobs & Workflow Decoupling"]
        S5["Step 5: Settings Jobs & Disk I/O"]
        S6["Step 6: Library Job Dispatching"]
        S6b["Step 6b: Library Update Logging & Notifications"]
        S7["Step 7: Feed Jobs & Actions"]
        S8["Step 8: Download Screen & Row"]
        S9["Step 9: Browse & Display Screen"]
    end

    subgraph P3["Phase 3: Manga Subdomain Components"]
        S10["Step 10: ArtworkSheet State"]
        S11["Step 11: TrackingSheet Logic"]
        S12["Step 12: MergeSheet Domain Logic"]
        S13["Step 13: ChapterRow & Actions"]
        S14["Step 14: Manga Details Share & Header"]
    end

    subgraph P4["Phase 4: Capstone Architecture"]
        S15["Step 15: Deconstruct MangaViewModel God Class"]
    end

    subgraph P5["Phase 5: Layer Boundary Cleanup & Residual UI Decoupling"]
        S16["Step 16: Decouple Remaining Presentation Repositories"]
        S17["Step 17: Eliminate Data & Domain Layer Inversions"]
        S18["Step 18: Remove Residual UI, Theme & Activity Coupling"]
    end

    subgraph P6["Phase 6: Remaining God ViewModels & Reader Subsystem"]
        S19["Step 19: Deconstruct LibraryViewModel & FeedViewModel"]
        S20["Step 20: Deconstruct Reader Subsystem (ReaderActivity & ReaderViewModel)"]
    end

    subgraph P7["Phase 7: Background Workers, Receivers & Download Engine"]
        S21["Step 21: Decouple NotificationReceiver & LibraryUpdateJob"]
        S22["Step 22: Decouple Download Pipeline (Downloader & DownloadManager)"]
    end

    S1 --> S7
    S1 --> S9
    S2 --> S6
    S5 --> S6
    S6 --> S6b
    S8 -.-> S13
    S11 --> S14
    S12 --> S14
    S10 --> S15
    S11 --> S15
    S12 --> S15
    S13 --> S15
    S14 --> S15
    S1 --> S16
    S16 --> S17
    S5 --> S18
    S17 --> S18
    S6 --> S19
    S7 --> S19
    S15 --> S19
    S17 --> S19
    S17 --> S20
    S18 --> S20
    S6b --> S21
    S17 --> S21
    S8 --> S22
```

### Phased Execution Roadmap

| Order | Proposal | Description | Prerequisites | Target Milestone |
| :---: | :--- | :--- | :--- | :--- |
| **Phase 1<br>Step 1** | ✅ [**Decouple Presentation Repositories & Eliminate Layer Inversion**](decoupling/decouple_presentation_repositories_proposal.md) | Moves `BrowseRepository` and `FeedRepository` to `org.nekomanga.data.repository`. Removes Compose imports from data layer and returns domain models. | None (Root Data Layer Foundation) | Clean Architecture (Landed) |
| **Phase 1<br>Step 2** | ✅ [**Decouple Category Management Dialogs & Sheets**](decoupling/decouple_category_management_dialog_and_sheet_proposal.md) | Extracts `ValidateCategoryNameUseCase` and `CalculateCategoryDiffUseCase`. Decouples category dialogs and sheets from validation and diff logic. | None | UI Decoupling (Landed) |
| **Phase 1<br>Step 3** | ✅ [**Decouple Statistics Aggregation**](decoupling/decouple_statistics_aggregation_and_formatting_proposal.md) | Moves stats computation and $O(M \times C)$ dataset transforms from Compose UI to `AggregateDetailedStatsUseCase`. | None (Self-Contained) | UI Decoupling (Landed) |
| **Phase 1<br>Step 4** | ✅ [**Decouple Onboarding Steps**](decoupling/decouple_onboarding_steps_proposal.md) | Decouples onboarding steps from service locators, direct preferences, and Activity recreation using `StorageStepUiState` and `ThemeStepUiState`. | None (Self-Contained) | UI Decoupling (Landed) |
| **Phase 2<br>Step 5** | ✅ [**Decouple Settings Screens Jobs & I/O**](decoupling/decouple_settings_screens_jobs_and_io_proposal.md) | Decouples settings screens from `CoroutineScope`, WorkManager jobs (`LibraryUpdateJob`), and disk I/O. | None (Establishes Job Pattern) | UI Decoupling (Landed) |
| **Phase 2<br>Step 6** | ✅ [**Decouple LibraryScreen Job Dispatching**](decoupling/decouple_library_screen_job_dispatching_proposal.md) | Decouples library screen from background jobs (`UpdateLibraryUseCase`), entity mapping, and share intent logic. | Steps 2, 5 | UI Decoupling (Landed) |
| **Phase 2<br>Step 6b** | ✅ [**Decouple Library Update Logging, Safe URI Generation & Notification Dispatch**](decoupling/decouple_library_update_logging_and_notifications_proposal.md) | Fixes crash hazards, wraps `FileProvider` URI resolution in try-catch, and unifies notification builders. | None (PR #3404 / PR #3397) | UI Decoupling |
| **Phase 2<br>Step 7** | ✅ [**Decouple FeedScreen Jobs & Actions**](decoupling/decouple_feed_screen_jobs_and_actions_proposal.md) | Decouples feed screen from job orchestration, duplicate filters, and `StateFlow` prop-drilling using `ValidateChapterDownloadUseCase`. | Step 1 | UI Decoupling (Landed) |
| **Phase 2<br>Step 8** | ✅ [**Decouple DownloadScreen and DownloadChapterRow**](decoupling/decouple_download_screen_and_chapter_row_proposal.md) | Decouples download screens from in-composable scanlator grouping and legacy `Download.State` enums. | None | UI Decoupling (Landed) |
| **Phase 2<br>Step 9** | ✅ [**Decouple Browse & Display Screens**](decoupling/decouple_browse_and_display_screen_navigation_proposal.md) | Decouples Browse and Display screens from Room entities (`BrowseFilterImpl`) and in-UI navigation routing. | Step 1 | UI Decoupling (Landed) |
| **Phase 3<br>Step 10** | ✅ [**Decouple ArtworkSheet State & Domain Entities**](decoupling/decouple_artwork_sheet_state_proposal.md) | Hoists selection state, Coil builders, and database models from `ArtworkSheet` into `ArtworkSheetUiModel` and `ArtworkSheetAction`. | None | UI Decoupling (Landed) |
| **Phase 3<br>Step 11** | ✅ [**Decouple TrackingSheet Domain Logic**](decoupling/decouple_tracking_sheet_domain_logic_proposal.md) | Decouples tracking sheet from domain models, lambda providers, and 6 mutable dialog states into `TrackingSheetUiState`. | None | UI Decoupling (Landed) |
| **Phase 3<br>Step 12** | ✅ [**Decouple MergeSheet Domain Logic**](decoupling/decouple_merge_sheet_domain_logic_proposal.md) | Decouples merge sheet from source resolvers and merge rules using `GetAvailableMergeSourcesUseCase`. | None | UI Decoupling (Landed) |
| **Phase 3<br>Step 13** | ✅ [**Decouple ChapterRow & Chapter Actions**](decoupling/decouple_chapter_row_and_actions_proposal.md) | Decouples chapter rows from domain logic, download state, and database entities using `OpenChapterUseCase` and `ChapterRowUiModel`. | Step 8 recommended | UI Decoupling (Landed) |
| **Phase 3<br>Step 14** | ✅ [**Decouple Manga Details Screen**](decoupling/decouple_manga_details_share_and_header_proposal.md) | Decouples manga details screen from network request building and share intents using `PrepareMangaSharePayloadUseCase`. | Steps 11, 12 | UI Decoupling (Landed) |
| **Phase 4<br>Step 15** | ✅ [**Deconstructing MangaViewModel God Class**](decoupling/decouple_manga_viewmodel_god_class_proposal.md) | Splits the 3,082-line `MangaViewModel` into domain controllers (`MangaArtworkController`, `MangaTrackingController`, `MangaMergeController`, `MangaChapterController`). | Steps 10, 11, 12, 13, 14 | Neko Architecture (Landed) |
| **Phase 5<br>Step 16** | **Decouple Remaining Presentation Repositories** *(Proposal TBD)* | Moves `DisplayRepository` (`ui/source/latest/`) and `SimilarRepo` (`presentation/screens/similar/`) to `org.nekomanga.data.repository`. Removes `ToggleableState` and UI-coupled result models from repositories. | Step 1 | Clean Architecture |
| **Phase 5<br>Step 17** | **Eliminate Data & Domain Layer Inversions** *(Proposal TBD)* | Moves shared enums and filter models (`LibrarySort`, `LibraryDisplayMode`, `LibraryGroup`, `Filter*`, `ReadingModeType`, `OrientationType`, `Themes`, `FeedScreenType`, `SideNavMode`, `DisplayScreenType`) from `ui/` and `presentation/` into `domain/`. Removes Compose `ImageVector`, `ToggleableState`, `Color`, `SnackbarDuration`, and presentation icon imports from `data/`, `source/`, `jobs/`, and `domain/` (`ExternalLink`, `TrackService`, `ArtworkItemUiModelMapper`, `ReaderPageFetcher`, `SearchHandler`, `SnackBarEvent`, `FeedRepository`). | Step 16 | Clean Architecture |
| **Phase 5<br>Step 18** | **Remove Residual UI, Theme & Activity Coupling** *(Proposal TBD)* | Removes `Injekt.get()` from `NekoTheme` (`nekoThemeColorScheme`) and `MainActivity.handleDeepLink()`. Moves deep-link chapter resolution into `MainActivityViewModel` or a UseCase. Replaces direct `PreferencesHelper` constructors in `ThemeSelector` and 7 Settings screens (Advanced, Appearance, Download, General, Merge, Tracking, LocalNetworkAccess) with hoisted UI state and callbacks. | Steps 5, 17 | UI Decoupling |
| **Phase 6<br>Step 19** | **Deconstruct LibraryViewModel & FeedViewModel God Classes** *(Proposal TBD)* | Splits `LibraryViewModel` (1,348 lines) and `FeedViewModel` (1,363 lines) into focused feature controllers and UseCases. Standardizes constructor-default Injekt DI across ViewModels (`LibraryViewModel`, `FeedViewModel`, `BrowseViewModel`, `StatsViewModel`, `SimilarViewModel`, `DisplayViewModel`, `AboutViewModel`, `DeepLinkViewModel`, `MainActivityViewModel`) instead of property-level `Injekt.get()` or `injectLazy()`. | Steps 6, 7, 15, 17 | Neko Architecture |
| **Phase 6<br>Step 20** | **Deconstruct Reader Subsystem (ReaderActivity & ReaderViewModel)** *(Proposal TBD)* | Splits `ReaderActivity` (2,547 lines) and `ReaderViewModel` (2,196 lines, 25 Injekt dependencies) into modular domain controllers for chapter navigation, page loading, progress sync, viewer settings, and cover actions. Removes `Injekt.get()` and `injectLazy()` from `ReaderActivity`, `PagerViewer`, `DownloadPageLoader`, `HttpPageLoader`, `PagerConfig`, and `WebtoonConfig`. | Steps 17, 18 | Neko Architecture |
| **Phase 7<br>Step 21** | **Decouple NotificationReceiver & LibraryUpdateJob** *(Proposal TBD)* | Splits `NotificationReceiver` (1,050 lines) into focused action handlers. Removes direct DB, tracker, and Activity logic from the `BroadcastReceiver`. Extracts chapter sync, cover prefetching, tracker sync, and download enqueuing from `LibraryUpdateJob` (1,008 lines, 23 Injekt dependencies) into testable UseCases. | Steps 6b, 17 | Background Architecture |
| **Phase 7<br>Step 22** | **Decouple Download Pipeline (Downloader & DownloadManager)** *(Proposal TBD)* | Replaces internal concrete instantiation (`DownloadProvider`, `DownloadCache`, `Downloader`, `DownloadNotifier`, `DownloadPendingDeleter`) and field-level Injekt calls in `DownloadManager` (558 lines) and `Downloader` (904 lines) with constructor-injected interfaces and focused queue collaborators. | Step 8 | Background Architecture |


---

## ✨ Features & Enhancements (`features/`)

Technical proposals for new features, social integrations, and user tools.

| Proposal | Description | Target Milestone |
| :--- | :--- | :--- |
| [**Automated Smart-Merge Chapter Gap Engine**](features/automated_smart_merge_engine_proposal.md) | Deduplicates chapters and fills gaps across merged manga sources. | Neko 3.x Feature |
| [**Decoupled Reading History for Statistics**](features/decouple_reading_history_stats_proposal.md) | Decouples durable daily reading statistics from `chapters` and `manga` cascade deletes. | Neko 3.1 Analytics & Statistics |
| [**Local Peer-to-Peer Sync (Neko Beam)**](features/local_peer_sync_neko_beam_proposal.md) | Syncs data and transfers chapters over local Wi-Fi or Hotspot between devices. | Neko 3.x Feature |
| [**Native MangaDex Discussion Threads & Comments**](features/native_mangadex_comments_proposal.md) | Integrates MangaDex forums and inline chapter comments. | Neko 3.x Feature |
| [**Neko Lens (On-Device Manga OCR & Dictionary)**](features/neko_lens_on_device_ocr_translation_proposal.md) | Runs on-device ML Kit / Tesseract OCR and Japanese dictionary lookup in the reader. | Neko 3.x Feature |
| [**Neko Wrapped (Annual & Monthly Review)**](features/neko_wrapped_year_in_review_proposal.md) | Displays personal reading stats, milestones, and annual recaps. | Neko 3.x Feature |
| [**Manga Reading Activity Heatmap & Interactive Timeline**](features/reading_activity_heatmap_proposal.md) | Displays a GitHub-style reading streak heatmap and interactive history timeline. | Neko 3.x Feature |
| [**Chapter Release Radar & Cadence Predictor**](features/release_radar_predictive_schedule_proposal.md) | Predicts chapter release schedules and cadence for ongoing series. | Neko 3.x Feature |
| [**Scanlation Group Hub, Profiles & Follow Feeds**](features/scanlation_group_hub_proposal.md) | Adds scanlation group profiles, release hubs, and follow notifications. | Neko 3.x Feature |
| [**Smart Collections & Rule-Based Dynamic Categories**](features/smart_collections_dynamic_categories_proposal.md) | Creates dynamic categories from rules (status, genre, unread). | Neko 3.x Feature |

---

## 🔄 Migrations (`migrations/`)

Large-scale API and infrastructure migrations.

| Proposal | Description | Target Milestone |
| :--- | :--- | :--- |
| [**Migrating Preference Flow Collections to Lifecycle-Aware `collectAsStateWithLifecycle()`**](migrations/migrate_preference_collect_as_state_with_lifecycle_proposal.md) | Migrates Composable preference collectors from `collectAsState()` to `collectAsStateWithLifecycle()`. | Neko 3.x Lifecycle Modernization |
| [**Migrating Primary Metadata & Search to MangaBaka**](migrations/mangabaka_migration_proposal.md) | Migrates Neko's primary metadata, search, and browse provider to MangaBaka. | Neko 4.0 Platform Migration |
