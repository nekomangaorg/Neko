# Technical Proposal: Remove Legacy View-Based `me.saket.cascade:cascade` Popup Dependency

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Dependency Hygiene  
**Implementation State:** 🔴 Completely New Migration (2 Legacy View Helper Files: `Cascade.kt` & `ViewExtensions.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) declares **two** Cascade artifacts:
> - `cascade-compose` (`me.saket.cascade:cascade-compose`), actively used by Compose dropdowns (`DropdownMenu.kt`, `SimpleDropdownMenu.kt`).
> - `cascade` (`me.saket.cascade:cascade`), the legacy Android View `CascadePopupMenu`, referenced only in [`Cascade.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/widget/Cascade.kt) and [`ViewExtensions.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/view/ViewExtensions.kt) (`View.popupMenu`).
>
> **What This Proposal Adds:**
> This proposal audits any remaining callers of `View.popupMenu` / `cascadeMenuStyler`, migrates or deletes dead View popup helpers, and removes the View-based `me.saket.cascade:cascade` dependency while keeping `cascade-compose` untouched.

---

## 1. Executive Summary & Vision

Neko has already migrated its menus to Compose (`CascadeDropdownMenu`). Keeping the View-based `me.saket.cascade:cascade` artifact alongside `cascade-compose` carries legacy `RecyclerView`-backed Android View popup code and unused XML icon dependencies (such as `ic_blank_24dp` and `ic_check_24dp` noted in [`docs/reference/vector_icons.md`](../../reference/vector_icons.md)).

### The Objective
Remove all remaining usages of `CascadePopupMenu`, delete [`Cascade.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/widget/Cascade.kt) and `View.popupMenu`, and drop `me.saket.cascade:cascade` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts).

---

## 2. Migration Steps

1. **Audit Call Sites**: Search for every caller of `popupMenu` and `cascadeMenuStyler` across `app/src/main/java/`.
2. **Migrate or Delete**:
   - If zero live callers exist, delete [`Cascade.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/widget/Cascade.kt) and remove `View.popupMenu` from [`ViewExtensions.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/view/ViewExtensions.kt).
   - If any live View caller remains (for example, inside `ReaderActivity`), replace it with Neko's existing Compose `SimpleDropdownMenu` / `DropdownMenu` component.
3. **Prune Orphaned Drawables**: Check `ic_blank_24dp` and `ic_check_24dp` in [`docs/reference/vector_icons.md`](../../reference/vector_icons.md) and remove them if no other View/XML references remain.
4. **Remove Dependency**: Delete `cascade` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts), leaving `cascade-compose` intact.

---

## 3. Verification Plan

- [ ] **Step 1**: Verify zero references to `me.saket.cascade.CascadePopupMenu` remain in the repository.
- [ ] **Step 2**: Run `./gradlew assembleDebug testDebugUnitTest lintDebug`.
- [ ] **Step 3**: Update [`docs/reference/vector_icons.md`](../../reference/vector_icons.md) if any legacy popup icons were retired.
