# Technical Proposal: Remove Unused `com.chargemap.compose:numberpicker` Dependency

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Dependency Hygiene  
**Implementation State:** 🟡 Ready for Direct Removal (0 Active Code Usages; Already Superseded by `ExpressivePicker.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) declares `number-picker = "com.chargemap.compose:numberpicker:1.0.3"`. A codebase audit shows zero imports of `com.chargemap.compose.numberpicker`—Neko already uses its owned `ExpressivePicker.kt` for numeric wheel/picker controls.
>
> **What This Proposal Adds:**
> This proposal audits any lingering catalog or Gradle references to `number-picker` and removes the unused external library cleanly.

---

## 1. Executive Summary & Vision

Unused libraries in version catalogs create confusion during dependency upgrades and can accidentally re-enter module builds. Since Neko already owns `ExpressivePicker.kt`, `com.chargemap.compose:numberpicker:1.0.3` is dead weight.

### The Objective
Verify zero references to `com.chargemap.compose:numberpicker` across all modules and delete `number-picker` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and any `build.gradle.kts` file referencing it.

---

## 2. Implementation & Verification Plan

- [ ] **Step 1**: Search the entire repository (`app/`, `core/`, `baselineprofile/`, `gradle/`) for `number-picker`, `numberPicker`, and `chargemap`.
- [ ] **Step 2**: Delete `number-picker` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and remove any corresponding `implementation(compose.number.picker)` entry.
- [ ] **Step 3**: Run `./gradlew assembleDebug testDebugUnitTest lintDebug` to verify a clean build.
