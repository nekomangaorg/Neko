# Technical Proposal: Ambient Lighting & Circadian Color Filter

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Ergonomics  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) already provides manual color filter controls (`colorFilter`, `colorFilterValue`, `colorFilterMode`), `customBrightness`, and `customBrightnessValue`. These controls are static and require manual adjustment when room lighting changes.
>
> **What This Proposal Adds:**
> This proposal adds an optional **Ambient Lighting & Circadian Color Filter**. It automatically adjusts reader warmth and dimming using either the device ambient light sensor (`Sensor.TYPE_LIGHT`) or a local sunrise/sunset schedule.

---

## 1. Executive Summary & Vision

Bright white manga pages cause eye strain in dim rooms at night. Users either turn on harsh blue-light filters manually or forget to disable them in daylight.

### The Objective
Shift reader warmth and brightness smoothly in the background to match the user's lighting environment or time of day, with zero battery drain outside the reader.

### Key Highlights
1. **Two Automatic Modes**: Choose between **Ambient Lux Sensor** or **Circadian Schedule** (sunrise/sunset or custom hours).
2. **Smooth Transitions**: Interpolate warmth tint and dimming slowly so the page never flickers.
3. **Zero Background Drain**: Register sensor listeners only while `ReaderActivity` is in the foreground (`STARTED`/`RESUMED`).
4. **Hysteresis & Override**: Prevent rapid toggling near thresholds and pause auto-adjust when the user drags brightness manually.

---

## 2. Architectural Design

```mermaid
graph TD
    Lifecycle["ReaderActivity Lifecycle"] --> Controller[AmbientFilterController]
    Sensor["Android SensorManager (TYPE_LIGHT)"] --> Controller
    Schedule["CircadianScheduleCalculator"] --> Controller
    Prefs[ReaderPreferences] --> Controller
    Controller --> State["AmbientFilterState (warmth, dimAlpha)"]
    State --> Overlay["Reader Color Filter & Dimming Overlay"]
```

---

## 3. Domain & Sensor Specifications

### 3.1 Mode Enum & Preferences

Add an enum and preference keys in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `ambientFilterMode()` (`OFF`, `LUX_SENSOR`, `SCHEDULE`; default `OFF`).
- `ambientWarmthStrength()` (`Int`, `0..100`, default `40`).
- `ambientDimStrength()` (`Int`, `0..100`, default `30`).
- `circadianStartHour()` / `circadianEndHour()` (custom fallback hours when location is not used).

### 3.2 Lux Smoothing & Hysteresis

- Apply an exponential moving average (EMA) over incoming lux readings.
- Map smoothed lux values onto a clamped warmth/dimming curve:
  - Bright room (`>= 200 lux`): 0% added warmth, 0% extra dim.
  - Dim room (`<= 10 lux`): full configured warmth and dim.
- Require at least a 2-second stability window before shifting the filter.
- If the device lacks `Sensor.TYPE_LIGHT`, disable the sensor option gracefully and fall back to schedule mode.

### 3.3 Privacy-First Schedule

Use user-configured start/end times by default. Do not request `ACCESS_FINE_LOCATION` solely for sunrise/sunset calculation.

---

## 4. UI / UX Design Specifications

- **Reader Settings Controls**: Group the new options under the existing color filter section with a live preview chip.
- **Reader Quick Toggle**: Show a small status badge ("Auto Warm") when ambient filtering is active.
- **Manual Override**: Show a brief indicator ("Paused for this session") if the user overrides brightness manually inside the reader.

---

## 5. Phased Rollout & Implementation Plan

- [ ] **Phase 1**: Add ambient filter preferences and `CircadianScheduleCalculator` with unit tests.
- [ ] **Phase 2**: Implement `AmbientFilterController` with `TYPE_LIGHT` EMA smoothing, hysteresis, and lifecycle registration.
- [ ] **Phase 3**: Compose the live warmth and dimming layer cleanly with existing manual color filters in [`ReaderActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt).
- [ ] **Phase 4**: Add settings UI and device-without-sensor fallback handling.

---

## 6. Verification Plan

- **Unit Tests**: Test lux-to-warmth mapping, EMA smoothing, hysteresis stability, and overnight schedule wrap-around (for example, 22:00 to 07:00).
- **Lifecycle Check**: Confirm the sensor listener unregisters in `onStop()` so battery is not used in the background.
- **Build & Lint**: Run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.
