# Technical Proposal: Replace `DiskLruCache` in `ChapterCache` with an Okio / Coil 3 Disk Cache

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Storage & Reader Reliability  
**Implementation State:** 🔴 Completely New Migration (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ChapterCache.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/cache/ChapterCache.kt) relies on `com.jakewharton:disklrucache:2.0.2` (declared as `disklrue` in [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts)). Meanwhile, Neko already depends on Okio `3.18.2` and Coil 3 (`io.coil-kt.coil3:coil`), which ships a maintained, coroutine-friendly, Okio-backed `coil3.disk.DiskCache`.
>
> **What This Proposal Adds:**
> This proposal replaces `com.jakewharton:disklrucache:2.0.2` inside `ChapterCache` with an Okio-backed `coil3.disk.DiskCache` (or dedicated Okio LRU journal) so Neko retires a decade-old Java dependency and gains safer coroutine I/O, atomic snapshot commits, and cleaner cache management.

---

## 1. Executive Summary & Vision

`com.jakewharton:disklrucache:2.0.2` has not received updates since 2013. It uses legacy `java.io.File` streams, manual editor abort/commit error handling, and blocking I/O patterns that predate Kotlin coroutines and Okio `FileSystem`.

### The Objective
Migrate [`ChapterCache.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/cache/ChapterCache.kt) to `coil3.disk.DiskCache` (dedicated directory and size budget, isolated from Coil's cover/UI image cache) and remove `com.jakewharton:disklrucache` from the repository.

### Key Highlights
1. **Zero New Dependencies**: Uses `coil3.disk.DiskCache` and Okio `Path`/`FileSystem`, both already bundled in Neko per [Image Loading with Coil 3](../../adr/2025-08-15-coil3-image-loading.md).
2. **Isolated Chapter Cache Directory**: Keeps chapter page cache in its existing `chapter_disk_cache` folder (or cleanly migrates/clears the legacy journal on first run) so cover cache eviction never evicts active reader pages.
3. **Atomic Snapshot Reads & Writes**: Uses `DiskCache.Editor` (`commitAndOpenSnapshot()` / `abort()`) with Okio `FileSystem.SYSTEM`, avoiding half-written corrupt page files when downloads cancel mid-stream.
4. **Drop-In `ChapterCache` API**: Preserves `readableSize`, `clear()`, `getImageFile(key)`, `isImageInCache(key)`, and `putImageToCache(key, source)` so `HttpPageLoader`, `ReaderPreloadController`, and `DataStorageSettingsScreen` need minimal changes.

---

## 2. Architectural Design

```mermaid
graph TD
    Loader[HttpPageLoader] --> Cache[ChapterCache]
    Settings[DataStorageSettingsViewModel] --> Cache

    Cache --> CoilDisk["coil3.disk.DiskCache\n(Dedicated chapter_disk_cache Dir)"]
    CoilDisk --> OkioFS["Okio FileSystem.SYSTEM"]

    Cache -->|"One-Time Cleanup of Legacy journal"| OldDir["Legacy DiskLruCache Journal"]
```

---

## 3. Technical Specifications

### 3.1 Dedicated `DiskCache` Configuration

Instantiate a dedicated `coil3.disk.DiskCache` inside [`ChapterCache.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/cache/ChapterCache.kt):

```kotlin
private val diskCache: DiskCache by lazy {
    DiskCache.Builder()
        .directory(cacheDir.toOkioPath())
        .maxSizeBytes(maxCacheSizeBytes)
        .cleanupCoroutineContext(Dispatchers.IO)
        .build()
}
```

- **Key Normalization**: Preserve `ChapterCache`'s SHA-256 / hex cache key sanitization so keys stay valid filesystem names.
- **Snapshot Lifecycle**: Always open and close `DiskCache.Snapshot` inside `use {}` blocks, or expose a safe stream/file handle wrapper so readers cannot read a file after eviction while the snapshot is closed.
- **Cancellation Safety**: Wrap editor writes in `try / catch`, always rethrow `CancellationException`, and call `editor.abort()` on any exception or cancellation before rethrowing.

### 3.2 Upgrade Path From Legacy `DiskLruCache`

Because chapter disk cache is ephemeral temporary data (never user downloads):

1. Check for a legacy `DiskLruCache` marker or version mismatch on first initialization of the new `ChapterCache`.
2. Delete stale `journal` / `*.0` files left by `com.jakewharton:disklrucache` once on background I/O (or move the new cache into a clean subdirectory `chapter_disk_cache_v2` and delete the legacy `chapter_disk_cache` folder asynchronously).
3. Ensure `DataStorageSettingsScreen` (`CacheType.ChapterDisk`) reports `diskCache.size` accurately and clears via `diskCache.clear()`.

### 3.3 Dependency Cleanup

Remove `disklrue = "com.jakewharton:disklrucache:2.0.2"` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and `implementation(libs.disklrue)` from [`app/build.gradle.kts`](../../../app/build.gradle.kts).

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Audit all callers of [`ChapterCache.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/cache/ChapterCache.kt) (`HttpPageLoader`, `DataStorageSettingsViewModel`, `AutoClearChapterCache` hooks).
- [ ] **Step 2**: Refactor `ChapterCache` to use a dedicated `coil3.disk.DiskCache` instance with Okio `FileSystem` and safe `Snapshot` / `Editor` resource management.
- [ ] **Step 3**: Add one-time asynchronous cleanup of the legacy `DiskLruCache` directory so upgraded devices do not leak orphaned cache space.
- [ ] **Step 4**: Remove `disklrue` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts).
- [ ] **Step 5**: Add unit tests covering cache put/get, LRU eviction at capacity, abort on `CancellationException`, `readableSize` reporting, and `clear()`.
