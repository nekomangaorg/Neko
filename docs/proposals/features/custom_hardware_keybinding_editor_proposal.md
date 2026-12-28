# Technical Proposal: Hardware Keyboard, Bluetooth Page-Turner & Stylus Keybinding Editor

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Accessibility & Peripheral Support  
**Implementation State:** 🟡 Partially Present Baseline (Hardcoded Keys in `ReaderKeyNavigation.kt`; Custom Remapping UI is New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko handles hardware key events through [`ReaderKeyNavigation.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ReaderKeyNavigation.kt) and volume-key preferences (`readWithVolumeKeys()`, `readWithVolumeKeysInverted()`) in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt). All non-volume key mappings (arrow keys, Page Up/Down, Space, D-pad) are hardcoded.
>
> **What This Proposal Adds:**
> This proposal adds a **Custom Hardware Keybinding Editor** in Reader Settings so tablet keyboard, Chromebook, e-ink physical button, stylus (S Pen), and Bluetooth page-turner ring users can capture and remap any Android `KeyEvent` keycode to reader actions.

---

## 1. Executive Summary & Vision

Android e-ink devices (Boox, Bigme, Meebook), Bluetooth page-turner rings, gamepads, and Chromebook keyboards send wildly inconsistent Android `KeyEvent` codes (for example, `KEYCODE_PAGE_DOWN`, `KEYCODE_MEDIA_NEXT`, `KEYCODE_DPAD_RIGHT`, `KEYCODE_ENTER`, or vendor-specific volume/stylus codes). Hardcoded key tables always leave some peripherals broken or inverted.

### The Objective
Make [`ReaderKeyNavigation.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ReaderKeyNavigation.kt) data-driven with a user-configurable keybinding map and an interactive **"Press any key to bind"** capture dialog in Reader Settings.

### Key Highlights
1. **Interactive Key Capture**: Tap an action -> press any button on a Bluetooth remote, keyboard, gamepad, or stylus -> Neko captures the exact Android `keyCode` (and modifier mask if present) automatically.
2. **Rich Action Set**: Supports Next Page, Previous Page, Next Chapter, Previous Chapter, Scroll Down/Up (Webtoon), Toggle Reader Overlay, Toggle Auto-Scroll, Zoom Reset, and Bookmark Page.
3. **Multiple Bindings per Action**: Allows binding more than one key to the same action (for example, both `SPACE` and `KEYCODE_PAGE_DOWN` -> Next Page).
4. **RTL-Aware & Safe Defaults**: Ships with sensible defaults matching current behavior plus a one-tap **Reset to Defaults** button; never captures system-critical keys (`KEYCODE_HOME`, `KEYCODE_POWER`, `KEYCODE_BACK`).

---

## 2. Architectural Design

```mermaid
graph TD
    KeyEvent["ReaderActivity.dispatchKeyEvent(KeyEvent)"] --> Resolver[ResolveReaderKeyActionUseCase]
    Prefs["ReaderPreferences.customKeybindings() (JSON)"] --> Resolver
    Resolver -->|"ReaderKeyAction?"| ReaderVM[ReaderViewModel / Viewer]

    SettingsUI[KeybindingSettingsScreen] --> CaptureDialog["KeyCaptureDialog (onPreviewKeyEvent)"]
    CaptureDialog -->|"Save KeyCode -> Action"| Prefs
```

---

## 3. Domain & Storage Specifications

### 3.1 Serializable Keybinding Schema

Store custom bindings as `@Serializable` JSON in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) (`customKeybindingsJson()`, default `""` = use built-in defaults):

```kotlin
package org.nekomanga.domain.reader

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class ReaderKeyAction {
    NextPage,
    PreviousPage,
    NextChapter,
    PreviousChapter,
    WebtoonScrollDown,
    WebtoonScrollUp,
    ToggleOverlay,
    ToggleAutoScroll,
    TogglePageBookmark,
}

@Serializable
data class KeyBindingEntry(
    @SerialName("key_code") val keyCode: Int,
    @SerialName("action") val action: ReaderKeyAction,
    @SerialName("ctrl") val requireCtrl: Boolean = false,
    @SerialName("shift") val requireShift: Boolean = false,
)
```

Keep `@Serializable` classes under `org.nekomanga.**` with `@SerialName` annotations and safe defaults for R8 compatibility.

### 3.2 Resolution & Conflict Rules (`ResolveReaderKeyActionUseCase`)

1. Ignore reserved system keycodes (`KEYCODE_BACK`, `KEYCODE_HOME`, `KEYCODE_POWER`, `KEYCODE_APP_SWITCH`).
2. Respect `readWithVolumeKeys()` when `keyCode` is `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN` unless explicitly overridden in custom bindings.
3. Support optional reading-direction inversion (`respectReadingDirectionForArrows`, default `true`) so Left/Right arrows automatically invert between LTR and RTL manga.
4. Detect duplicate keycode bindings in the editor and prompt the user: *"Already bound to Previous Page. Reassign?"*

---

## 4. UI / UX Design Specifications

- **Entry Point**: Add **Hardware Keybindings** inside [`ReaderSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/ReaderSettingsScreen.kt) navigating to a Navigation 3 `Screens.ReaderKeybindings` screen.
- **Keybindings List**: Groups actions cleanly (Navigation, Webtoon, Reader Controls). Each row shows the action title and pill chips for all currently bound keys (human-readable labels via `KeyEvent.keyCodeToString(code)` formatted cleanly, for example, `Page Down`, `Space`, `Volume Down`).
- **Capture Dialog**: Tapping **+ Add Key** opens a Material 3 dialog listening to `onPreviewKeyEvent` / Activity key dispatch, displaying *"Press any keyboard, remote, or stylus button now..."* and showing the detected key name before confirming.
- **Footer**: Includes a **Reset to Defaults** button with confirmation dialog.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Define `ReaderKeyAction`, `KeyBindingEntry`, default binding presets, and `ResolveReaderKeyActionUseCase`.
- [ ] **Step 2**: Refactor [`ReaderKeyNavigation.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ReaderKeyNavigation.kt) to delegate to `ResolveReaderKeyActionUseCase` while preserving 100% of existing default key behaviors.
- [ ] **Step 3**: Add `customKeybindingsJson()` preference to [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt).
- [ ] **Step 4**: Build `ReaderKeybindingsScreen` and `KeyCaptureDialog` in Compose and wire Navigation 3 route from `ReaderSettingsScreen`.
- [ ] **Step 5**: Add unit tests for default resolution, custom overrides, RTL arrow inversion, modifier matching, reserved-key protection, and JSON serialization round-trip.
