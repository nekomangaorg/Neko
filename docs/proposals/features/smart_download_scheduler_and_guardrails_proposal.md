# Technical Proposal: Smart Download Scheduler & Battery/Storage Guardrails

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Offline Reliability & Power Management  
**Implementation State:** 🟡 Partially Present Baseline (`downloadOnlyOverUnmetered()` and `DownloadJob` / `Downloader` exist; Charging, Battery, Storage Floor, and Quiet-Window Guardrails are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`DownloadSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DownloadSettingsScreen.kt) currently restricts downloads only by network type (`downloadOnlyOverUnmetered()`). Download execution runs through [`DownloadJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadJob.kt), [`DownloadManager.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadManager.kt), and [`Downloader.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt). Meanwhile, `LibraryPreferences.autoUpdateDeviceRestrictions()` already models charging constraints for library updates, but downloads do not check charging, low battery, or minimum free disk space.
>
> **What This Proposal Adds:**
> This proposal adds **Power, Storage, and Schedule Guardrails** to Neko's download pipeline: charging-only auto-downloads, automatic pause on low battery or low free storage, and an optional overnight/off-peak download window.

---

## 1. Executive Summary & Vision

Large batch downloads (such as downloading 50 chapters after a library update) can drain a phone's battery while commuting or fill the final gigabyte of device storage, causing Android OS instability and corrupted partial archives. Users want automatic downloads to respect device health automatically while still allowing manual "Download Now" overrides when needed.

### The Objective
Protect device battery and storage during background downloads by adding configurable WorkManager constraints and pre-chapter safety checks inside Neko's download pipeline.

### Key Highlights
1. **Charging-Only Auto-Downloads**: Optional constraint so background "Download new chapters" waits until the device is plugged in (manual taps can still bypass with a quick confirmation or immediate override).
2. **Low-Battery Auto-Pause**: Automatically pauses the active download queue when battery drops below a configurable threshold (default `15%`, while not charging) and resumes automatically once plugged in or charged.
3. **Minimum Free Storage Floor**: Checks available disk space on the configured storage volume (`StoragePreferences.baseStorageDirectory()`) before each chapter download; pauses cleanly with an actionable notification if free space falls below the threshold (for example, `500 MB`, `1 GB`, or `2 GB`).
4. **Off-Peak / Overnight Download Window**: Optional start/end hour window (for example, `23:00–07:00`) that defers scheduled automatic downloads until quiet hours using WorkManager initial delay.

---

## 2. Architectural Design

```mermaid
graph TD
    Prefs["Download Guardrail Preferences"] --> Evaluator[EvaluateDownloadGuardrailsUseCase]
    SysState["BatteryManager / StatFs / Clock"] --> Evaluator

    Evaluator -->|"Allow / Pause(Reason)"| Downloader[Downloader / DownloadJob]
    Prefs -->|"Constraints (Unmetered, Charging, BatteryNotLow)"| WorkMgr["WorkManager (DownloadJob)"]

    Downloader -->|"Paused: Low Storage / Low Battery"| Notifier[DownloadNotifier]
    Downloader -->|"Pause Banner + Override CTA"| DownloadScreen[DownloadScreen]
```

---

## 3. Domain & Preferences Specifications

### 3.1 New Preferences

Add preferences in [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt) (or a dedicated `DownloadPreferences` class):

- `downloadOnlyWhileCharging()` (`Boolean`, default `false` — applies to automatic downloads; optional sub-toggle for all downloads).
- `pauseDownloadsOnLowBattery()` (`Boolean`, default `true`) and `downloadLowBatteryThresholdPercent()` (`Int`, default `15`).
- `downloadMinFreeStorageMb()` (`Int`, default `512` MB; options: `Off (0)`, `512 MB`, `1 GB`, `2 GB`, `5 GB`).
- `downloadScheduleWindowEnabled()` (`Boolean`, default `false`), `downloadWindowStartHour()` (`Int`, default `23`), `downloadWindowEndHour()` (`Int`, default `7`).

### 3.2 Guardrail Evaluation (`EvaluateDownloadGuardrailsUseCase`)

```kotlin
package org.nekomanga.domain.download

import androidx.compose.runtime.Immutable

sealed interface DownloadGuardrailState {
    data object Allowed : DownloadGuardrailState

    @Immutable
    data class Paused(val reason: DownloadPauseReason) : DownloadGuardrailState
}

enum class DownloadPauseReason {
    LowBattery,
    NotCharging,
    LowStorage,
    OutsideScheduleWindow,
}
```

- **Pre-Chapter Check**: Before starting each chapter in [`Downloader.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt), call `evaluateDownloadGuardrailsUseCase(isManualQueue)`.
- **WorkManager Alignment**: Apply `Constraints.Builder().setRequiresCharging(...).setRequiresBatteryNotLow(...).setRequiresStorageNotLow(...)` and `setInitialDelay(...)` for scheduled automatic downloads in [`DownloadJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadJob.kt) so WorkManager wakes Neko automatically when conditions become true without busy polling.
- **Manual Override**: Allow users on [`DownloadScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt) to tap **Resume Anyway** for the current session (except on critically low storage `< 100 MB` to prevent filesystem corruption).

---

## 4. UI / UX Design Specifications

- **Settings Group ([`DownloadSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DownloadSettingsScreen.kt))**: Add a **Power & Storage Guardrails** `PreferenceGroup` with:
  - Switch: *Auto-download only while charging*
  - Switch + threshold picker: *Pause on low battery* (`10%`, `15%`, `20%`)
  - List preference: *Minimum free storage* (`Off`, `512 MB`, `1 GB`, `2 GB`, `5 GB`)
  - Switch + time range selector: *Schedule automatic downloads* (Start / End hour)
- **Download Queue Banner**: When paused by a guardrail, show an informative Material 3 status banner at the top of [`DownloadScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt) explaining why (for example, *"Paused — Free storage below 1 GB"*) with a **Manage Storage** or **Resume Once** action.
- **Notification Clarity**: Update `DownloadNotifier` to display a clear, non-error paused notification when a guardrail triggers so users know downloads did not fail due to network errors.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add guardrail preferences and implement `EvaluateDownloadGuardrailsUseCase` (with injectable `Clock`, battery provider, and free-space provider).
- [ ] **Step 2**: Wire WorkManager `Constraints` and quiet-window `initialDelay` calculation in [`DownloadJob.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/DownloadJob.kt).
- [ ] **Step 3**: Add pre-chapter guardrail check and clean pause state propagation in [`Downloader.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/download/Downloader.kt) and `DownloadNotifier`.
- [ ] **Step 4**: Add the **Power & Storage Guardrails** settings group in [`DownloadSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DownloadSettingsScreen.kt) and the paused banner in [`DownloadScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt).
- [ ] **Step 5**: Add unit tests for overnight wrap-around windows (e.g., `23:00 -> 07:00`), daytime windows (`09:00 -> 17:00`), battery charging bypass, low-storage floor, and manual override behavior.
