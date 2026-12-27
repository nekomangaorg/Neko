# Technical Proposal: Merged Source Health & Diagnostics Dashboard

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reliability & Diagnostics  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko manages MangaDex plus nine merged sources in [`SourceManager.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/source/SourceManager.kt) (WeebCentral, Comix, Atsumaru, Toonily, ProjectSuki, MangaBall, Kagane, Komga, and Suwayomi) and six tracking services in [`TrackManager.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/track/TrackManager.kt). Background repair logic exists for database integrity in [`LibraryRepairJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/jobs/library/LibraryRepairJob.kt), and tracker auth expiry is stored in [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt) (`trackAuthExpired`).
>
> **What This Proposal Adds:**
> Neko currently provides no unified way to verify whether merged sources, self-hosted servers, WAF cookies, or tracker sessions are healthy. Failures appear only when a user opens a manga or runs a library update. This proposal adds an on-demand **Source Health & Diagnostics Dashboard** with actionable recovery controls.

---

## 1. Executive Summary & Vision

Merged sources and self-hosted servers fail for different reasons: expired OAuth tokens, stale Cloudflare or WAF cookies, changed domains, or offline local hosts (Komga and Suwayomi). Users often cannot tell whether a missing update is caused by a network outage, expired credentials, or a broken merge URL.

### The Objective
This proposal adds a **Merged Source Health & Diagnostics Dashboard** reachable from Settings (Merge, Tracking, and Advanced screens). It tests configured sources and trackers in parallel, flags affected library titles, and offers direct recovery actions.

### Key Highlights
1. **Unified Health Probe**: Runs lightweight connectivity and authentication checks across MangaDex, active merge sources, and logged-in trackers.
2. **Broken Merge Audit**: Scans `merge_manga` records for invalid source IDs, unreachable URLs, or persistent chapter-sync errors.
3. **Structured Error Classification**: Distinguishes DNS/network offline, HTTP 401/403 auth expiry, WAF challenge required, HTTP 429 rate limits, and server 5xx failures.
4. **One-Tap Recovery**: Launches WebView cookie refresh, credential re-login dialogs, tracker OAuth re-authentication, or Manga Details relink flows directly from each diagnostic card.

---

## 2. Architectural Design

```mermaid
graph TD
    UI["SourceHealthScreen (Compose)"] --> VM[SourceHealthViewModel]
    VM --> UseCase[RunSourceHealthCheckUseCase]

    UseCase --> SourceProbe["SourceHealthProber (Semaphore Bounded)"]
    UseCase --> TrackerProbe["TrackerHealthProber"]
    UseCase --> MergeAudit["AuditMergedMangaUseCase"]

    SourceProbe --> SourceMgr[SourceManager]
    TrackerProbe --> TrackMgr[TrackManager]
    MergeAudit --> MergeRepo[MergeMangaRepository]

    SourceProbe --> ResultAgg["HealthCheckReport (Immutable UI State)"]
    TrackerProbe --> ResultAgg
    MergeAudit --> ResultAgg
    ResultAgg --> VM
```

---

## 3. Domain & Data Layer Specifications

### 3.1 Diagnostic Models

Create immutable domain models in `org.nekomanga.domain.diagnostics`:

```kotlin
package org.nekomanga.domain.diagnostics

import androidx.compose.runtime.Immutable

enum class HealthStatus {
    Healthy,
    Warning,
    AuthExpired,
    WafBlocked,
    Unreachable,
    NotConfigured,
}

enum class RecoveryActionType {
    None,
    OpenWebView,
    OpenLoginDialog,
    ReauthenticateTracker,
    OpenMergeSettings,
    OpenMangaDetails,
}

@Immutable
data class SourceHealthItem(
    val id: String,
    val name: String,
    val category: DiagnosticCategory,
    val status: HealthStatus,
    val latencyMs: Long? = null,
    val affectedMangaCount: Int = 0,
    val detailMessage: String? = null,
    val recoveryAction: RecoveryActionType = RecoveryActionType.None,
)

enum class DiagnosticCategory {
    PrimarySource,
    MergedSource,
    SelfHostedServer,
    Tracker,
}

@Immutable
data class BrokenMergeItem(
    val mangaId: Long,
    val mangaTitle: String,
    val mergeTypeName: String,
    val mergeUrl: String,
    val reason: HealthStatus,
)
```

### 3.2 Probing Rules & Rate-Limit Safety

- **Concurrency Cap**: Use a `Semaphore(permits = 3)` in `RunSourceHealthCheckUseCase` so probes do not saturate mobile networks or trigger rate limits.
- **Explicit User Trigger Only**: Never run health probes automatically on app startup. Run them only when the user opens the dashboard or taps **Run Checks**.
- **Per-Target Timeouts**: Cap each probe at 10 seconds with `withTimeoutOrNull`. Always rethrow `CancellationException` before logging failures with `TimberKt`.
- **Probe Strategy by Category**:
  - **MangaDex**: Lightweight `/ping` or auth check endpoint.
  - **Self-Hosted (Komga / Suwayomi)**: Check configured base URL and credentials using existing login/ping requests. Skip when URL is blank (`HealthStatus.NotConfigured`).
  - **Merged Web Sources**: Probe only sources that have at least one entry in `merge_manga` (plus optional "Check all sources" toggle). Classify HTTP 403/503 with Cloudflare markers as `WafBlocked`.
  - **Trackers**: Check `isLoggedIn`, `preferences.trackAuthExpired(service)`, and a lightweight token validity endpoint where available.

### 3.3 Optional Persistent Failure Telemetry (No Schema Change Required Initially)

Phase 1 runs live probes without changing `AppDatabase`. If future phases track repeated background update failures per `merge_manga` row, add a `last_error_code` and `last_error_at` column via a documented Room migration.

---

## 4. UI / UX Design Specifications

### 4.1 Entry Points
- Add a **Source Health & Diagnostics** entry in [`MergeSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/MergeSettingsScreen.kt), [`TrackingSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/TrackingSettingsScreen.kt), and [`AdvancedSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AdvancedSettingsScreen.kt).
- Register a type-safe Navigation 3 destination (`Screens.SourceHealth`) per [Type-Safe App Navigation with AndroidX Navigation 3](../../adr/2025-11-11-navigation3-type-safe-routing.md).

