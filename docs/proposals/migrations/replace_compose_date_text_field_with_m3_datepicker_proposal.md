# Technical Proposal: Replace `compose-date-text-field` with Material 3 DatePicker

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x UI & Dependency Hygiene  
**Implementation State:** 🟡 Ready for Replacement (Single Call Site in `TrackingDateSheet.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) (line 45) pins `date-field = "com.github.nonproto:compose-date-text-field:73c012b665"` from JitPack.
> It is used in only one file: [`app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingDateSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingDateSheet.kt) (line 30: `import com.lanars.compose.datetextfield.DateTextField`; line 223: `DateTextField(...)`).
>
> **What This Proposal Adds:**
> This proposal replaces the pinned JitPack `compose-date-text-field` library with native Material 3 `DatePicker` / `DateInput` (or a small owned Compose date input field) and removes the dependency from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml).

---

## 1. Executive Summary & Vision

Depending on a commit-pinned JitPack fork for a single date field creates maintenance burden, external build risk (JitPack availability), and potential Compose version incompatibilities during upgrades. Material 3 already ships accessible, localized date input and calendar picker components.

### The Objective
Replace `com.github.nonproto:compose-date-text-field:73c012b665` in [`TrackingDateSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingDateSheet.kt) with native Material 3 `DatePicker` (`DisplayMode.Input` or calendar) or an owned Compose field.

### Key Highlights
1. **Drops JitPack Dependency**: Removes `date-field` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml).
2. **Native Material 3 Styling**: Matches Neko's theme tokens, accessibility semantics, and localization automatically.
3. **Single-File Scope**: Affects only [`TrackingDateSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingDateSheet.kt) and the version catalog.

---

## 2. Replacement Flow

```mermaid
flowchart LR
    Old["com.github.nonproto:compose-date-text-field\n(TrackingDateSheet.kt:30, 223)"] --> New["Material 3 DatePicker /\nDateInput (or Owned Field)"]
    New --> Remove["Remove date-field from\ngradle/compose.versions.toml"]
    Remove --> Verify["assembleDebug + Tracker\nDate Sheet Check"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Replace `DateTextField` in `TrackingDateSheet.kt`
1. Replace `DateTextField(...)` at [`TrackingDateSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingDateSheet.kt) (line 223) with Material 3 `DatePicker` / `rememberDatePickerState` (or a small owned text field if compact inline entry is preferred).
2. Preserve existing date validation, clear/unset behavior, and locale formatting.

### 3.2 Phase 2: Remove JitPack Dependency
1. Remove `date-field = "com.github.nonproto:compose-date-text-field:73c012b665"` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) (line 45).
2. Remove the matching reference from `app/build.gradle.kts`.

### 3.3 Phase 3: Check JitPack Usage
1. Audit whether any other dependency still requires the JitPack repository; keep it only if still needed.

---

## 4. Rollback & Risks

- **Risk**: Material 3 `DatePicker` takes more vertical space than a single text field inside a bottom sheet.
  - **Mitigation**: Use `DisplayMode.Input` by default or open a Material 3 `DatePickerDialog` from a clickable outlined text field.
- **Rollback**: Restore `date-field` in [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) and revert [`TrackingDateSheet.kt`](../../../app/src/main/java/org/nekomanga/presentation/components/sheets/TrackingDateSheet.kt).

---

## 5. Verification Checklist

- [ ] **Step 1**: Confirm zero `com.lanars.compose.datetextfield` imports remain.
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew lintDebug`.
- [ ] **Step 3**: Run `./gradlew testDebugUnitTest`.
- [ ] **Step 4**: Manually test setting, editing, and clearing start/finish dates in `TrackingDateSheet`.
