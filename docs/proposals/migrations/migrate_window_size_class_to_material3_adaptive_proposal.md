# Technical Proposal: Migrate `WindowSizeClass` to Material 3 Adaptive

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x UI & Compose Modernization  
**Implementation State:** 🟡 Ready for Migration (Used Across ~10+ Screens & `MainActivity.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) (line 16) declares `material3-windowsize = { module = "androidx.compose.material3:material3-window-size-class", version.ref = "compose_material3_version" }`.
> `androidx.compose.material3.windowsizeclass.WindowSizeClass` is passed down from [`app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt) (lines 18, 221: `calculateWindowSizeClass(this)`) to screens including `LicenseScreen.kt`, `SimilarScreen.kt`, `SettingsScreen.kt`, `AboutScreen.kt`, `MangaScreen.kt`, `DisplayScreen.kt`, `BrowseScreen.kt`, `StatsScreen.kt`, `SimpleStats.kt`, and `DetailedStats.kt`.
>
> **What This Proposal Adds:**
> This proposal migrates from the deprecated `material3-window-size-class` artifact to `androidx.compose.material3.adaptive` and `currentWindowAdaptiveInfo().windowSizeClass`.

---

## 1. Executive Summary & Vision

`androidx.compose.material3:material3-window-size-class` is being replaced by the `androidx.compose.material3.adaptive` library and `androidx.window.core.layout.WindowSizeClass`. Moving to `currentWindowAdaptiveInfo()` removes manual `calculateWindowSizeClass(activity)` plumbing and aligns Neko with current Compose adaptive layout standards.

### The Objective
Replace `material3-window-size-class` in [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) with `androidx.compose.material3.adaptive` and migrate all `WindowSizeClass` call sites to the new API.

### Key Highlights
1. **Modern Adaptive API**: Uses `currentWindowAdaptiveInfo().windowSizeClass` from `material3.adaptive`.
2. **Cleaner Previews**: Removes `WindowSizeClass.calculateFromSize(...)` calls from `@Preview` functions (such as `SimpleStats.kt:150, 182`).
3. **Future Ready**: Prepares Neko for posture-aware foldable and multi-pane adaptive layouts.

---

## 2. Migration Flow

```mermaid
flowchart LR
    Old["material3-window-size-class\ncalculateWindowSizeClass(this)"] --> New["material3.adaptive\ncurrentWindowAdaptiveInfo()"]
    New --> Screens["Update MainActivity &\n~10 Screen Composables"]
    Screens --> Remove["Remove material3-windowsize\nfrom compose.versions.toml"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Add Material 3 Adaptive Dependency
1. Add `androidx.compose.material3.adaptive:adaptive` to [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and `app/build.gradle.kts`.

### 3.2 Phase 2: Migrate `MainActivity` and Screen Parameters
1. Update `WindowSizeClass` imports from `androidx.compose.material3.windowsizeclass.WindowSizeClass` to `androidx.window.core.layout.WindowSizeClass`.
2. Replace `calculateWindowSizeClass(this)` in [`MainActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt) (line 221) with `currentWindowAdaptiveInfo().windowSizeClass`.
3. Update width/height class checks across `MangaScreen.kt`, `BrowseScreen.kt`, `SettingsScreen.kt`, `AboutScreen.kt`, `DisplayScreen.kt`, `SimilarScreen.kt`, `LicenseScreen.kt`, `StatsScreen.kt`, `SimpleStats.kt`, and `DetailedStats.kt`.

### 3.3 Phase 3: Remove Legacy Artifact
1. Remove `material3-windowsize` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) (line 16) and `app/build.gradle.kts`.

---

## 4. Rollback & Risks

- **Risk**: Breakpoint enums in `androidx.window.core.layout` differ slightly in naming from the old `material3.windowsizeclass` enums.
  - **Mitigation**: Map `Compact`/`Medium`/`Expanded` consistently using `windowWidthSizeClass` and `windowHeightSizeClass` checks.
- **Rollback**: Revert the dependency swap in [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and restore the old import paths.

---

## 5. Verification Checklist

- [ ] **Step 1**: Confirm zero `androidx.compose.material3.windowsizeclass` imports remain.
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew lintDebug`.
- [ ] **Step 3**: Run `./gradlew testDebugUnitTest`.
- [ ] **Step 4**: Verify phone (compact) and tablet (expanded) layouts render properly in Compose previews or an emulator.
