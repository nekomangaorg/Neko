# Neko Documentation

This folder holds the architecture decisions, migration plans, technical proposals, and reference lists for Neko.

## Folders

| Folder | Purpose | Links |
| :--- | :--- | :--- |
| [`adr/`](adr/README.md) | Dated (`yyyy-mm-dd-<slug>.md`) design decisions. Do not delete ADRs. Newer ADRs override older ADRs on conflict. | [ADR Index](adr/README.md) · [Template](adr/template.md) |
| [`migrations/`](migrations/) | Step-by-step plans and checklists for active or finished migrations. | [Reader Domain Controller Plan](migrations/reader_domain_controller_migration_plan.md) · [Legacy Database Models Plan](migrations/legacy_database_models_migration_plan.md) |
| [`proposals/`](proposals/) | Proposed designs for subsystem decoupling (`proposals/decoupling/`), new features (`proposals/features/`), and future migrations (`proposals/migrations/`). | [Decoupling](#subsystem--ui-decoupling-proposalsdecoupling) · [Features](#features--enhancements-proposalsfeatures) · [Migrations](#migrations-proposalsmigrations) |
| [`reference/`](reference/) | Reference lists for app assets and code inventories. | [Used Vector Icons](reference/vector_icons.md) |

---

## Proposals

Technical proposals, architecture specs, and future migration plans live under `proposals/`, grouped by subsystem and scope:

- [Subsystem & UI Decoupling (`proposals/decoupling/`)](#subsystem--ui-decoupling-proposalsdecoupling)
- [Features & Enhancements (`proposals/features/`)](#features--enhancements-proposalsfeatures)
- [Migrations (`proposals/migrations/`)](#migrations-proposalsmigrations)

---

### Subsystem & UI Decoupling (`proposals/decoupling/`)

These proposals split God classes, move business logic out of Compose UI, fix layer inversion, and remove service locator calls.

#### Subsystem Decoupling Dependency & Execution Graph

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

#### Phased Execution Roadmap

| Order | Proposal | Description | Prerequisites | Target Milestone |
| :---: | :--- | :--- | :--- | :--- |
| **Phase 1<br>Step 1** | ✅ [**Decouple Presentation Repositories & Eliminate Layer Inversion**](proposals/decoupling/decouple_presentation_repositories_proposal.md) | Moves `BrowseRepository` and `FeedRepository` to `org.nekomanga.data.repository`. Removes Compose imports from data layer and returns domain models. | None (Root Data Layer Foundation) | Clean Architecture (Landed) |
| **Phase 1<br>Step 2** | ✅ [**Decouple Category Management Dialogs & Sheets**](proposals/decoupling/decouple_category_management_dialog_and_sheet_proposal.md) | Extracts `ValidateCategoryNameUseCase` and `CalculateCategoryDiffUseCase`. Decouples category dialogs and sheets from validation and diff logic. | None | UI Decoupling (Landed) |
| **Phase 1<br>Step 3** | ✅ [**Decouple Statistics Aggregation**](proposals/decoupling/decouple_statistics_aggregation_and_formatting_proposal.md) | Moves stats computation and $O(M \times C)$ dataset transforms from Compose UI to `AggregateDetailedStatsUseCase`. | None (Self-Contained) | UI Decoupling (Landed) |
| **Phase 1<br>Step 4** | ✅ [**Decouple Onboarding Steps**](proposals/decoupling/decouple_onboarding_steps_proposal.md) | Decouples onboarding steps from service locators, direct preferences, and Activity recreation using `StorageStepUiState` and `ThemeStepUiState`. | None (Self-Contained) | UI Decoupling (Landed) |
| **Phase 2<br>Step 5** | ✅ [**Decouple Settings Screens Jobs & I/O**](proposals/decoupling/decouple_settings_screens_jobs_and_io_proposal.md) | Decouples settings screens from `CoroutineScope`, WorkManager jobs (`LibraryUpdateJob`), and disk I/O. | None (Establishes Job Pattern) | UI Decoupling (Landed) |
| **Phase 2<br>Step 6** | ✅ [**Decouple LibraryScreen Job Dispatching**](proposals/decoupling/decouple_library_screen_job_dispatching_proposal.md) | Decouples library screen from background jobs (`UpdateLibraryUseCase`), entity mapping, and share intent logic. | Steps 2, 5 | UI Decoupling (Landed) |
| **Phase 2<br>Step 6b** | ✅ [**Decouple Library Update Logging, Safe URI Generation & Notification Dispatch**](proposals/decoupling/decouple_library_update_logging_and_notifications_proposal.md) | Fixes crash hazards, wraps `FileProvider` URI resolution in try-catch, and unifies notification builders. | None (PR #3404 / PR #3397) | UI Decoupling |
| **Phase 2<br>Step 7** | ✅ [**Decouple FeedScreen Jobs & Actions**](proposals/decoupling/decouple_feed_screen_jobs_and_actions_proposal.md) | Decouples feed screen from job orchestration, duplicate filters, and `StateFlow` prop-drilling using `ValidateChapterDownloadUseCase`. | Step 1 | UI Decoupling (Landed) |
| **Phase 2<br>Step 8** | ✅ [**Decouple DownloadScreen and DownloadChapterRow**](proposals/decoupling/decouple_download_screen_and_chapter_row_proposal.md) | Decouples download screens from in-composable scanlator grouping and legacy `Download.State` enums. | None | UI Decoupling (Landed) |
| **Phase 2<br>Step 9** | ✅ [**Decouple Browse & Display Screens**](proposals/decoupling/decouple_browse_and_display_screen_navigation_proposal.md) | Decouples Browse and Display screens from Room entities (`BrowseFilterImpl`) and in-UI navigation routing. | Step 1 | UI Decoupling (Landed) |
| **Phase 3<br>Step 10** | ✅ [**Decouple ArtworkSheet State & Domain Entities**](proposals/decoupling/decouple_artwork_sheet_state_proposal.md) | Hoists selection state, Coil builders, and database models from `ArtworkSheet` into `ArtworkSheetUiModel` and `ArtworkSheetAction`. | None | UI Decoupling (Landed) |
| **Phase 3<br>Step 11** | ✅ [**Decouple TrackingSheet Domain Logic**](proposals/decoupling/decouple_tracking_sheet_domain_logic_proposal.md) | Decouples tracking sheet from domain models, lambda providers, and 6 mutable dialog states into `TrackingSheetUiState`. | None | UI Decoupling (Landed) |
| **Phase 3<br>Step 12** | ✅ [**Decouple MergeSheet Domain Logic**](proposals/decoupling/decouple_merge_sheet_domain_logic_proposal.md) | Decouples merge sheet from source resolvers and merge rules using `GetAvailableMergeSourcesUseCase`. | None | UI Decoupling (Landed) |
| **Phase 3<br>Step 13** | ✅ [**Decouple ChapterRow & Chapter Actions**](proposals/decoupling/decouple_chapter_row_and_actions_proposal.md) | Decouples chapter rows from domain logic, download state, and database entities using `OpenChapterUseCase` and `ChapterRowUiModel`. | Step 8 recommended | UI Decoupling (Landed) |
| **Phase 3<br>Step 14** | ✅ [**Decouple Manga Details Screen**](proposals/decoupling/decouple_manga_details_share_and_header_proposal.md) | Decouples manga details screen from network request building and share intents using `PrepareMangaSharePayloadUseCase`. | Steps 11, 12 | UI Decoupling (Landed) |
| **Phase 4<br>Step 15** | ✅ [**Deconstructing MangaViewModel God Class**](proposals/decoupling/decouple_manga_viewmodel_god_class_proposal.md) | Splits the 3,082-line `MangaViewModel` into domain controllers (`MangaArtworkController`, `MangaTrackingController`, `MangaMergeController`, `MangaChapterController`). | Steps 10, 11, 12, 13, 14 | Neko Architecture (Landed) |
| **Phase 5<br>Step 16** | ✅ **Decouple Remaining Presentation Repositories** | Moves `DisplayRepository` / `DisplayRepositoryImpl` and `SimilarMangaRepository` / `SimilarMangaRepositoryImpl` to `org.nekomanga.data.repository`. Moves pure domain models to `org.nekomanga.domain.display` and `org.nekomanga.domain.similar`, removing `ToggleableState`, `DisplayPageResult` UI coupling, and `R.string` / `@StringRes` from repositories. | Step 1 | Clean Architecture (Landed) |
| **Phase 5<br>Step 17** | ✅ **Eliminate Data & Domain Layer Inversions** | Moves shared enums and filter models (`LibrarySort`, `LibraryDisplayMode`, `LibraryGroup`, `Filter*`, `ReadingModeType`, `OrientationType`, `Themes`, `FeedScreenType`, `SideNavMode`, `DisplayScreenType`) from `ui/` and `presentation/` into `domain/`. Removes Compose `ImageVector`, `ToggleableState`, `Color`, `SnackbarDuration`, and presentation icon imports from `data/`, `source/`, `jobs/`, and `domain/` (`ExternalLink`, `TrackService`, `ArtworkItemUiModelMapper`, `ReaderPageFetcher`, `SearchHandler`, `SnackBarEvent`, `FeedRepository`). | Step 16 | Clean Architecture (Landed) |
| **Phase 5<br>Step 18** | **Remove Residual UI, Theme & Activity Coupling** *(Proposal TBD)* | Removes `Injekt.get()` from `NekoTheme` (`nekoThemeColorScheme`) and `MainActivity.handleDeepLink()`. Moves deep-link chapter resolution into `MainActivityViewModel` or a UseCase. Replaces direct `PreferencesHelper` constructors in `ThemeSelector` and 7 Settings screens (Advanced, Appearance, Download, General, Merge, Tracking, LocalNetworkAccess) with hoisted UI state and callbacks. | Steps 5, 17 | UI Decoupling |
| **Phase 6<br>Step 19** | **Deconstruct LibraryViewModel & FeedViewModel God Classes** *(Proposal TBD)* | Splits `LibraryViewModel` (1,348 lines) and `FeedViewModel` (1,363 lines) into focused feature controllers and UseCases. Standardizes constructor-default Injekt DI across ViewModels (`LibraryViewModel`, `FeedViewModel`, `BrowseViewModel`, `StatsViewModel`, `SimilarViewModel`, `DisplayViewModel`, `AboutViewModel`, `DeepLinkViewModel`, `MainActivityViewModel`) instead of property-level `Injekt.get()` or `injectLazy()`. | Steps 6, 7, 15, 17 | Neko Architecture |
| **Phase 6<br>Step 20** | **Deconstruct Reader Subsystem (ReaderActivity & ReaderViewModel)** *(Proposal TBD)* | Splits `ReaderActivity` (2,547 lines) and `ReaderViewModel` (2,196 lines, 25 Injekt dependencies) into modular domain controllers for chapter navigation, page loading, progress sync, viewer settings, and cover actions. Removes `Injekt.get()` and `injectLazy()` from `ReaderActivity`, `PagerViewer`, `DownloadPageLoader`, `HttpPageLoader`, `PagerConfig`, and `WebtoonConfig`. | Steps 17, 18 | Neko Architecture |
| **Phase 7<br>Step 21** | **Decouple NotificationReceiver & LibraryUpdateJob** *(Proposal TBD)* | Splits `NotificationReceiver` (1,050 lines) into focused action handlers. Removes direct DB, tracker, and Activity logic from the `BroadcastReceiver`. Extracts chapter sync, cover prefetching, tracker sync, and download enqueuing from `LibraryUpdateJob` (1,008 lines, 23 Injekt dependencies) into testable UseCases. | Steps 6b, 17 | Background Architecture |
| **Phase 7<br>Step 22** | **Decouple Download Pipeline (Downloader & DownloadManager)** *(Proposal TBD)* | Replaces internal concrete instantiation (`DownloadProvider`, `DownloadCache`, `Downloader`, `DownloadNotifier`, `DownloadPendingDeleter`) and field-level Injekt calls in `DownloadManager` (558 lines) and `Downloader` (904 lines) with constructor-injected interfaces and focused queue collaborators. | Step 8 | Background Architecture |

---

### Features & Enhancements (`proposals/features/`)

Technical proposals for new features, social integrations, and user tools.

| Proposal | Description | Target Milestone |
| :--- | :--- | :--- |
| [**Ambient Lighting & Circadian Color Filter**](proposals/features/ambient_circadian_color_filter_proposal.md) | Shifts reader warmth and dimming automatically using the ambient light sensor or a circadian schedule. | Neko 3.x Reader Accessibility |
| [**Automated Smart-Merge Chapter Gap Engine**](proposals/features/automated_smart_merge_engine_proposal.md) | Deduplicates chapters and fills gaps across merged manga sources. | Neko 3.x Feature |
| [**Chronological Volume Cover Gallery**](proposals/features/chronological_volume_cover_gallery_proposal.md) | Turns `ArtworkSheet` volume covers into a full-screen swipeable timeline with one-tap cover pinning. | Neko 3.x Discovery & Metadata |
| [**Contextual "Previously On" Recap Peek Sheet**](proposals/features/contextual_recap_peek_sheet_proposal.md) | Offers a lightweight peek at the last 2–3 pages of the previous chapter when resuming a series after a long gap. | Neko 3.x Reading Flow |
| [**Custom Hardware Keybinding Editor**](proposals/features/custom_hardware_keybinding_editor_proposal.md) | Lets keyboard, Bluetooth page-turner, e-ink, and stylus users capture and remap hardware buttons to reader actions. | Neko 3.x Accessibility & Peripherals |
| [**Custom Reader Presets & Quick-Switch Profiles**](proposals/features/custom_reader_presets_proposal.md) | Saves and switches named reader display/filter presets in one tap or automatically by light/dark mode. | Neko 3.x Reader Ergonomics |
| [**Foldable & Hinge-Aware Dual-Page Reader**](proposals/features/foldable_hinge_aware_reader_proposal.md) | Adapts dual-page spreads and reader overlays to foldable hinges and postures using Jetpack WindowManager. | Neko 3.x Adaptive Experience |
| [**Guided Panel-by-Panel Reader (Smart Frame Zoom)**](proposals/features/guided_panel_by_panel_reader_proposal.md) | Detects manga panel bounds on-device so phone users tap through individual frames in reading order with smooth pan/zoom. | Neko 3.x Reader Ergonomics |
| [**Hands-Free Webtoon Auto-Scroll**](proposals/features/webtoon_auto_scroll_proposal.md) | Adds frame-synchronized vertical auto-scrolling with live speed control and touch-to-pause in the webtoon reader. | Neko 3.x Reader Experience |
| [**Home Screen Widgets (Jetpack Glance)**](proposals/features/glance_home_screen_widgets_proposal.md) | Adds Material You widgets for Continue Reading, Recent Library Updates, and Reading Streak / Daily Goal. | Neko 3.x Android Platform |
| [**Human-Readable Library Exporter (CSV / Markdown / JSON)**](proposals/features/human_readable_library_exporter_proposal.md) | Exports the library or selected categories to portable CSV, Markdown, or JSON lists for sharing, spreadsheets, and note apps. | Neko 3.x Data Portability |
| [**In-App "Library Update Error" Viewer**](proposals/features/library_update_error_viewer_proposal.md) | Replaces cache text logs with structured JSON reports and adds an in-app viewer with filters, retry, and export. | Neko 3.x Reliability & Diagnostics |
| [**In-App "What's New" Changelog Sheet & Release Notes Viewer**](proposals/features/whats_new_changelog_and_release_notes_proposal.md) | Shows a one-time Markdown changelog sheet after upgrades and adds a Release Notes history browser in About. | Neko 3.x Release & Discovery |
| [**Interactive MangaBaka Matching During Backup Restore**](proposals/features/backup_restore_mangabaka_interactive_matching_proposal.md) | Auto-links backup entries to MangaBaka and queues unresolved entries for interactive review and matching. | Neko 4.0 Backup & MangaBaka Migration |
| [**In-Reader Thumbnail Strip & Spread Scrubber**](proposals/features/reader_thumbnail_strip_scrubber_proposal.md) | Replaces blind page-number scrubbing in `ReaderSlider` with a cached Coil 3 thumbnail filmstrip and spread markers. | Neko 3.x Reader UX |
| [**Local Peer-to-Peer Sync (Neko Beam)**](proposals/features/local_peer_sync_neko_beam_proposal.md) | Syncs data and transfers chapters over local Wi-Fi or Hotspot between devices. | Neko 3.x Feature |
| [**Merged Source Health & Diagnostics Dashboard**](proposals/features/merged_source_health_diagnostics_proposal.md) | Probes merged sources, self-hosted servers, and trackers to surface failures and offer one-tap recovery. | Neko 3.x Reliability & Diagnostics |
| [**Native MangaDex Discussion Threads & Comments**](proposals/features/native_mangadex_comments_proposal.md) | Integrates MangaDex forums and inline chapter comments. | Neko 3.x Feature |
| [**Neko Lens (On-Device Manga OCR & Dictionary)**](proposals/features/neko_lens_on_device_ocr_translation_proposal.md) | Runs on-device ML Kit / Tesseract OCR and Japanese dictionary lookup in the reader. | Neko 3.x Feature |
| [**Neko Wrapped (Annual & Monthly Review)**](proposals/features/neko_wrapped_year_in_review_proposal.md) | Superseded by [Statistics Subsystem Bento Redesign](proposals/features/stats_bento_redesign_proposal.md). Displays personal reading stats, milestones, and annual recaps. | Consolidated |
| [**Offline Reading Queue ("Up Next" / Commute Mode)**](proposals/features/offline_reading_queue_proposal.md) | Adds a cross-series reading playlist with one-tap offline download prep and continuous queue transitions. | Neko 3.x Offline & Reading Flow |
| [**Personal Series Notes & Page-Level Bookmarks**](proposals/features/series_notes_and_page_bookmarks_proposal.md) | Adds personal per-series notes (with optional tracker sync) and pinned page-level bookmarks inside the reader. | Neko 3.x Reader & Library |
| [**Pinned Favorites & Multi-Key Library Sorting**](proposals/features/pinned_favorites_and_multi_key_sorting_proposal.md) | Pins active favorites to the top of categories and adds a configurable secondary tie-breaker sort key. | Neko 3.x Library Power-Tools |
| [**Preferred Scanlation Group Priority & Duplicate Folding**](proposals/features/preferred_scanlation_group_priority_proposal.md) | Ranks preferred scanlation groups globally or per manga and optionally folds alternate chapter uploads. | Neko 3.x Chapter Management |
| [**Manga Reading Activity Heatmap & Interactive Timeline**](proposals/features/reading_activity_heatmap_proposal.md) | Superseded by [Statistics Subsystem Bento Redesign](proposals/features/stats_bento_redesign_proposal.md). Displays a GitHub-style reading streak heatmap and interactive history timeline. | Consolidated |
| [**Reading-Orientation-Aware Next/Previous Chapter Navigation**](proposals/features/reading_orientation_chapter_navigation_proposal.md) | Aligns next and previous chapter overlay buttons with the active reading orientation so RTL swaps left and right naturally (tracks `#3540`). | Neko 3.x Reader Ergonomics |
| [**Reading Speed & Time-Remaining Estimator**](proposals/features/reading_speed_and_time_remaining_proposal.md) | Estimates remaining chapter and series backlog reading time from personal median reading pace. | Neko 3.x Analytics & Reader |
| [**Related Series & Franchise Reading Order Explorer**](proposals/features/related_series_franchise_explorer_proposal.md) | Groups typed prequels, sequels, and spin-offs on Manga Details with local library and read-progress badges. | Neko 3.x Discovery & Metadata |
| [**Chapter Release Radar & Cadence Predictor**](proposals/features/release_radar_predictive_schedule_proposal.md) | Predicts chapter release schedules and cadence for ongoing series. | Neko 3.x Feature |
| [**Room Full-Text Search (FTS4) & Query Operators for Library**](proposals/features/library_fts_search_and_query_operators_proposal.md) | Indexes library metadata in SQLite FTS4 and adds inline power-user search operators (`author:`, `tag:`, `unread:`). | Neko 3.x Library Power-Tools |
| [**Scanlation Group Hub, Profiles & Follow Feeds**](proposals/features/scanlation_group_hub_proposal.md) | Adds scanlation group profiles, release hubs, and follow notifications. | Neko 3.x Feature |
| [**Smart Collections & Rule-Based Dynamic Categories**](proposals/features/smart_collections_dynamic_categories_proposal.md) | Creates dynamic categories from rules (status, genre, unread). | Neko 3.x Feature |
| [**Smart Download Scheduler & Battery/Storage Guardrails**](proposals/features/smart_download_scheduler_and_guardrails_proposal.md) | Adds charging-only auto-downloads, low-battery/low-storage auto-pause, and off-peak download windows. | Neko 3.x Offline Reliability |
| [**Statistics Subsystem Bento Redesign**](proposals/features/stats_bento_redesign_proposal.md) | Unifies Statistics into a switchable Bento dashboard with native Compose charts, `reading_history_stats` heatmap, pace, drill-downs, and Neko Wrapped. | Neko 3.x Analytics & UI |
| [**"Surprise Me" Random Unread Picker**](proposals/features/random_unread_manga_picker_proposal.md) | Picks random library manga using quick constraints (category, unread, completed, chapter length) with non-repeating rerolls. | Neko 3.x Discovery & Library UX |
| [**Tracker Import & Conflict Resolution Center**](proposals/features/tracker_import_and_conflict_resolution_proposal.md) | Imports external tracker libraries in bulk and resolves progress/status conflicts across linked trackers. | Neko 3.x Tracking & Migration |
| [**True Black AMOLED Toggle & Custom Accent Theme Builder**](proposals/features/true_black_amoled_and_custom_theme_builder_proposal.md) | Adds an independent Pure Black AMOLED switch and a Material 3 custom seed-color builder with shareable theme codes. | Neko 3.x Appearance & Personalization |

---

### Migrations (`proposals/migrations/`)

Large-scale API and infrastructure migrations.

| Proposal | Description | Target Milestone |
| :--- | :--- | :--- |
| [**Audit & Restrict `android:allowBackup="true"` Auto-Backup Exposure**](proposals/migrations/audit_android_auto_backup_rules_proposal.md) | Adds explicit `dataExtractionRules` / `fullBackupContent` exclusions or disables Android Auto Backup to protect OAuth tokens and Room DB. | Neko 3.x Security & Persistence |
| [**Bump `minSdk 26 -> 29` (Android 10+) & Retire `Conscrypt` and Pre-Q Shims**](proposals/migrations/bump_minsdk_29_and_retire_conscrypt_proposal.md) | Gated on Phase 0 Android 8/9 telemetry analysis; raises `minSdk` to 29, removes `conscrypt-android`, and deletes pre-Q shims. | Neko 4.0 Platform Baseline |
| [**Consolidate OAuth Login Activities into AndroidX Custom Tabs & Single Callback Activity**](proposals/migrations/consolidate_oauth_to_custom_tabs_proposal.md) | Replaces 4 separate OAuth activities and external browser launches with `CustomTabsIntent` and one `OAuthCallbackActivity`. | Neko 3.x Auth & Security |
| [**Evaluate Migrating Runtime `Injekt` to Compile-Time KSP DI (`Metro` or `kotlin-inject`)**](proposals/migrations/evaluate_compile_time_di_migration_proposal.md) | Evaluates Metro vs. kotlin-inject with an incremental strangler-fig plan and superseding ADR gate. | Neko 4.0 Architecture & Testability |
| [**Evaluate Replacing Pinned JitPack `tachi-unifile` Fork with an Owned `StorageAccess` Facade**](proposals/migrations/evaluate_unifile_storage_access_facade_proposal.md) | Gated on Phase 0 SAF tree-URI benchmarks; compares DocumentFile vs. wrapping/vendoring `UniFile` behind `StorageAccess`. | Neko 4.0 Storage Resilience |
| [**Extract `:domain` and `:data` Modules from `:app`**](proposals/migrations/modularize_domain_and_data_modules_proposal.md) | Extracts pure Kotlin `:domain` and Android library `:data` modules from `:app` to enforce Clean Architecture at compile time. | Neko 4.0 Multi-Module Architecture |
| [**Harden PR CI Workflow with `ktfmtCheck`, `detekt`, `lintDebug`, and Room Schema Checks**](proposals/migrations/harden_pr_ci_workflow_proposal.md) | Adds parallel formatting, Detekt baseline, Android Lint, and Room schema export checks to `.github/workflows/pr-ci.yaml`. | Neko 3.x Engineering Quality & CI |
| [**Internalize `org.tachiyomi:source-api:1.1` & Remove External Dependency**](proposals/migrations/internalize_tachiyomi_source_api_proposal.md) | Owns minimal `SManga`/`SChapter`/`Source` contracts directly inside Neko and drops the external Tachiyomi source-api JAR. | Neko 4.0 Clean Domain Architecture |
| [**Migrate `AppCompatActivity` Subclasses to `ComponentActivity` & Edge-to-Edge**](proposals/migrations/migrate_appcompat_activities_to_component_activity_proposal.md) | Moves Compose-only activities to `ComponentActivity` with `enableEdgeToEdge()` and reactive dark mode without `recreate()`. | Neko 3.x Android & Compose |
| [**Migrate `buildSrc` & `subprojects {}` to Gradle Convention Plugins (`build-logic`)**](proposals/migrations/migrate_buildsrc_to_gradle_convention_plugins_proposal.md) | Moves shared build logic into a `build-logic/` composite build to unlock Configuration Cache and Project Isolation. | Neko 4.0 Build Modernization |
| [**Migrate Deprecated `overridePendingTransition` in `SecureActivityDelegate`**](proposals/migrations/migrate_override_pending_transition_proposal.md) | Replaces API-34-deprecated `overridePendingTransition(0, 0)` in `SecureActivityDelegate.kt` with `overrideActivityTransition()`. | Neko 3.x Android Platform |
| [**Migrate `material3-window-size-class` to `material3-adaptive`**](proposals/migrations/migrate_window_size_class_to_material3_adaptive_proposal.md) | Replaces deprecated `material3-window-size-class` with `androidx.compose.material3.adaptive` and `currentWindowAdaptiveInfo()`. | Neko 3.x Adaptive UI |
| [**Migrate Legacy `java.util.Date`, `SimpleDateFormat` & `Calendar` APIs to `java.time`**](proposals/migrations/migrate_legacy_date_apis_to_java_time_proposal.md) | Replaces 77 mutable/thread-unsafe legacy date call sites with immutable `java.time` types and injectable `Clock`. | Neko 3.x Core & Reliability |
| [**Migrating Preference Flow Collections to Lifecycle-Aware `collectAsStateWithLifecycle()`**](proposals/migrations/migrate_preference_collect_as_state_with_lifecycle_proposal.md) | Migrates Composable preference collectors from `collectAsState()` to `collectAsStateWithLifecycle()`. | Neko 3.x Lifecycle Modernization |
| [**Migrating Primary Metadata & Search to MangaBaka**](proposals/migrations/mangabaka_migration_proposal.md) | Migrates Neko's primary metadata, search, and browse provider to MangaBaka. | Neko 4.0 Platform Migration |
| [**Migrate `SharedPreferences` (`AndroidPreferenceStore`) to Jetpack DataStore**](proposals/migrations/migrate_shared_preferences_to_datastore_proposal.md) | Replaces blocking `SharedPreferences` with Jetpack DataStore behind `PreferenceStore` with automatic key migration. | Neko 3.x Core Infrastructure |
| [**Migrate Unit Tests from JUnit 4 to JUnit 5 (Jupiter)**](proposals/migrations/migrate_unit_tests_to_junit5_proposal.md) | Enables JUnit Platform + Vintage to migrate 244 tests incrementally to JUnit 5 (`@ParameterizedTest`, `@Nested`, parallel runs). | Neko 3.x Testing Modernization |
| [**Remove Compose Material 2 & Unused Legacy View Dependencies**](proposals/migrations/remove_material2_and_legacy_view_dependencies_proposal.md) | Migrates remaining Material 2, Accompanist, ConstraintLayout, and TokenBucket usages and removes unused legacy libraries. | Neko 3.x Build & UI Modernization |
| [**Remove Unused `kotlin-reflect` from `kotlinx.bundles.kotlin`**](proposals/migrations/remove_kotlin_reflect_dependency_proposal.md) | Drops unused `org.jetbrains.kotlin:kotlin-reflect` to save ~2 MB of bytecode and speed up R8 shrinking. | Neko 3.x Dependency Hygiene |
| [**Remove `retrofit-scalars` (`ScalarsConverterFactory`) Dependency**](proposals/migrations/remove_retrofit_scalars_dependency_proposal.md) | Replaces `scalarsRetrofitClient` in `NetworkServices.kt` with `ResponseBody` or direct OkHttp and removes `converter-scalars`. | Neko 3.x Network Hygiene |
| [**Remove Legacy View-Based `me.saket.cascade:cascade` Popup Dependency**](proposals/migrations/remove_legacy_cascade_view_popup_proposal.md) | Audits and removes the View-based `CascadePopupMenu` dependency while keeping `cascade-compose` intact. | Neko 3.x Dependency Hygiene |
| [**Remove Unused `com.chargemap.compose:numberpicker` Dependency**](proposals/migrations/replace_numberpicker_with_native_compose_picker_proposal.md) | Removes the unused `number-picker` catalog dependency already superseded by `ExpressivePicker.kt`. | Neko 3.x Dependency Hygiene |
| [**Replace Alpha `charty` with Native Compose `Canvas` Charts**](proposals/migrations/replace_charty_with_native_compose_charts_proposal.md) | Superseded by [Statistics Subsystem Bento Redesign](proposals/features/stats_bento_redesign_proposal.md). Replaces `com.himanshoe:charty:1.1.3-alpha05` in `DetailedStats.kt` with owned Material 3 Compose `Canvas` charts. | Consolidated |
| [**Replace Archived `compose-webview` with an Owned `AndroidView(WebView)` Wrapper**](proposals/migrations/replace_compose_webview_with_native_androidview_proposal.md) | Replaces archived `io.github.kevinnzou:compose-webview` with an owned `NekoWebView` wrapper in `WebViewScreen.kt`. | Neko 3.x Dependency & WebView |
| [**Replace Blocking `runBlocking` / `synchronized` Token Refreshers with Single-Flight Coroutine `Mutex`**](proposals/migrations/single_flight_coroutine_token_refresh_proposal.md) | Coalesces concurrent OAuth 401 refresh bursts into one refresh via a shared `SingleFlightTokenRefresher` in `:core`. | Neko 3.x Network Reliability |
| [**Replace `DiskLruCache` in `ChapterCache` with an Okio / Coil 3 Disk Cache**](proposals/migrations/migrate_chapter_cache_disklrucache_proposal.md) | Retires unmaintained `com.jakewharton:disklrucache` in favor of a dedicated Okio-backed Coil 3 `DiskCache`. | Neko 3.x Storage & Reader Reliability |
| [**Replace `material-icons-extended` with Static Vector Drawables**](proposals/migrations/replace_material_icons_extended_proposal.md) | Generates a deduplicated `Icons.*` migration checklist for manual icon creation and automated agent mapping. | Neko 3.x Build Speed & APK Optimization |
| [**Replace `material-motion` with Native Jetpack Compose Animations**](proposals/migrations/replace_material_motion_with_native_compose_animations_proposal.md) | Replaces the 2 `soup.compose.material.motion` usages with native `androidx.compose.animation` transitions. | Neko 3.x Dependency Hygiene |
| [**Replace `me.saket.swipe` with Native Compose Material 3 Swipe Components**](proposals/migrations/replace_saket_swipe_with_material3_swipe_proposal.md) | Re-implements `ChapterSwipe.kt` on native Compose `AnchoredDraggable` and removes `me.saket.swipe`. | Neko 3.x Dependency Hygiene |
| [**Replace `pastelPlaceholders` with an Owned Compose Cover Placeholder Helper**](proposals/migrations/remove_pastel_placeholders_dependency_proposal.md) | Replaces 3 `Pastel.getColorLight()` usages with a theme-aware Compose placeholder palette and drops JitPack dependency. | Neko 3.x Dependency Hygiene |
| [**Replace Pinned JitPack `compose-date-text-field` with Material 3 `DatePicker`**](proposals/migrations/replace_compose_date_text_field_with_m3_datepicker_proposal.md) | Replaces pinned JitPack `compose-date-text-field` in `TrackingDateSheet.kt` with Material 3 `DatePicker` / `DateInput` or an owned field. | Neko 3.x Dependency Hygiene |
| [**Replace `versioncompare` with an Owned SemVer Comparator**](proposals/migrations/replace_versioncompare_with_owned_semver_proposal.md) | Replaces `io.github.g00fy2:versioncompare:1.5.0` in `AppUpdateChecker.kt` with a tested Kotlin SemVer comparator. | Neko 3.x Dependency Hygiene |
| [**Retire Legacy `BaseViewer` / `PagerViewer` / `WebtoonViewer` Adapter Shell**](proposals/migrations/retire_legacy_reader_viewer_adapters_proposal.md) | Connects `ReaderActivity` directly to `ComposePagerViewer` and `ComposeWebtoonViewer` via unidirectional Compose state. | Neko 3.x / 4.0 Reader Architecture |
| [**Stop `ktfmtFormat` Mutation on Every Local Compile & Fix CI Hygiene**](proposals/migrations/stop_ktfmt_compile_mutation_and_ci_hygiene_proposal.md) | Removes `KotlinCompile dependsOn("ktfmtFormat")` source mutation, drops `build-tools;29.0.3`, pins Action SHAs, and fixes `ci-draft-release.yml`. | Neko 3.x Build & CI Hygiene |
| [**Unify `CoverCache` File Management with Coil 3 `DiskCache` & `StorageManager`**](proposals/migrations/unify_cover_cache_with_coil3_proposal.md) | Delegates ephemeral online covers to Coil 3 `DiskCache` and focuses `CoverCache` on durable library & custom covers. | Neko 3.x Storage & Image Loading |
| [**Upgrade `biometric-ktx:1.2.0-alpha05` & Unify Auth Prompt APIs**](proposals/migrations/upgrade_biometric_and_unify_auth_prompt_proposal.md) | Upgrades alpha `biometric-ktx` to stable `androidx.biometric` and consolidates `BiometricActivity.kt` with `AuthenticatorUtil.kt`. | Neko 3.x Security & Auth |
| [**Validate & Remove `kotlin-parcelize` Plugin and Residual `@Parcelize` Classes**](proposals/migrations/remove_kotlin_parcelize_plugin_proposal.md) | Gated on Phase 0 save-state validation; removes `@Parcelize` from 3 remaining classes and drops the compiler plugin. | Neko 3.x Build & Domain Cleanliness |
