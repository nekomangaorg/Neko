# Technical Proposal: Extract `:domain` and `:data` Modules from `:app`

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Multi-Module Architecture  
**Implementation State:** 🔴 Completely New Migration (Monolithic `:app` Module; Prerequisites Tracked in Decoupling Phases 5–7)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`settings.gradle.kts`](../../../settings.gradle.kts) currently defines four modules: `:app`, `:core`, `:constants`, and `:baselineprofile`. Nearly all domain models, UseCases, Room entities/DAOs, repositories, network clients, trackers, merged sources, and Jetpack Compose UI screens live together inside `:app`.
>
> **Prerequisites**: [docs/proposals/README.md](../README.md) Phase 5 (Step 16: Decouple Remaining Presentation Repositories; Step 17: Eliminate Data & Domain Layer Inversions) removes Compose and presentation imports from `org.nekomanga.domain.*` and `org.nekomanga.data.*`. Those cleanups directly prepare `:app` for physical module extraction.
>
> **What This Proposal Adds:**
> This proposal defines the target multi-module Gradle graph (`:constants`, `:core`, `:domain`, `:data`, `:app`, `:baselineprofile`) and a low-risk, strangler-fig extraction sequence so architecture boundaries are enforced by the compiler.

---

## 1. Executive Summary & Vision

In a single monolithic `:app` module, layer discipline depends entirely on code review. Any file in `data/` or `domain/` can accidentally import Jetpack Compose (`ImageVector`, `Color`, `ToggleableState`) or `Activity`/`Fragment` APIs. In addition, changing a single Compose UI screen forces Kotlin/KSP recompilation of a massive module, and domain unit tests must run inside the Android Gradle plugin test lifecycle.

### The Objective
Extract a pure Kotlin **`:domain`** module and an Android library **`:data`** module from `:app`, turning Neko's Clean Architecture rules into compile-time guarantees.

### Key Highlights
1. **Pure JVM `:domain` Module**: Uses `kotlin("jvm")` (no Android SDK, no Compose runtime). Contains domain models, repository interfaces, and pure UseCases. Runs unit tests in milliseconds on the JVM.
2. **Isolated `:data` Module**: Owns Room `AppDatabase`, entities, DAOs, exported schemas, migrations, repository implementations, OkHttp/Retrofit MangaDex/MangaBaka/tracker/merge clients, and protobuf backup models.
3. **Compile-Time Boundary Enforcement**: `:domain` cannot import Room, Retrofit, OkHttp, or Compose. `:data` cannot import UI screens, ViewModels, or Navigation 3.
4. **Incremental Extraction**: Moves packages one cohesive vertical slice at a time while preserving Injekt DI wiring per [Dependency Injection with Injekt and Constructor Defaults](../../adr/2016-06-14-injekt-dependency-injection.md).

---

## 2. Target Module Dependency Graph

```mermaid
graph TD
    App[":app\n(Compose UI, Navigation 3, ViewModels,\nReaderActivity, WorkManager, DI Assembly)"]
    Data[":data\n(Room DB, DAOs, Migrations, Repo Impls,\nRetrofit/Sandwich APIs, Backup Protobuf)"]
    Domain[":domain\n(Pure Kotlin JVM: Models, Repo Interfaces,\nUseCases, Domain Enums & Rules)"]
    Core[":core\n(Network Interceptors, PreferenceStore,\nTimberKt, Storage & Coroutine Utils)"]
    Constants[":constants\n(Shared Pure Constants)"]
    BP[":baselineprofile\n(Macrobenchmark & Baseline Profiles)"]

    App --> Domain
    App --> Data
    App --> Core
    App --> Constants

    Data --> Domain
    Data --> Core
    Data --> Constants

    Domain --> Constants
    Core --> Constants

    BP --> App
```

---

## 3. Module Ownership & Technical Rules

