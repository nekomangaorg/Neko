# Technical Proposal: Migrate Compose-Only `AppCompatActivity` Subclasses to `ComponentActivity` & Edge-to-Edge

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Android & Compose Modernization  
**Implementation State:** 🔴 Completely New Migration (All Activities Currently Extend `AppCompatActivity`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko's activity hierarchy extends `AppCompatActivity` across [`BaseMainActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/base/activity/BaseMainActivity.kt), [`BaseThemedActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/base/activity/BaseThemedActivity.kt), [`WebViewActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/webview/WebViewActivity.kt), [`CrashActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/crash/CrashActivity.kt), `MainActivity`, `ReaderActivity`, `BiometricActivity`, and the OAuth login activities. Theme toggles still rely on `AppCompatDelegate.setDefaultNightMode(...)` and trigger activity recreation (`OnboardingEvent.RecreateActivity`).
>
> **What This Proposal Adds:**
> This proposal migrates Compose-only activities to `ComponentActivity` (or `FragmentActivity` strictly where `BiometricPrompt` requires it), adopts `enableEdgeToEdge()`, and replaces `AppCompatDelegate` activity-recreation theme switching with reactive Compose `NekoTheme` state.

---

## 1. Executive Summary & Vision

`AppCompatActivity` exists primarily to backport XML `ActionBar`, `Theme.AppCompat` inflation, and legacy `AppCompatDelegate` night-mode switching. Because Neko renders its UI with Jetpack Compose, carrying `AppCompatActivity` everywhere forces unnecessary `Activity.recreate()` flashes whenever a user switches light/dark mode and duplicates system-bar inset handling alongside modern Android 15–17 edge-to-edge rules.

### The Objective
Move Compose-only activities onto `ComponentActivity` with standard `enableEdgeToEdge()` system bar styling and reactive dark-theme updates—keeping `FragmentActivity` only where AndroidX `BiometricPrompt` requires a `FragmentActivity` host.

---

## 2. Activity Classification & Migration Targets

```mermaid
flowchart LR
    subgraph ComponentTarget["Migrate to ComponentActivity"]
        Crash[CrashActivity]
        WebView[WebViewActivity]
        OAuth[OAuthCallbackActivity]
    end

    subgraph FragmentTarget["Keep FragmentActivity (BiometricPrompt)"]
        Main[MainActivity]
        Reader[ReaderActivity]
        Bio[BiometricActivity]
    end

    Theme["Reactive Compose Night Mode\n(No Activity.recreate())"] --> Main
    Theme --> Reader
    Theme --> WebView
```

| Activity | Current Superclass | Target Superclass | Reason |
| :--- | :--- | :--- | :--- |
| [`CrashActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/crash/CrashActivity.kt) | `AppCompatActivity` | `ComponentActivity` | Pure Compose UI |
| [`WebViewActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/webview/WebViewActivity.kt) | `AppCompatActivity` | `ComponentActivity` | Pure Compose + `WebViewScreen` |
| OAuth Login / Callback Activity | `BaseThemedActivity` (`AppCompatActivity`) | `ComponentActivity` | No UI chrome / redirects only |
| `MainActivity` & `ReaderActivity` & `BiometricActivity` | `AppCompatActivity` | `FragmentActivity` | Required by `androidx.biometric.BiometricPrompt` |

---

## 3. Technical Specifications

1. **Reactive Night Mode Without `recreate()`**:
   - Drive `NekoTheme(darkTheme = ...)` directly from `preferences.nightMode().changes()` collected via `collectAsStateWithLifecycle()`.
   - Update system status/navigation bar icon contrast dynamically via `enableEdgeToEdge(statusBarStyle = ..., navigationBarStyle = ...)` inside a `DisposableEffect(isDarkTheme)` instead of calling `AppCompatDelegate.setDefaultNightMode()` + `Activity.recreate()`.
   - Remove `OnboardingEvent.RecreateActivity` and `ActivityCompat.recreate(...)` from theme toggles.
2. **XML Theme Simplification**:
   - Keep lightweight `android:Theme.Material.DayNight.NoActionBar` / splash screen themes for cold-start window background only; move all runtime colors into `NekoTheme`.
3. **ReaderActivity Check**:
   - Audit any remaining `AppCompat` menu/toolbar calls in `ReaderActivity` (for example, `onPrepareOptionsMenu` / `menu/reader.xml` noted in `docs/reference/vector_icons.md`) and migrate them to Compose before downgrading `BaseMainActivity` from `AppCompatActivity` to `FragmentActivity`.

---

## 4. Phased Execution Plan

- [ ] **Step 1**: Migrate `CrashActivity`, `WebViewActivity`, and OAuth activities from `AppCompatActivity` to `ComponentActivity` with `enableEdgeToEdge()`.
- [ ] **Step 2**: Make `NekoTheme` and `enableEdgeToEdge` react directly to `preferences.nightMode()` without calling `Activity.recreate()`.
- [ ] **Step 3**: Audit and remove residual `AppCompat` menu/actionbar usages in `MainActivity` and `ReaderActivity`, then change `BaseMainActivity` and `BaseThemedActivity` from `AppCompatActivity` to `FragmentActivity`.
- [ ] **Step 4**: Verify biometric unlock, onboarding theme switching, system bar contrast in light/dark/AMOLED modes, and edge-to-edge display cutouts on Android 15+.
