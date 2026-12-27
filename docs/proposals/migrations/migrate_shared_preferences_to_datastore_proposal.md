# Technical Proposal: Migrate `SharedPreferences` (`AndroidPreferenceStore`) to Jetpack DataStore

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Core Infrastructure Modernization  
**Implementation State:** 🔴 Completely New Migration (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko abstracts preferences behind [`PreferenceStore.kt`](../../../core/src/main/kotlin/tachiyomi/core/preference/PreferenceStore.kt) and [`Preference.kt`](../../../core/src/main/kotlin/tachiyomi/core/preference/Preference.kt) in `:core`. The sole concrete implementation, [`AndroidPreferenceStore.kt`](../../../core/src/main/kotlin/tachiyomi/core/preference/AndroidPreferenceStore.kt) and [`AndroidPreference.kt`](../../../core/src/main/kotlin/tachiyomi/core/preference/AndroidPreference.kt), wraps blocking `SharedPreferences` via `androidx.preference:preference-ktx` (`PreferenceManager.getDefaultSharedPreferences`).
>
> **What This Proposal Adds:**
> This proposal replaces the `SharedPreferences` backend with Jetpack DataStore (`androidx.datastore:datastore-preferences`) behind the existing `PreferenceStore` abstraction, eliminating main-thread disk I/O and `apply()` ANR hazards while migrating all existing user keys automatically with zero data loss.

---

## 1. Executive Summary & Motivation

`SharedPreferences` carries structural reliability and performance risks on modern Android:

1. **Main-Thread Blocking & ANRs**: First access parses XML synchronously on the calling thread, and `SharedPreferences.Editor.apply()` queues `fsync` work that blocks `Activity.onStop()` on the main thread.
2. **No Atomic Writes or Corruption Recovery**: A crash during an XML write can truncate or corrupt the preference file without built-in recovery.
3. **Manual Listener Bridging**: `AndroidPreferenceStore` manually bridges `OnSharedPreferenceChangeListener` into Kotlin `Flow` via `callbackFlow`.
4. **Legacy Dependency**: Keeping `PreferenceManager` requires bundling `androidx.preference:preference-ktx` even though Neko uses 100% Compose settings screens.

### The Objective
Implement `DataStorePreferenceStore` in `:core` using Jetpack DataStore with automatic `SharedPreferencesMigration`, an in-memory `StateFlow` snapshot cache for synchronous `.get()` compatibility, and a clean path to retire `androidx.preference:preference-ktx`.

---

## 2. Architectural Design

```mermaid
graph TD
    Callers["PreferencesHelper / ReaderPreferences / LibraryPreferences / UI"] --> PrefIface["PreferenceStore & Preference<T>"]
    PrefIface --> DSStore[DataStorePreferenceStore]

    DSStore -->|"Warm StateFlow<Preferences> Snapshot"| MemCache["In-Memory Snapshot (Non-Blocking .get())"]
    DSStore -->|"Async edit{} on Dispatchers.IO"| DataStore["Jetpack DataStore (preferences_pb)"]
    OldPrefs["Legacy SharedPreferences XML"] -->|"One-Time SharedPreferencesMigration"| DataStore
    DSStore -->|"ReplaceFileCorruptionHandler"| Fallback["Safe Empty Preferences + TimberKt Log"]
```

---

## 3. Technical Specifications

### 3.1 Version Catalog Additions

Add Jetpack DataStore to [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml):

- `datastore-preferences = { module = "androidx.datastore:datastore-preferences", version.ref = "datastore_version" }`

### 3.2 Zero-Data-Loss Key Migration

Configure `PreferenceDataStoreFactory.create(...)` with AndroidX's built-in `SharedPreferencesMigration`:

```kotlin
PreferenceDataStoreFactory.create(
    corruptionHandler =
        ReplaceFileCorruptionHandler { exception ->
            TimberKt.e(exception) { "Corrupted preferences DataStore; resetting to defaults" }
            emptyPreferences()
        },
    migrations =
        listOf(
            SharedPreferencesMigration(
                context = context,
                sharedPreferencesName = "${context.packageName}_preferences",
            ),
        ),
    scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    produceFile = { context.preferencesDataStoreFile("neko_preferences") },
)
```

- Every existing preference key (including `PreferencesHelper`, `ReaderPreferences`, `LibraryPreferences`, `MangaDetailsPreferences`, `MangaDexPreferences`, `StoragePreferences`, `SecurityPreferences`, and `NetworkPreferences`) migrates automatically on first launch after upgrade.
- `SharedPreferencesMigration` removes migrated keys from the legacy XML file only after DataStore commits them atomically.

### 3.3 Handling Synchronous `Preference<T>.get()` Safely

Neko has hundreds of synchronous `pref.get()` call sites across ViewModels, reader configs, and background workers. Converting every call site to `suspend` in one PR is high-risk.

To migrate incrementally without blocking UI frames:

1. **Snapshot `StateFlow` Cache**: `DataStorePreferenceStore` exposes `private val snapshot: StateFlow<Preferences>` backed by `dataStore.data.stateIn(scope, SharingStarted.Eagerly, ...)` and an initial one-time readiness latch (`awaitReady()`).
2. **Startup Warm-Up**: Trigger DataStore initialization early in `App.onCreate()` on `Dispatchers.IO`.
3. **Reads (`get()`)**: Read directly from `snapshot.value` (lock-free memory read after warm-up). If called before initial emission completes during cold startup, await the first emission once rather than hitting disk on every read.
4. **Writes (`set(value)` / `delete()`)**: Update the in-memory state optimistically or dispatch `dataStore.edit { ... }` sequentially on the DataStore scope so rapid sequential writes preserve strict ordering.
5. **Reactive Streams (`changes()` / `stateIn()`)**: Map directly from `dataStore.data.map { ... }.distinctUntilChanged()`, eliminating `SharedPreferences.OnSharedPreferenceChangeListener` overhead.

### 3.4 Key Compatibility Edge Cases

Audit all `PreferenceStore` types before switching:

- `String`, `Long`, `Int`, `Float`, `Boolean`, `Set<String>` map 1:1 to `Preferences.Key<T>` in DataStore.
- Verify `getObjectFromInt` and `getEnum` helpers in `PreferenceStore.kt` work identically over DataStore's `Int` and `String` keys.
- Verify `Preference.isAppState()` and `Preference.isPrivate()` key prefixes remain untouched.
- Audit any direct `context.getSharedPreferences(...)` calls outside `AndroidPreferenceStore` (such as ACRA/Firebase/WorkManager/tracker auth) and keep third-party library preference files isolated from Neko's `SharedPreferencesMigration`.

---

## 4. Phased Rollout Plan

- [ ] **Phase 1**: Add `androidx.datastore:datastore-preferences` to [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) and implement `DataStorePreferenceStore` and `DataStorePreference` in `:core` alongside `AndroidPreferenceStore`.
- [ ] **Phase 2**: Write Robolectric + `runTest` unit tests verifying `SharedPreferencesMigration` across all primitive types, `StringSet`, enums, corruption recovery, concurrent writes, and `changes()` emission.
- [ ] **Phase 3**: Wire `DataStorePreferenceStore` in `AppModule` (Injekt) behind a clean swap of `PreferenceStore`, keeping all preference keys identical.
- [ ] **Phase 4**: Audit and remove `AndroidPreferenceStore`, `AndroidPreference`, and `androidx.preference:preference-ktx` once production telemetry confirms clean migration.
- [ ] **Phase 5 (Optional Follow-Up)**: Gradually migrate hot-path `pref.get()` calls in ViewModels and Composables to `changes()` / `collectAsStateWithLifecycle()`.
