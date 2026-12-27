# Technical Proposal: Remove Compose Material 2 & Unused Legacy View Dependencies

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Build & UI Modernization  
**Implementation State:** 🟡 Partially Present Baseline (UI is Material 3 Compose; Residual M2 Imports and Unused Legacy Dependencies Remain)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko already uses Jetpack Compose Material 3 across its screens and has removed legacy XML screen layouts. However, [`app/build.gradle.kts`](../../../app/build.gradle.kts), [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml), [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml), and [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) still bundle several legacy libraries:
> - **Compose Material 2** (`androidx.compose.material:material`), imported in ~13 files (`Icon`, `Text`, `LocalContentAlpha`, `ripple`, `LocalRippleTheme`, `RippleAlpha`) plus `-opt-in=androidx.compose.material.ExperimentalMaterialApi`.
> - **`accompanist-drawablepainter`**, used in only 2 files (`FeedPage.kt` and `InformationBlock.kt`).
> - **`androidx.constraintlayout:constraintlayout`**, used in only 1 file ([`ReaderNavView.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderNavView.kt)).
> - **`org.isomorphism:token-bucket`** and **`guava-fix`**, used in only 1 file ([`NamiComiHandler.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/source/online/handlers/external/NamiComiHandler.kt)).
> - **Zero-usage legacy dependencies** still declared in bundles: `fast-adapter`, `fast-adapter-binding`, `flex-box`, `cardview`, `recyclerview`, `play-services-gcm`, and `tachi-directional-view-pager`.
>
> **What This Proposal Adds:**
> This proposal removes every unused legacy dependency and migrates the remaining isolated Material 2, Accompanist, ConstraintLayout, and TokenBucket call sites to native Material 3, Compose, and Kotlin coroutines.

---

## 1. Executive Summary & Vision

Carrying Material 2 alongside Material 3 increases dependency resolution cost, bloats the classpath, causes accidental M2 `Icon`/`Text` auto-imports that ignore Material 3 `LocalContentColor`, and keeps deprecated ripple APIs alive. Meanwhile, unused View-era libraries (`FastAdapter`, `Flexbox`, `CardView`, `RecyclerView`, `DirectionalViewPager`, `play-services-gcm`) add transitive dependencies and R8 processing overhead with zero runtime benefit.

### The Objective
Eliminate all Compose Material 2 and legacy View dependencies so Neko compiles cleanly on pure Material 3, standard Jetpack Compose, and Kotlin-native rate limiting.

### Key Highlights
1. **Zero Material 2 APIs**: Replaces all remaining `androidx.compose.material.*` UI and ripple imports with `androidx.compose.material3.*` (`LocalContentColor`, `ripple()`, `RippleConfiguration`).
2. **Dead Dependency Removal**: Strips `fastadapter`, `flexbox`, `cardview`, `recyclerview`, `play-services-gcm`, and `tachi-directional-view-pager` from version catalogs and `app/build.gradle.kts`.
3. **Single-Call-Site Cleanups**: Replaces `accompanist-drawablepainter` (2 usages), `ConstraintLayout` in `ReaderNavView` (1 usage), and `org.isomorphism:token-bucket` + `guava-fix` in `NamiComiHandler` (1 usage).
4. **Smaller Builds & Fewer Wrong Imports**: Prevents IDE auto-import of M2 `Icon` or `Text` and shortens clean/R8 build times.

---

## 2. Dependency Removal & Replacement Plan

