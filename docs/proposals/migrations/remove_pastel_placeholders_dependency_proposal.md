# Technical Proposal: Replace `pastelPlaceholders` with an Owned Compose Cover Placeholder Helper

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Dependency Hygiene  
**Implementation State:** 🔴 Completely New Migration (3 Consumer Files: `MangaCover.kt`, `ArtworkSheet.kt`, `MergeSheet.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) includes `pastelplaceholders = "com.github.zedlabs:pastelPlaceholders:1.0.4"` via JitPack, wired in [`app/build.gradle.kts`](../../../app/build.gradle.kts). Only three files call `Pastel.getColorLight()`:
> - `org.nekomanga.presentation.components.MangaCover.kt`
> - `org.nekomanga.presentation.components.sheets.ArtworkSheet.kt`
> - `org.nekomanga.presentation.components.sheets.MergeSheet.kt`
>
> **What This Proposal Adds:**
> This proposal replaces `com.github.zedlabs:pastelPlaceholders:1.0.4` with a tiny, theme-aware owned placeholder palette helper in `org.nekomanga.presentation.theme` and eliminates a JitPack dependency.

---

## 1. Executive Summary & Vision

Pulling in an external JitPack library solely to pick a random pastel color resource for cover placeholders adds JitPack resolution latency, XML color resource bloat, and poor dark-mode contrast (since `Pastel.getColorLight()` always emits bright light-mode colors even in dark or AMOLED themes).

### The Objective
Replace all three `Pastel.getColorLight()` call sites with an owned Compose-native placeholder color helper (`rememberCoverPlaceholderColor()` using theme-aware Material 3 surface containers or soft dark/light pastel palettes) and remove `libs.pastelplaceholders`.

---

## 2. Technical Specifications

1. Create `org.nekomanga.presentation.components.CoverPlaceholderPalette.kt`:
   - Provide a small list of light-mode and dark-mode harmonized `Color` values (or derive from `MaterialTheme.colorScheme.surfaceContainerHigh` / `secondaryContainer` / `tertiaryContainer`).
   - Optionally accept a stable `key: String` (for example, manga URL or cover URL) so each manga renders a deterministic placeholder color across recompositions instead of flashing random colors.
2. Update `MangaCover.kt`, `ArtworkSheet.kt`, and `MergeSheet.kt` to use `ColorPainter(rememberCoverPlaceholderColor(...))`.
3. Remove `pastelplaceholders` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and `implementation(libs.pastelplaceholders)` from [`app/build.gradle.kts`](../../../app/build.gradle.kts).

---

## 3. Verification Plan

- [ ] **Step 1**: Implement `CoverPlaceholderPalette.kt` with light and dark theme previews.
- [ ] **Step 2**: Replace `Pastel.getColorLight()` in `MangaCover.kt`, `ArtworkSheet.kt`, and `MergeSheet.kt`.
- [ ] **Step 3**: Remove `pastelplaceholders` from version catalog and `app/build.gradle.kts`.
- [ ] **Step 4**: Verify cover loading placeholders in both Light and Dark themes and run `./gradlew assembleDebug testDebugUnitTest`.
