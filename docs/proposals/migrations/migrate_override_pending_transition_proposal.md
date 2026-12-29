# Technical Proposal: Migrate Deprecated `overridePendingTransition`

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Android API Modernization  
**Implementation State:** 🟡 Ready for Migration (Single Call Site in `SecureActivityDelegate.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt) (line 57) calls `activity.overridePendingTransition(0, 0)`.
> Android 14 (API 34) deprecated `Activity.overridePendingTransition(int, int)` in favor of `Activity.overrideActivityTransition(int, int, int)` and `ActivityOptions`.
>
> **What This Proposal Adds:**
> This proposal replaces the deprecated `overridePendingTransition(0, 0)` call with an API-guarded `overrideActivityTransition` call (or `ActivityOptions.makeCustomAnimation`) while keeping pre-API 34 behavior unchanged.

---

## 1. Executive Summary & Vision

`Activity.overridePendingTransition` is deprecated on Android 14+ and produces lint/compiler deprecation warnings. Keeping transition suppression clean prevents unexpected animations when the security lock screen opens or closes.

### The Objective
Migrate `activity.overridePendingTransition(0, 0)` in [`SecureActivityDelegate.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt) (line 57) to `overrideActivityTransition` on API 34+ with a clean fallback for older Android versions.

### Key Highlights
1. **Modern Android API**: Uses `OVERRIDE_TRANSITION_OPEN` / `OVERRIDE_TRANSITION_CLOSE` on API 34+.
2. **Backwards Compatible**: Preserves zero-animation behavior on Android versions below API 34.
3. **Minimal Scope**: Changes a single call site in one file.

---

## 2. Migration Flow

```mermaid
flowchart LR
    Old["activity.overridePendingTransition(0, 0)\n(SecureActivityDelegate.kt:57)"] --> Branch{"SDK_INT >= 34?"}
    Branch -->|Yes| NewAPI["activity.overrideActivityTransition(\nOVERRIDE_TRANSITION_OPEN/CLOSE, 0, 0)"]
    Branch -->|No| Legacy["@Suppress(DEPRECATION)\noverridePendingTransition(0, 0)"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Inspect Call Site Context
1. Inspect [`SecureActivityDelegate.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt) around line 57 to confirm whether the transition applies to activity open, close, or `startActivity`.
2. Check if passing `ActivityOptions.makeCustomAnimation(activity, 0, 0).toBundle()` to `startActivity` is simpler and avoids overriding the activity globally.

### 3.2 Phase 2: Replace Deprecated Call
1. On `Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` (API 34+), call `activity.overrideActivityTransition(...)` with `0, 0`.
2. On API levels below 34, keep the fallback call inside a small helper with `@Suppress("DEPRECATION")` so the rest of the class stays warning-free.

### 3.3 Phase 3: Test Lock Screen Transition
1. Test launching and dismissing the lock screen on both an API 34+ device/emulator and a pre-API 34 target.

---

## 4. Rollback & Risks

- **Risk**: Wrong transition type (`OPEN` vs `CLOSE`) could cause a brief flash when unlocking the app.
  - **Mitigation**: Verify on a physical device or emulator with app lock enabled.
- **Rollback**: Revert the single helper change in [`SecureActivityDelegate.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt).

---

## 5. Verification Checklist

- [ ] **Step 1**: Confirm zero unguarded `overridePendingTransition` calls remain in `app/src/main/java/`.
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew lintDebug`.
- [ ] **Step 3**: Run `./gradlew testDebugUnitTest`.
- [ ] **Step 4**: Verify no transition flicker occurs when app lock activates or unlocks.
