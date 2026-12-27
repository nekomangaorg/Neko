# Technical Proposal: Internalize `org.tachiyomi:source-api:1.1` & Remove External Dependency

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Clean Domain Architecture  
**Implementation State:** 🔴 Completely New Migration (`tachi-source-api` Still Declared in `libs.versions.toml`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) includes `tachi-source-api = "org.tachiyomi:source-api:1.1"` inside `libs.bundles.tachiyomi`. Unlike generic Tachiyomi forks, Neko does not dynamically load third-party extension APKs—every source (`MangaDex` and the nine merged sources) is compiled directly inside Neko.
>
> **Coordination Note**: Pairs directly with [Legacy Database Models Migration Plan](../../migrations/legacy_database_models_migration_plan.md) and [Migrating Primary Metadata & Search to MangaBaka](mangabaka_migration_proposal.md).
>
> **What This Proposal Adds:**
> This proposal audits all symbols imported from `org.tachiyomi:source-api:1.1`, internalizes the minimal required contracts (`SManga`, `SChapter`, `Page`, `Source`, `HttpSource` / `CatalogueSource` equivalents) as clean, null-safe Kotlin interfaces owned by Neko, and removes the frozen external dependency.

---

## 1. Executive Summary & Vision

`org.tachiyomi:source-api:1.1` is a frozen legacy artifact designed for runtime binary compatibility with external extension APKs. Because Neko does not load extension APKs, this dependency forces Neko's sources to inherit mutable `var`-heavy interfaces (`SManga`, `SChapter`), Java-style status constants, and unused RxJava-era extension signatures.

### The Objective
Own Neko's source model contracts directly inside the repository so they can evolve safely with null-safety, immutability, Kotlin coroutines, and MangaBaka metadata—and remove `org.tachiyomi:source-api:1.1`.

---

## 2. Migration Strategy

```mermaid
flowchart LR
    Ext["org.tachiyomi:source-api:1.1\n(External Frozen JAR)"] --> Audit["Phase 1: Audit All Imported Symbols\n(SManga, SChapter, Source, FilterList, etc.)"]
    Audit --> Own["Phase 2: Copy & Trim Minimal Owned Interfaces\n(Preserve Existing Package Names Initially)"]
    Own --> Drop["Phase 3: Remove tachi-source-api from libs.versions.toml"]
    Drop --> Modernize["Phase 4: Convert Mutable Interfaces to\nImmutable Kotlin Domain DTOs"]
```

---

## 3. Technical Specifications

1. **Zero-Risk Package Preservation First**:
   - In Phase 2, keep exact existing package names and method signatures for only the symbols Neko actually compiles against (`SManga`, `SChapter`, `Source`, `HttpSource` subset, status constants) while dropping unused extension-API stubs (`CatalogueSource` RxJava methods, unused `Filter` subclasses).
   - This makes removing `tachi-source-api` a clean, reviewable, zero-behavior-change PR.
2. **Follow-Up Modernization (Phase 4)**:
   - Replace mutable `SManga.create().apply { ... }` / `SChapter.create().apply { ... }` builders across `MangaDex` and the merged sources (`WeebCentral`, `Comix`, `Atsumaru`, `Toonily`, `ProjectSuki`, `MangaBall`, `Kagane`, `Komga`, `Suwayomi`) with immutable `val`-only `data class` DTOs (`SourceManga`, `SourceChapter`).
   - Replace magic `Int` status constants (`SManga.ONGOING`, `SManga.COMPLETED`) with a typed `MangaStatus` enum in `:domain`.
3. **Zero Backup / Database Breakage**:
   - Keep persisted Room `status: Int` values and `.tachibk` protobuf status integers mapped 1:1 to existing integer codes.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Run a classpath/import audit listing every symbol from `org.tachiyomi:source-api:1.1` actually referenced in Neko.
- [ ] **Step 2**: Internalize only the referenced interfaces into Neko's source tree and remove `tachi-source-api` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) (`tachiyomi` bundle).
- [ ] **Step 3**: Verify `./gradlew assembleDebug testDebugUnitTest lintDebug` passes with zero behavior regressions.
- [ ] **Step 4**: Incrementally replace mutable `SManga`/`SChapter` implementations with immutable Kotlin DTOs aligned with `:domain` extraction.
