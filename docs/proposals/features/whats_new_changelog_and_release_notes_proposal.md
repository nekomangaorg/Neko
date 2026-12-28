# Technical Proposal: In-App "What's New" Changelog Sheet & Release Notes Viewer

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Release & Discovery Polish  
**Implementation State:** 🟡 Partially Present Baseline (`GithubRelease.kt`, `AppUpdateChecker.kt`, `lastVersionCode()`, and `markdown-m3` exist; Post-Update Sheet & Release History Viewer are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko already fetches GitHub release notes via [`GithubRelease.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/updater/GithubRelease.kt) and [`AppUpdateChecker.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt), tracks the previously launched version in [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt) (`lastVersionCode()`), and bundles `com.mikepenz:multiplatform-markdown-renderer-m3` in [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml). However, after upgrading Neko, users receive no in-app summary of new features or fixes, and [`AboutScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/AboutScreen.kt) has no browsable release-notes history screen.
>
> **What This Proposal Adds:**
> This proposal adds (1) a one-time Material 3 Markdown **"What's New"** bottom sheet shown after an upgrade, and (2) an in-app **Release Notes** history screen accessible from About.

---

## 1. Executive Summary & Vision

Many Neko updates introduce helpful reader settings, merge fixes, or UI improvements that users never discover because they install updates via automatic updater or Obtainium without reading GitHub releases. Rendering release notes directly inside Neko—using the Markdown renderer already bundled in the app—closes that visibility gap cleanly.

### The Objective
Present clear, non-intrusive Markdown release notes automatically once per upgrade (skipping brand-new installs) and provide an on-demand release history viewer in [`AboutScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/AboutScreen.kt).

### Key Highlights
1. **Upgrade-Only Trigger**: Detects `previousVersionCode in 1 until currentVersionCode` on app startup (never interrupts fresh onboarding installs).
2. **Offline-Safe Release Caching**: Caches fetched release Markdown in preferences/cache when `AppUpdateChecker` runs, or fetches the matching tag (`v<versionName>`) lazily with graceful silent fallback if offline.
3. **Rich Material 3 Markdown**: Renders headings, bullet lists, and clickable PR/issue links using Neko's existing `multiplatform-markdown-renderer-m3`.
4. **Release History Browser**: Lets users view recent past releases in [`AboutScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/AboutScreen.kt) via a new **What's New / Release Notes** row.

---

## 2. Architectural Design

```mermaid
graph TD
    Startup[MainActivityViewModel Startup] --> CheckUC[CheckWhatsNewChangelogUseCase]
    CheckUC --> Prefs["PreferencesHelper (lastSeenChangelogVersionCode)"]
    CheckUC --> Repo[ReleaseNotesRepository]
    Repo -->|"Cached JSON / GitHub Releases API"| GitHub[GithubService]

    CheckUC -->|"WhatsNewUiState (Show once)"| MainScreen[MainScreen -> WhatsNewSheet]
    AboutScreen[AboutScreen] -->|"Release Notes Row"| ReleaseScreen[ReleaseNotesScreen]
    ReleaseScreen --> Repo
```

---

## 3. Domain & Data Specifications

### 3.1 Preference Key & Version Guard

Add `lastSeenChangelogVersionCode()` (`Int`, default `0`) to [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt):

- On fresh install (when `hasShownOnboarding == false` or `lastVersionCode == 0`), initialize `lastSeenChangelogVersionCode = BuildConfig.VERSION_CODE` so new users never see an upgrade popup right after onboarding.
- On upgrade (`lastSeenChangelogVersionCode in 1 until BuildConfig.VERSION_CODE`), query `ReleaseNotesRepository.getReleaseForTag(BuildConfig.VERSION_NAME)` on `Dispatchers.IO`.
- If a release body is available (from cache or network within a 3-second budget), emit `WhatsNewSheetState`; mark `lastSeenChangelogVersionCode = BuildConfig.VERSION_CODE` upon dismissal.
- If offline or GitHub rate-limited, fail silently without blocking startup and log via `TimberKt`.

### 3.2 Immutable UI Models

```kotlin
package org.nekomanga.domain.about

import androidx.compose.runtime.Immutable

@Immutable
data class ReleaseNoteItem(
    val versionTag: String,
    val title: String,
    val publishedDateText: String,
    val bodyMarkdown: String,
    val htmlUrl: String,
    val isCurrentVersion: Boolean = false,
)
```

- Reuse Neko's Sandwich + `kotlin-result` error pipeline per [Typed Network Error Pipeline with Sandwich and kotlin-result](../../adr/2022-09-15-sandwich-kotlin-result-network-errors.md).
- Cache the last 10 GitHub releases locally (lightweight JSON file in cache dir with 24-hour TTL) so opening **Release Notes** in About is instant and works offline.

---

## 4. UI / UX Design Specifications

- **Post-Update Bottom Sheet (`WhatsNewSheet`)**:
  - Compact header: Neko icon, *"What's New in Neko v3.x"*, and published date.
  - Scrollable Markdown body rendered with `Markdown(...)` (`multiplatform-markdown-renderer-m3`) using `MaterialTheme.colorScheme` and `Size`/`Gap` spacing.
  - Footer buttons: **View on GitHub** (`TextButton`) and **Got it** (`Button`).
- **About Screen Integration ([`AboutScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/AboutScreen.kt))**:
  - Add a **What's New** row opening a Navigation 3 `Screens.ReleaseNotes` screen displaying expandable cards for recent releases with a highlighted `Current` badge on the installed version.
- **No Spam on Debug Builds**: Skip auto-popup on `BuildConfig.DEBUG` unless triggered manually from About or Debug Settings.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Extend `GithubService` / `ReleaseNotesRepository` to fetch and cache recent GitHub releases using Sandwich + `kotlin-result`.
- [ ] **Step 2**: Implement `CheckWhatsNewChangelogUseCase` and add `lastSeenChangelogVersionCode()` preference.
- [ ] **Step 3**: Build stateless `WhatsNewSheet` and `ReleaseNotesScreen` composables with `multiplatform-markdown-renderer-m3` and `@Preview` annotations.
- [ ] **Step 4**: Wire post-upgrade check into `MainActivityViewModel` / `MainScreen` and add the **What's New** entry in `AboutScreen` (Navigation 3 route).
- [ ] **Step 5**: Add unit tests covering fresh-install suppression, upgrade trigger, dismiss persistence, offline silent fallback, and cache TTL expiration.