### 3.1 `:domain` (`kotlin("jvm")`)
- **Contains**:
  - Pure domain models (`org.nekomanga.domain.manga.*`, `chapter.*`, `category.*`, `library.*`, `feed.*`, `track.*`, `stats.*`, `diagnostics.*`).
  - Repository interfaces (`MangaRepository`, `ChapterRepository`, `CategoryRepository`, `HistoryRepository`, `ReadingHistoryStatRepository`, `TrackRepository`, `MergeMangaRepository`, `BrowseRepository`, `FeedRepository`).
  - Pure UseCases (`ValidateCategoryNameUseCase`, `CalculateCategoryDiffUseCase`, `AggregateDetailedStatsUseCase`, `ResolveChapterNavTargetUseCase`, etc.).
- **Forbidden**: Android framework imports (`android.*`, `androidx.*`), Compose imports (`androidx.compose.*` — use a lightweight `@Immutable` annotation or compose stability config file instead of pulling Compose runtime into `:domain`), Room annotations, Retrofit/OkHttp.

### 3.2 `:data` (`com.android.library`)
- **Contains**:
  - `AppDatabase`, all Room `@Entity` and `@Dao` classes, `DatabaseMigrations.kt`, and `app/schemas/` moved cleanly to `data/schemas/` (preserving every existing exported schema JSON file without deleting or rewriting history).
  - Repository implementations (`*RepositoryImpl.kt`) and Room/DTO mappers.
  - Network DTOs (`@Serializable`), Retrofit services, Sandwich error mappers, MangaDex/MangaBaka/merged source clients, and tracker API clients.
  - Backup protobuf models and serializer helpers (keeping `org.nekomanga.**` and `eu.kanade.**` packages intact so R8 `$$serializer` keep rules remain valid).
- **KSP Isolation**: Running `room-compiler` KSP inside `:data` means UI-only edits in `:app` no longer re-run Room KSP code generation.

### 3.3 Injekt DI Across Modules
- Keep `Injekt` with constructor defaults per [2016-06-14-injekt-dependency-injection.md](../../adr/2016-06-14-injekt-dependency-injection.md).
- Expose a `DataModule` (`InjektModule`) from `:data` that binds each `:domain` repository interface to its `:data` implementation.
- Assemble `CoreModule`, `DataModule`, and `AppModule` inside `:app`'s `App.onCreate()`.

### 3.4 Compose Stability for `:domain` Models
- Add a shared `compose_compiler_config.conf` declaring `org.nekomanga.domain.**` as stable so the Compose Compiler treats pure Kotlin `:domain` `val`-only `data class`es as skippable without adding Compose dependencies to `:domain`.

---

## 4. Phased Extraction Roadmap

- [ ] **Phase 0 (Prerequisite)**: Finish Decoupling Phase 5 Steps 16–17 from [docs/proposals/README.md](../README.md) so `domain/` and `data/` have zero `ui/` or `presentation/` imports.
- [ ] **Phase 1**: Create empty `:domain` (`kotlin("jvm")`) module in [`settings.gradle.kts`](../../../settings.gradle.kts) and wire `compose_compiler_config.conf`. Move pure domain enums, models, and pure UseCases + their JVM unit tests into `:domain`.
- [ ] **Phase 2**: Move repository interfaces into `:domain` (decoupling them from legacy `eu.kanade.tachiyomi.data.database.models.*` types as [Legacy Database Models Migration Plan](../../migrations/legacy_database_models_migration_plan.md) progresses).
- [ ] **Phase 3**: Create `:data` (`com.android.library`) module. Move Room `AppDatabase`, entities, DAOs, migrations, and exported schema JSONs (preserving Room migration tests and KSP `schemaDirectory` config).
- [ ] **Phase 4**: Move repository implementations, network DTOs, and Retrofit/Sandwich API clients into `:data`, exposing `DataModule` to `:app`.
- [ ] **Phase 5**: Verify incremental build speed, `:domain:test` pure-JVM execution, `:data:testDebugUnitTest`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleRelease` (R8 rules).
