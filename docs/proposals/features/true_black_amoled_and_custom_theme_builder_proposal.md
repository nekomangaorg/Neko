# Technical Proposal: True Black AMOLED Toggle & Custom Accent Theme Builder

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Appearance & Personalization  
**Implementation State:** 🟡 Partially Present Baseline (`Themes.kt` & `AppearanceSettingsScreen.kt` exist; Independent True Black AMOLED Toggle & Custom Seed Color Builder are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko provides curated light/dark themes and Android 12+ Monet dynamic colors via [`Themes.kt`](../../../app/src/main/java/org/nekomanga/presentation/theme/Themes.kt) and [`AppearanceSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AppearanceSettingsScreen.kt). Users cannot currently force true `#000000` AMOLED surfaces across arbitrary dark themes (including Monet), nor generate a custom Material 3 palette from their own seed color.
>
> **What This Proposal Adds:**
> This proposal adds (1) a global **Pure Black (AMOLED)** dark-mode switch that transforms any dark `ColorScheme` to true `#000000` background surfaces, and (2) a **Custom Theme Builder** using Material 3 tonal palette generation from a user-selected seed color with copyable/shareable theme codes.

---

## 1. Executive Summary & Vision

AMOLED dark mode is one of the most requested reader customizations for nighttime battery savings and contrast—especially paired with Monet dynamic wallpaper colors or favorite accent themes. Meanwhile, power users who want a personal accent hue beyond stock presets currently have no way to customize Neko's palette.

### The Objective
Deliver an independent **Pure Black (AMOLED)** dark-mode toggle and a lightweight **Custom Accent Theme Builder** cleanly integrated into `NekoTheme` and `AppearanceSettingsScreen`.

### Key Highlights
1. **Orthogonal Pure Black Switch**: Works with *any* selected dark theme—including Monet—by overriding `background` and `surface` to `#000000` while stepping `surfaceContainer*` layers gently (`#0A0A0A`, `#121212`, `#181818`) so cards and sheets retain clear visual hierarchy.
2. **Custom Seed Color Palette**: Pick a primary hex/HSL seed color (plus optional secondary accent and contrast level) to synthesize a full WCAG-compliant Material 3 light & dark `ColorScheme`.
3. **Shareable Theme Codes**: Serialize custom theme parameters into a short, human-copyable code (for example, `NEKO1:#E91E63:#00BCD4:1`) so users can share palettes on Discord or import them with one tap.
4. **Live Instant Preview**: Shows mini Library/Card/Button swatches updating live inside Appearance Settings without recreating the Activity.

---

## 2. Architectural Design

```mermaid
graph TD
    AppearanceUI[AppearanceSettingsScreen & ThemeBuilderSheet] --> Prefs[PreferencesHelper]
    Prefs -->|"amoledDark(), customThemeSeedHex()"| ThemeResolver[ResolveNekoColorSchemeUseCase]

    ThemeResolver --> Stock["Stock Themes / Monet DynamicColorScheme"]
    ThemeResolver --> Custom["GenerateMaterial3Scheme(seedColor)"]
    ThemeResolver -->|"If dark && amoledDark"| AmoledTransform["ColorScheme.toAmoledDark()"]

    AmoledTransform --> NekoTheme[NekoTheme]
```

---

## 3. Technical Specifications

### 3.1 Preferences (`PreferencesHelper.kt`)

Add preferences to [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt):

- `amoledDarkMode()` (`Boolean`, default `false`).
- `customThemePrimarySeed()` (`Int`, ARGB color int, default Neko brand accent).
- `customThemeSecondarySeed()` (`Int?` / `0`, optional override).
- Add `Themes.Custom` to [`Themes.kt`](../../../app/src/main/java/org/nekomanga/presentation/theme/Themes.kt).

### 3.2 Pure Black `ColorScheme.toAmoledDark()` Transform

Apply a pure, deterministic transform when `isDarkTheme && amoledDarkMode`:

- `background = Color.Black` (`#000000`)
- `surface = Color.Black` (`#000000`)
- `surfaceContainerLowest = Color.Black`
- `surfaceContainerLow = Color(0xFF0A0A0A)`
- `surfaceContainer = Color(0xFF101010)`
- `surfaceContainerHigh = Color(0xFF161616)`
- `surfaceContainerHighest = Color(0xFF1E1E1E)`
- Preserve primary, secondary, tertiary, error, and `on*` contrast tokens so WCAG AA legibility never degrades.

### 3.3 Custom Palette Generation & Theme Code Codec

- Generate tonal palettes using Material Color Utilities (`SchemeTonalSpot` / HCT tonal math, available cleanly in Kotlin without heavy dependencies) from `customThemePrimarySeed`.
- Implement `ThemeCodeCodec` (`encode` / `decode` returning `Result<CustomThemeSpec, ValidationError>`) with strict hex/version validation so malformed pasted strings show an inline error instead of crashing.

---

## 4. UI / UX Design Specifications

- **Pure Black Switch**: Place a `SwitchPreference` labeled **Pure black dark mode** directly inside `appearanceGroup()` of [`AppearanceSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AppearanceSettingsScreen.kt) (enabled whenever dark mode or follow-system is active).
- **Custom Theme Builder Sheet**: Selecting the **Custom** theme tile opens an **Edit Custom Theme** button launching a Material 3 modal sheet with:
  - Live mini-preview card (app bar, unread badge, primary button, surface card).
  - Hue/Saturation wheel or curated swatch grid + hex input (`#RRGGBB`).
  - **Copy Code** and **Import Code** buttons.
- **Compliance**: Follow `Size`, `Gap`, `MaterialTheme.colorScheme`, and `strings.xml` rules; hoist all theme state cleanly instead of injecting `PreferencesHelper` directly into child composables.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `ColorScheme.toAmoledDark()`, `GenerateCustomColorSchemeUseCase`, and `ThemeCodeCodec`.
- [ ] **Step 2**: Add `amoledDarkMode()` and custom seed preferences to `PreferencesHelper` and `Themes.Custom` to `Themes.kt`.
- [ ] **Step 3**: Wire `NekoTheme` to apply `Themes.Custom` and `toAmoledDark()` reactively via `collectAsStateWithLifecycle()`.
- [ ] **Step 4**: Build `CustomThemeBuilderSheet` and add the Pure Black toggle to [`AppearanceSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AppearanceSettingsScreen.kt).
- [ ] **Step 5**: Add unit tests for `toAmoledDark()` surface hierarchy, `ThemeCodeCodec` round-trip/invalid-input handling, and WCAG contrast sanity checks.
