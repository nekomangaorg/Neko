# Technical Proposal: Evaluate Replacing Pinned JitPack `tachi-unifile` Fork with an Owned `StorageAccess` Facade

**Status:** Proposed / Gated on Phase 0 Cost-Benefit & SAF Benchmark  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Storage & Dependency Resilience  
**Implementation State:** 🔴 Gated on Phase 0 SAF Evaluation (94 `UniFile` Usages Across `app/` & `core/`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) pins `tachi-unifile = "com.github.tachiyomiorg:unifile:a9de196cc7"` via JitPack. `UniFile` is referenced in ~94 places across `app/` and `core/` (including `StorageManager`, `DownloadProvider`, `DownloadCache`, `BackupCreator`, `BackupRestorer`, `ZipPageLoader`, and `DirectoryPageLoader`).
>
> **Why a Phase 0 Gate Is Mandatory:**
> Stock AndroidX `DocumentFile` is notoriously slower than `UniFile` on Android Storage Access Framework (SAF) directory trees (performing uncached `ContentResolver.query` round-trips per `findFile` call) and lacks several OEM SD-card workarounds baked into `tachi-unifile`. Blindly swapping `UniFile` for stock `DocumentFile` would severely regress download cache indexing and chapter loading speed on large libraries.
>
> **What This Proposal Adds:**
> This proposal defines an honest **Phase 0 Evaluation Gate** comparing three options—(A) stock `DocumentFile` + Okio, (B) an owned `StorageAccess` / `NekoFile` facade wrapping `UniFile` for testability, or (C) vendoring the small maintained `unifile` subset directly into `:core` to eliminate JitPack fragility without losing SAF performance.

---

## 1. Executive Summary & Decision Matrix

| Option | Removes JitPack Dependency? | Improves Unit Testability? | SAF Tree-URI Speed Risk | Engineering Cost |
| :--- | :---: | :---: | :---: | :---: |
| **Option A**: Replace with stock `DocumentFile` + Okio | Yes | Yes | **High** (slow `findFile()` on big folders) | High |
| **Option B**: Introduce `StorageAccess` / `NekoFile` interface wrapping `UniFile` | No (isolated to 1 adapter) | **High** (pure fake filesystem in tests) | **None** | Medium |
| **Option C**: Option B + vendor minimal `unifile` sources into `:core` (Apache-2.0) | **Yes** | **High** | **None** | Medium |

**Recommended Direction (to verify in Phase 0)**: **Option B first, then Option C if JitPack outage/maintenance risk warrants vendoring.** Do **not** adopt Option A unless benchmarks on a 5,000-chapter SAF tree prove equivalent speed to `tachi-unifile`.

---

## 2. Phase 0: Mandatory Feasibility & SAF Benchmark Gate

Before touching any of the 94 `UniFile` call sites:

1. **Audit Used `UniFile` Surface**: List the exact methods Neko calls on `UniFile` (`createFile`, `createDirectory`, `findFile`, `listFiles`, `openInputStream`, `openOutputStream`, `delete`, `renameTo`, `length`, `uri`, `name`, `isFile`, `isDirectory`).
2. **Benchmark SAF Listing Performance**: Measure `DownloadCache.renew()` indexing time on a physical device with 1,000+ CBZ files in an SAF tree comparing `UniFile` vs. batched `DocumentsContract.buildChildDocumentsUriUsingTree(...)` projection queries.
3. **Check License & Size**: Verify `tachi-unifile` source footprint and Apache-2.0 attribution requirements if Option C (vendoring into `:core`) is selected.
4. **Go / No-Go Decision**:
   - If batched `DocumentsContract` queries match or beat `UniFile` -> Option A behind `StorageAccess`.
   - If `UniFile` remains materially faster or safer on OEM devices -> Option B (or Option C) behind `StorageAccess`.

---

## 3. Target Facade Design (`StorageAccess` / `NekoFile`)

```mermaid
graph TD
    Callers["DownloadProvider / DownloadCache / BackupCreator / Loaders"] --> Facade["NekoFile & StorageAccess Interface (:core / :domain)"]
    Facade --> ProdImpl["AndroidStorageAccess\n(UniFile or Batched DocumentsContract + Okio)"]
    Facade --> TestImpl["FakeInMemoryStorageAccess\n(Pure JVM Unit Tests)"]
```

Introducing `StorageAccess` / `NekoFile` delivers immediate value regardless of backend:
- Decouples `DownloadCache`, `DownloadProvider`, `BackupCreator`, and `BackupRestorer` from concrete `com.hippo.unifile.UniFile`.
- Lets unit tests run pure in-memory filesystem fakes without Robolectric or temp-folder flakiness.
- Concentrates any future Android SAF / Scoped Storage changes into a single adapter class in `:core`.

---

## 4. Phased Execution Plan

- [ ] **Step 0 (Gate)**: Complete the `UniFile` API surface audit and 1,000-chapter SAF benchmark; record Option A vs. B vs. C decision.
- [ ] **Step 1**: Define minimal `NekoFile` and `StorageAccess` interfaces in `:core` along with `FakeInMemoryStorageAccess` for unit tests.
- [ ] **Step 2**: Migrate `BackupCreator`, `BackupRestorer`, and `StorageManager` to `StorageAccess` first (low-risk slice).
- [ ] **Step 3**: Migrate `DownloadProvider`, `DownloadCache`, `DirectoryPageLoader`, and `ZipPageLoader` to `StorageAccess`.
- [ ] **Step 4**: If Option A or C was approved in Step 0, remove `tachi-unifile` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and verify `./gradlew testDebugUnitTest assembleDebug`.
