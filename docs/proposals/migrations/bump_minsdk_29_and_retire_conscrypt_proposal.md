# Technical Proposal: Bump `minSdk 26 -> 29` (Android 10+) & Retire `Conscrypt` and Pre-Q Shims

**Status:** Proposed / Gated on Phase 0 Telemetry Analysis  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Platform Baseline  
**Implementation State:** 🔴 Gated on Android 8/9 User Share Audit (`minSdkVersion = 26` Active Today)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`AndroidConfig.kt`](../../../buildSrc/src/main/kotlin/AndroidConfig.kt) sets `minSdkVersion = 26` (Android 8.0 Oreo). Because Android 8 and 9 lack native TLS 1.3 support, [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) bundles `conscrypt = "org.conscrypt:conscrypt-android:2.10.0"`, initialized during startup in [`App.kt`](../../../app/src/main/java/org/nekomanga/App.kt). The codebase also maintains `Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q` (API 29) and `P` (API 28) fallback branches for storage, display cutouts, dark mode, and notifications.
>
> **What This Proposal Adds:**
> This proposal defines a **telemetry-gated** plan to analyze active Android 8/9 (API 26–28) user share first, and—once below the agreed threshold—bump `minSdkVersion` to `29` (Android 10), drop `conscrypt-android`, and delete pre-Android 10 compatibility shims.

---

## 1. Executive Summary & Vision

Supporting Android 8 and 9 (released in 2017–2018) carries ongoing APK size, cold-startup, and code-maintenance costs—most visibly `org.conscrypt:conscrypt-android`, which ships native `.so` libraries solely to backport TLS 1.3 to API < 29. However, raising `minSdk` drops app updates for devices still on API 26–28, so the decision must be driven by real Firebase Analytics and Crashlytics user data rather than guesswork.

### The Objective
1. **Gate on Real Data (Phase 0)**: Measure the exact share of active Neko users on Android 8.0 (API 26), Android 8.1 (API 27), and Android 9 (API 28).
2. **Execute Cleanly When Ready (Phases 1–3)**: Bump `minSdk` to 29, remove `conscrypt-android`, and prune API < 29 code branches.

---

## 2. Phase 0: Mandatory Android 8/9 User Share Analysis Gate

Do **not** change `minSdkVersion` until Phase 0 completes:

1. **Query Telemetry**: Pull 30-day and 90-day active user breakdowns by Android OS version from Firebase Analytics / Crashlytics (API 26, API 27, API 28 vs. total active users).
2. **Check E-Ink / Tablet Skew**: Inspect device-model distribution within API 26–28 (older Android e-ink readers often lag on OS updates and may represent a disproportionate share of legacy API users).
3. **Decision Threshold**:
   - **Proceed**: Combined API 26–28 share is `< 1.5%` of 30-day active users (or `< 2%` with declining trend).
   - **Defer**: Combined share is `>= 2%`, or a notable e-ink user segment remains active. Re-evaluate every 6 months.
4. **User Communication**: If proceeding, announce the upcoming minimum Android 10 requirement in the final API 26-compatible release notes and Discord one release before bumping `minSdk`.

---

## 3. Technical Scope (Executed After Phase 0 Approval)

```mermaid
flowchart TD
    Gate{"Phase 0 Gate:\nAPI 26–28 Active Users < Threshold?"}
    Gate -->|No| Defer["Defer & Re-Evaluate in 6 Months"]
    Gate -->|Yes| Announce["Final API 26 Release Notice"]
    Announce --> Bump["Bump minSdkVersion = 29"]
    Bump --> Conscrypt["Remove org.conscrypt:conscrypt-android\n& App.kt Conscrypt Init"]
    Bump --> Shims["Remove SDK_INT < 29 Branches\n(DisplayCutout, MediaStore, DarkMode, TLS)"]
```

### 3.1 Retire `Conscrypt`
- Remove `Conscrypt` security provider registration from [`App.kt`](../../../app/src/main/java/org/nekomanga/App.kt).
- Remove `conscrypt = "org.conscrypt:conscrypt-android:2.10.0"` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and [`app/build.gradle.kts`](../../../app/build.gradle.kts).
- Native Android 10+ (API 29+) provides TLS 1.3 out of the box via the platform Conscrypt provider without bundling duplicate native `.so` binaries.

### 3.2 Remove Pre-API 29 Compatibility Shims
- Remove redundant `Build.VERSION.SDK_INT >= Build.VERSION_CODES.P` (28) and `>= Build.VERSION_CODES.Q` (29) checks across:
  - Display cutout handling in `ReaderActivity` (API 28+).
  - System dark-mode / `MODE_NIGHT_FOLLOW_SYSTEM` guards (API 29+).
  - `MediaStore` / scoped storage image-saving branches in `SaveImageNotifier` and `DiskUtil` (API 29+).
  - Legacy `BiometricPrompt` / fingerprint fallback branches where API 29+ simplifies crypto/authentication setup.
- Update README minimum Android requirement (`Android 8+` -> `Android 10+`).

---

## 4. Verification Plan

- [ ] **Step 0 (Gate)**: Record 30-day & 90-day API 26/27/28 active-user counts and device-model breakdown from Firebase Analytics/Crashlytics.
- [ ] **Step 1**: Bump `minSdkVersion` from `26` to `29` in [`AndroidConfig.kt`](../../../buildSrc/src/main/kotlin/AndroidConfig.kt).
- [ ] **Step 2**: Remove `conscrypt` from `App.kt`, `libs.versions.toml`, and `app/build.gradle.kts`.
- [ ] **Step 3**: Remove dead `SDK_INT < 29` branches flagged by Android Lint (`ObsoleteSdkInt`).
- [ ] **Step 4**: Verify TLS 1.3 connectivity (MangaDex, DoH, trackers, merged sources), compare APK size before/after removing `Conscrypt`, and run `./gradlew assembleRelease testDebugUnitTest lintDebug`.
