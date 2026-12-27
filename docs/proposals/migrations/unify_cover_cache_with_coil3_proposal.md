# Technical Proposal: Unify `CoverCache` File Management with Coil 3 `DiskCache` & `StorageManager`

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Storage & Image Loading  
**Implementation State:** 🔴 Completely New Migration (`CoverCache.kt` Manages Parallel Manual File Directories Alongside Coil 3)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko uses Coil 3 (`io.coil-kt.coil3`) per [Image Loading with Coil 3](../../adr/2025-08-15-coil3-image-loading.md), while [`CoverCache.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/cache/CoverCache.kt) manually manages three separate `File` directories (`covers`, `custom_covers`, `online_covers`). [`DataStorageSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt) exposes four overlapping cover/image cache clear buttons (*Cover cache*, *Custom cover cache*, *Online cover cache*, *Image cache*).
>
> **What This Proposal Adds:**
> This proposal separates **persistent user-owned covers** (library & custom covers managed via `StorageManager`) from **ephemeral browse/online covers** (delegated directly to Coil 3's bounded `DiskCache`), eliminating duplicate disk storage and manual cache eviction code.

---

## 1. Executive Summary & Vision

Maintaining separate manual file caches for online covers alongside Coil 3's own `DiskCache` causes the same MangaDex cover image to be stored twice on disk, lacks LRU size bounds on `online_covers`, and confuses users with four different "clear cover/image cache" rows in Data & Storage settings.

### The Objective
Keep library/custom covers durable and offline-ready while delegating ephemeral online/browse covers entirely to Coil 3's LRU `DiskCache`.

---

## 2. Storage Separation Architecture

```mermaid
flowchart TD
    UI["Library / Browse / Manga Details (Coil 3 AsyncImage)"] --> Fetcher[MangaCoverFetcher]

    Fetcher -->|"User Custom Cover (user_cover)"| CustomStore["Persistent Custom Cover Store\n(Never Auto-Evicted)"]
    Fetcher -->|"Library Favorite Cover"| LibStore["Durable Library Cover Cache\n(Evicted on Unfavorite / Clear)"]
    Fetcher -->|"Non-Library Browse / Search / Similar"| CoilDisk["Coil 3 Bounded LRU DiskCache\n(Auto-Managed Size Budget)"]
```

---

## 3. Technical Specifications

1. **Retire Manual `online_covers` Directory**:
   - Route non-library browse, search, and similar cover fetches directly through Coil 3's built-in `DiskCache` with stable cache keys (`coverUrl`).
   - Run a one-time background cleanup on upgrade to delete any leftover `online_covers` folder so upgraded devices immediately reclaim orphaned storage.
2. **Simplify `CoverCache` Responsibilities**:
   - Focus [`CoverCache.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/cache/CoverCache.kt) strictly on:
     - `getCustomCoverFile(mangaId)` / `setCustomCoverToCache(...)` / `deleteCustomCover(...)` (never cleared accidentally when clearing ephemeral image cache).
     - `getCoverFile(url)` for favorited library manga (guaranteed offline availability even when Coil's LRU cache evicts browse images).
   - Use Okio `FileSystem` / atomic temp-file rename when writing library or custom covers to prevent truncated cover images if interrupted.
3. **Streamline Data & Storage UI**:
   - Update [`DataStorageSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt) to show clear, non-overlapping buckets:
     - *Image & Online Cover Cache* (Coil 3 `DiskCache`)
     - *Library Cover Cache* (offline favorite covers)
     - *Custom Covers* (protected behind a confirmation dialog so users do not wipe hand-picked covers by accident)

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Audit all callers of `CoverCache.getOnlineCoverFile` and `CacheType.OnlineCover` across Coil fetchers, `LibraryUpdateJob`, and `DataStorageSettingsViewModel`.
- [ ] **Step 2**: Route non-library online covers directly to Coil 3's `DiskCache` and add one-time asynchronous deletion of the legacy `online_covers` directory.
- [ ] **Step 3**: Refactor `CoverCache` writes to use atomic temp-file writes and move custom-cover clearing behind a confirmation dialog.
- [ ] **Step 4**: Add unit tests for custom-cover preservation, atomic write cleanup on failure, and `DataStorageSettingsViewModel` cache size reporting.