### 4.2 Dashboard Layout
- **Summary Header**: Shows last check timestamp, counts of healthy vs. failing targets, and a **Run All Checks** button.
- **Grouped Sections**:
  1. Primary & Self-Hosted Sources
  2. Active Merged Sources (showing how many library titles use each source)
  3. Connected Trackers
  4. Affected Manga (collapsible list of titles linked to failing sources)
- **Status Chips & Accessibility**: Pair color tokens from `MaterialTheme.colorScheme` (`primary`, `tertiary`, `error`) with distinct icons and `strings.xml` labels so status is clear without relying on color alone.
- **Action Buttons**:
  - `WafBlocked` -> **Open in WebView** to solve challenges manually and refresh cookies.
  - `AuthExpired` -> **Sign In Again** (reuses existing `LoginDialog` or tracker browser OAuth).
  - `BrokenMergeItem` -> Tap row to open Manga Details and relink or remove the merge.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Define `SourceHealthItem`, `HealthStatus`, and `RunSourceHealthCheckUseCase` with Injekt constructor defaults.
- [ ] **Step 2**: Implement probe adapters for `SourceManager` sources, `MergeMangaRepository` usage counts, and `TrackManager` services.
- [ ] **Step 3**: Build `SourceHealthViewModel` with hoisted `@Immutable` state and `collectAsStateWithLifecycle()`.
- [ ] **Step 4**: Build `SourceHealthScreen` using `Size`, `Gap`, and `MaterialTheme.colorScheme` tokens, and wire Navigation 3 entry points.
- [ ] **Step 5**: Add unit tests for error classification, timeout handling, semaphore concurrency limits, and `CancellationException` propagation.