```mermaid
flowchart LR
    subgraph M2["Compose Material 2 (~13 files)"]
        M2UI["material.Icon / Text / LocalContentAlpha"] --> M3UI["material3.Icon / Text / LocalContentColor"]
        M2Ripple["material.ripple / LocalRippleTheme"] --> M3Ripple["material3.ripple / RippleConfiguration"]
    end

    subgraph SingleUse["Isolated Legacy Usages"]
        Accomp["accompanist-drawablepainter (2 files)"] --> CoilPainter["Coil 3 / Custom DrawablePainter"]
        CL["ConstraintLayout in ReaderNavView (1 file)"] --> FrameOrCompose["Compose Overlay / FrameLayout"]
        TB["token-bucket + guava-fix (1 file)"] --> CoreRL["core RateLimitInterceptor"]
    end

    subgraph Dead["Unused Dependencies (0 usages)"]
        DeadLibs["fastadapter, flexbox, cardview,\nrecyclerview, play-services-gcm,\ntachi-directional-view-pager"] --> Removed["Delete from Catalogs & build.gradle.kts"]
    end
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Prune Zero-Usage Dependencies

Audit each artifact with full-repo search (`app/`, `core/`, `constants/`, `baselineprofile/`) and remove from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml), [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml), and [`app/build.gradle.kts`](../../../app/build.gradle.kts):

| Artifact | Catalog | Current Usages | Action |
| :--- | :--- | :---: | :--- |
| `fast-adapter`, `fast-adapter-binding` | `libs.versions.toml` | 0 | Remove library entries and `fastadapter` bundle |
| `flex-box` | `libs.versions.toml` | 0 | Remove from `google` bundle |
| `play-services` (`play-services-gcm`) | `libs.versions.toml` | 0 | Remove from `google` bundle |
| `tachi-directional-view-pager` | `libs.versions.toml` | 0 | Remove from `tachiyomi` bundle |
| `cardview`, `recyclerview` | `androidx.versions.toml` | 0 | Remove from `androidx` bundle |

### 3.2 Phase 2: Migrate Compose Material 2 to Material 3

1. Replace `androidx.compose.material.Icon` and `androidx.compose.material.Text` imports with `androidx.compose.material3.Icon` and `androidx.compose.material3.Text` across:
   - `ChapterHeader.kt`, `BrowseHomePage.kt`, `TrackingDateSheet.kt`, `TrackingSearchSheet.kt`, `ColumnHeader.kt`, `SortRow.kt`, `ColumnFooter.kt`.
2. Replace `androidx.compose.material.LocalContentAlpha` in `SearchTopAppBar.kt` with `LocalContentColor.current.copy(alpha = ...)`.
3. Replace deprecated `androidx.compose.material.ripple`, `LocalRippleTheme`, and `RippleAlpha` in `ToolTipComponents.kt`, `RemoveFilterDialog.kt`, and `NekoColors.kt` with Material 3 `ripple()` and `LocalRippleConfiguration` / `RippleConfiguration`.
4. Remove `androidx.compose.material:material` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) (`compose` bundle) and delete `-opt-in=androidx.compose.material.ExperimentalMaterialApi` from [`app/build.gradle.kts`](../../../app/build.gradle.kts).

Note: `material-icons-core` and `material-icons-extended` are tracked separately in [Replace `material-icons-extended` with Static Vector Drawables](replace_material_icons_extended_proposal.md).

### 3.3 Phase 3: Remove Remaining Isolated Libraries

1. **`accompanist-drawablepainter` (2 usages)**: Replace `rememberDrawablePainter` in `FeedPage.kt` and `InformationBlock.kt` with `AsyncImage` / Coil 3 `rememberAsyncImagePainter` or a tiny internal `DrawablePainter` wrapper, then remove `compose.bundles.accompanist`.
2. **`token-bucket` + `guava-fix` (1 usage)**: Replace `org.isomorphism.util.TokenBuckets` in [`NamiComiHandler.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/source/online/handlers/external/NamiComiHandler.kt) with Neko's existing `RateLimitInterceptor` / `SpecificHostRateLimitInterceptor` in `:core`, then remove `tokenbucket` and `guava-fix`.
3. **`constraintlayout` (1 usage)**: Replace `ConstraintLayout` in [`ReaderNavView.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderNavView.kt) with a simple Compose overlay or `FrameLayout`, then remove `constraintlayout` from `androidx.versions.toml`.

---

## 4. Verification Plan

- [ ] **Step 1**: Run `./gradlew assembleDebug assembleRelease` (or R8 verification) after each phase to confirm no hidden transitive dependencies break compilation or ProGuard rules.
- [ ] **Step 2**: Run `./gradlew testDebugUnitTest` and `./gradlew lintDebug`.
- [ ] **Step 3**: Visually verify ripple feedback, `SearchTopAppBar` tinting, `ReaderNavView` navigation overlay, `FeedPage` / `InformationBlock` drawables, and `NamiComiHandler` rate limiting.
- [ ] **Step 4**: Compare release APK size and clean build time before and after removal.
