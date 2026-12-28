# Technical Proposal: Evaluate Migrating Runtime `Injekt` to Compile-Time KSP DI (`Metro` or `kotlin-inject`)

**Status:** Proposed / Architectural Evaluation  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Architecture & Testability  
**Implementation State:** 🔴 Architectural Evaluation (Current Standard: `Injekt` per ADR `2016-06-14`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko uses `uy.kohesive.injekt:injekt-core:1.16.1` (unmaintained since 2016) per [Dependency Injection with Injekt and Constructor Defaults](../../adr/2016-06-14-injekt-dependency-injection.md). Many ViewModels, controllers, workers, and legacy classes still use constructor defaults (`repo: MangaRepository = Injekt.get()`) or field-level `by injectLazy()`.
>
> **ADR Requirement**: Adopting compile-time DI requires writing a new dated ADR in `docs/adr/` that supersedes `2016-06-14-injekt-dependency-injection.md` before implementation begins. Until then, all active development must continue following `Injekt` with constructor defaults.
>
> **What This Proposal Adds:**
> This proposal defines an evaluation and incremental strangler-fig migration plan from runtime `Injekt` to a modern Kotlin-first compile-time DI framework (**Metro** or **kotlin-inject**), eliminating runtime binding crashes and global mutable test state.

---

## 1. Executive Summary & Motivation

While `Injekt` has low ceremony, its runtime service-locator design creates real engineering friction as Neko grows and modularizes (`:domain`, `:data`, `:app`):

1. **Runtime-Only Binding Errors**: Missing or mistyped registrations fail only when a screen or worker runs in production, not at compile time.
2. **Global Mutable Singleton State in Tests**: Replacing bindings in unit tests mutates global `Injekt` state; tests that forget to reset `Injekt` cause flaky cross-test failures in CI (as seen in prior CI fixes).
3. **Unmaintained Since 2016**: `uy.kohesive.injekt:injekt-core:1.16.1` has no Kotlin 2.x/K2 maintenance and relies on runtime `TypeReference` reflection patterns.
4. **Hidden Dependencies**: Field-level `by injectLazy()` hides a class's dependency graph (for example, `LibraryUpdateJob` with 23 dependencies and `ReaderViewModel` with 25 dependencies).

### The Objective
Evaluate **Metro** (Kotlin compiler plugin DI) vs. **kotlin-inject** (KSP compile-time DI) against Neko's stack, choose a winner, publish a superseding ADR, and migrate incrementally without a big-bang rewrite.

---

## 2. Candidate Comparison

| Criterion | **Metro** (Compiler Plugin) | **kotlin-inject** (KSP) | Current **Injekt** |
| :--- | :--- | :--- | :--- |
| Compile-time graph verification | Yes | Yes | No (runtime crash) |
| Build speed overhead | Very low (FIR/IR compiler plugin) | Moderate (KSP codegen; Room already uses KSP) | Zero |
| Pure Kotlin JVM (`:domain`) friendly | Yes | Yes | Yes |
| Android `ViewModel` & `WorkManager` integration | Strong (`@AssistedInject` / custom factories) | Strong (`@Assisted` / factories) | Manual `Injekt.get()` |
| Constructor boilerplate | `@Inject` on constructors (no default `Injekt.get()`) | `@Inject` on constructors | `= Injekt.get()` defaults |
| Global mutable test state | None (plain constructor instantiation in tests) | None (plain constructor instantiation in tests) | Yes (global singleton) |
| Maintenance status (2026) | Active (Zac Sweers / Kotlin K2 native) | Active (Eva Tatarka) | Abandoned (2016) |

---

## 3. Strangler-Fig Coexistence Strategy

A big-bang DI rewrite across hundreds of classes is too risky. Instead, bridge compile-time DI and `Injekt` cleanly during transition:

```mermaid
flowchart TD
    AppGraph["AppGraph (Compile-Time DI Root)"] --> NewSlice["Migrated Slices\n(Repositories, UseCases, ViewModels, Workers)"]
    AppGraph -->|"Temporary Bridge Registration"| LegacyInjekt["Legacy Injekt Registrar\n(Unmigrated Classes Only)"]
    LegacyInjekt --> OldSlice["Remaining Unmigrated Classes"]
```

1. **Prerequisites First**: Complete Decoupling Phases 5–7 from [docs/proposals/README.md](../README.md) so UI Composables, `BroadcastReceiver`s, and helper functions no longer call `Injekt.get()` directly.
2. **Phase 1 — Build Proof of Concept & Publish ADR**:
   - Prototype `AppGraph` on one vertical slice (for example, `StatsViewModel` + `ReadingHistoryStatRepository` + `AggregateDetailedStatsUseCase`) with both candidates (or selected candidate) to measure incremental compile impact.
   - Publish `docs/adr/yyyy-mm-dd-<chosen-di>.md` superseding `2016-06-14-injekt-dependency-injection.md`.
3. **Phase 2 — Core & Data Graph First**:
   - Move `AppDatabase`, DAOs, `PreferenceStore`, OkHttp/Retrofit services, and repositories into the compile-time `AppGraph`, exposing them temporarily to `Injekt` during migration.
4. **Phase 3 — ViewModels, Controllers & Workers**:
   - Introduce a typed `ViewModelProvider.Factory` and `WorkerFactory` backed by `AppGraph`.
   - Remove `= Injekt.get()` constructor defaults and `by injectLazy()` slice by slice.
5. **Phase 4 — Remove `Injekt`**:
   - Delete `AppModule` / `PreferenceModule` Injekt registrations and remove `injekt-core` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml).

---

## 4. Verification Plan

- [ ] **Step 1**: Run a small spike benchmarking Metro vs. kotlin-inject incremental build time, K2 compatibility, and R8 release APK impact.
- [ ] **Step 2**: Write and approve the superseding ADR in `docs/adr/`.
- [ ] **Step 3**: Migrate slice-by-slice while keeping `./gradlew testDebugUnitTest lintDebug assembleRelease` green on every PR.
- [ ] **Step 4**: Confirm zero `uy.kohesive.injekt` imports remain and remove `injekt-core` from version catalogs.
