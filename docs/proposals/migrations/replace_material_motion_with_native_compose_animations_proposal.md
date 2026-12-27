# Technical Proposal: Replace `material-motion` with Native Jetpack Compose Animations

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Dependency Hygiene  
**Implementation State:** 🔴 Completely New Migration (2 Consumer Files: `DownloadScreen.kt` & `OnboardingScreen.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) bundles `material-motion = "io.github.fornewid:material-motion-compose-core:2.0.1"`. It is used in only two files:
> - [`DownloadScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt) (`MaterialFade`)
> - [`OnboardingScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/OnboardingScreen.kt) (`materialSharedAxisX`, `rememberSlideDistance`)
>
> **What This Proposal Adds:**
> This proposal replaces both call sites with native `androidx.compose.animation` transitions (`AnimatedVisibility`, `AnimatedContent`, `fadeIn`, `fadeOut`, `scaleIn`, `slideInHorizontally`, `slideOutHorizontally`) and removes `material-motion-compose-core`.

---

## 1. Executive Summary & Vision

Modern Jetpack Compose (`androidx.compose.animation`) natively provides every transition primitive needed for fade-through and shared-axis-X step transitions. Keeping an external motion wrapper library for two call sites adds unnecessary transitive dependencies and version-alignment maintenance across Compose upgrades.

### The Objective
Replace the two `material-motion` usages with native Compose animation helpers and remove `io.github.fornewid:material-motion-compose-core`.

---

## 2. Replacement Plan

1. **[`DownloadScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/download/DownloadScreen.kt)**:
   - Replace `MaterialFade` with native `AnimatedVisibility(visible = ..., enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut())` matching Material 3 fade motion tokens.
2. **[`OnboardingScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/OnboardingScreen.kt)**:
   - Replace `materialSharedAxisX` and `rememberSlideDistance` with a small local `ContentTransform` helper using `slideInHorizontally` + `fadeIn` paired with `slideOutHorizontally` + `fadeOut` (reversing horizontal offset direction on forward vs. backward step navigation, and respecting `LayoutDirection.Rtl`).
3. **Catalog Cleanup**:
   - Remove `material-motion` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) (`compose` bundle).

---

## 3. Verification Plan

- [ ] **Step 1**: Replace `MaterialFade` in `DownloadScreen.kt` and `materialSharedAxisX` in `OnboardingScreen.kt`.
- [ ] **Step 2**: Remove `material-motion` from `gradle/compose.versions.toml`.
- [ ] **Step 3**: Visually verify onboarding forward/backward step animations (including RTL) and download screen FAB/banner fade transitions, and run `./gradlew assembleDebug testDebugUnitTest`.
