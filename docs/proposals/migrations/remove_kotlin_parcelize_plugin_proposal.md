# Technical Proposal: Validate & Remove `kotlin-parcelize` Plugin and Residual `@Parcelize` Classes

**Status:** Proposed / Gated on Phase 0 Validation  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Build & Domain Cleanliness  
**Implementation State:** 🔴 Gated on Usage Validation (3 Residual `@Parcelize` Files Found)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/kotlinx.versions.toml`](../../../gradle/kotlinx.versions.toml) declares the `kotlin-parcelize` compiler plugin (`org.jetbrains.kotlin.plugin.parcelize`). After migrating app routing to Navigation 3 (`@Serializable` routes per [Type-Safe App Navigation with AndroidX Navigation 3](../../adr/2025-11-11-navigation3-type-safe-routing.md)), only three files still carry `@Parcelize`:
> - [`MangaTag.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/source/model/MangaTag.kt) (`enum class MangaTag : Parcelable`)
> - [`SideNavAlignment.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/main/states/SideNavAlignment.kt) (`sealed class SideNavAlignment : Parcelable`)
> - [`SideNavMode.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/main/states/SideNavMode.kt) (`sealed class SideNavMode : Parcelable`)
>
> **What This Proposal Adds:**
> This proposal runs an explicit **Phase 0 Validation Gate** to confirm whether any `rememberSaveable`, `SavedStateHandle`, `Bundle`, or `Intent` still relies on `Parcelable` for these three types (or anywhere else in the repo), and—if safe—migrates them away from `Parcelable` and removes the `kotlin-parcelize` compiler plugin.

---

## 1. Executive Summary & Vision

Compiler plugins (`kotlin-parcelize`) add compilation overhead to every Kotlin compile task and couple plain Kotlin enums/sealed types to `android.os.Parcelable`, blocking future extraction into a pure JVM `:domain` module (see [Extract `:domain` and `:data` Modules from `:app`](modularize_domain_and_data_modules_proposal.md)).

### The Objective
Validate every runtime save-state and IPC dependency on the three `@Parcelize` classes, replace any remaining `Bundle`/`rememberSaveable` usage with primitive IDs or custom `Saver`s, and remove `kotlin-parcelize`.

---

## 2. Phase 0: Mandatory Validation Gate

Before removing `@Parcelize` or the Gradle plugin, verify every module (`app/`, `core/`, `constants/`, `baselineprofile/`):

1. **Search for All `@Parcelize` and `Parcelable` Usages**:
   - Confirm no other classes implement `Parcelable` via `@Parcelize` (note: `Intent.getParcelableExtraCompat<Uri>` uses framework `android.net.Uri`, which does not need `kotlin-parcelize`).
2. **Audit `rememberSaveable` & `SavedStateHandle` Call Sites**:
   - Check every `rememberSaveable` call holding `MangaTag`, `SideNavAlignment`, or `SideNavMode` (or collections of them).
   - Check every `Intent.putExtra(...)` / `Bundle.putParcelable(...)` call passing those three types.
3. **Check `MangaTag` Enum vs. `Serializable` / String ID**:
   - Kotlin `enum class` already implements `java.io.Serializable`, and `rememberSaveable` can store `MangaTag.uuid` or use a simple `Saver` (`listSaver` / `mapSaver`) with zero Android `Parcelable` dependency.
   - `SideNavAlignment` and `SideNavMode` already expose `toInt()` / `fromInt()` serializers for preferences—wrap them in an `Int` `Saver` if any `rememberSaveable` holds them.
4. **Go / No-Go Decision**:
   - **Proceed**: Zero unreplaceable Android IPC boundaries require `@Parcelize`.
   - **Defer**: If a third-party API strictly requires a generated `Parcelable` data class, document it and stop before removing the plugin.

---

## 3. Migration & Verification Plan

- [ ] **Step 0 (Gate)**: Complete the Phase 0 audit of `rememberSaveable`, `SavedStateHandle`, `Bundle`, and `Intent` across all modules.
- [ ] **Step 1**: Replace any `rememberSaveable` usages of `MangaTag`, `SideNavAlignment`, and `SideNavMode` with primitive IDs or explicit `Saver`s, and remove `@Parcelize` and `: Parcelable` from all three classes.
- [ ] **Step 2**: Remove `kotlin-parcelize` plugin application from [`app/build.gradle.kts`](../../../app/build.gradle.kts) and remove `parcelize` from [`gradle/kotlinx.versions.toml`](../../../gradle/kotlinx.versions.toml).
- [ ] **Step 3**: Verify process-death / configuration-change state restoration (rotation, Browse tag filter retention, Appearance side-nav settings) and run `./gradlew assembleDebug testDebugUnitTest lintDebug`.
