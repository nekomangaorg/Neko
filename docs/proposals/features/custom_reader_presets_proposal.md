# Technical Proposal: Custom Reader Presets & Quick-Switch Profiles

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Reader Ergonomics  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) exposes over 30 individual reader settings, including `readerTheme`, `customBrightness`, `customBrightnessValue`, `colorFilter`, `colorFilterValue`, `colorFilterMode`, `grayscale`, `invertedColors`, `colorEInk16bit`, `colorEInkDither`, `cropBorders`, `cropBordersWebtoon`, `webtoonSidePadding`, `pageLayout`, and `doublePageGap`. Today, `displayProfile()` only stores a single ICC color file URI, and users must toggle individual switches one by one when moving between daylight, dark bedroom reading, and e-ink tablets.
>
> **What This Proposal Adds:**
> This proposal adds named, reusable **Reader Presets** (for example, *Night OLED*, *Daylight*, *E-Ink Crisp*, *Webtoon Focus*) with one-tap switching from the reader toolbar and optional auto-selection by system theme or per manga.

---

## 1. Executive Summary & Vision

Readers frequently switch reading environments—bright daylight commuting, pitch-black OLED reading at night, or high-contrast grayscale on Android e-ink devices. Adjusting 5–7 separate switches inside Reader Settings every evening and reverting them every morning creates friction.

### The Objective
Allow users to save, edit, and switch named **Reader Presets** in one tap from the reader overlay, and optionally bind presets to system light/dark mode or specific series.

### Key Highlights
1. **Built-In Starter Presets**: Ships ready-to-use templates (*Default*, *Night OLED*, *Warm Sepia*, *E-Ink Crisp*) that users can duplicate or customize.
2. **Custom User Presets**: Capture the current reader settings snapshot into a named preset at any time ("Save current settings as preset").
3. **One-Tap Quick Switcher**: Switch presets directly from the reader bottom bar ([`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt)) or settings sheet with instant live preview on the active page.
4. **Optional Auto-Binding**: Optionally bind a Light-Mode preset and Dark-Mode preset to follow Android system theme automatically, or pin a specific preset to a manga.

---

## 2. Architectural Design

```mermaid
graph TD
    ReaderUI["Reader Overlay / Preset Quick Sheet"] --> ReaderVM[ReaderViewModel]
    SettingsUI[ReaderSettingsScreen] --> PresetVM[ReaderPresetsViewModel]

    ReaderVM --> ApplyUC[ApplyReaderPresetUseCase]
    PresetVM --> ManageUC[ManageReaderPresetsUseCase]

    ApplyUC --> PresetRepo[ReaderPresetRepository]
    ApplyUC --> ReaderPrefs[ReaderPreferences]
    ManageUC --> PresetRepo

    PresetRepo --> DB[(Room AppDatabase: reader_presets)]
```

---

## 3. Database & Domain Specifications

### 3.1 New Room Entity: `ReaderPresetEntity`

Create `org.nekomanga.data.database.entity.ReaderPresetEntity` (stored in Room so presets are structured, queryable, and easy to export):

```kotlin
package org.nekomanga.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reader_presets",
    indices = [Index(value = ["name"], unique = true)],
)
data class ReaderPresetEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0L,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "is_built_in") val isBuiltIn: Boolean = false,
    @ColumnInfo(name = "reader_theme") val readerTheme: Int,
    @ColumnInfo(name = "custom_brightness") val customBrightness: Boolean,
    @ColumnInfo(name = "custom_brightness_value") val customBrightnessValue: Int,
    @ColumnInfo(name = "color_filter") val colorFilter: Boolean,
    @ColumnInfo(name = "color_filter_value") val colorFilterValue: Int,
    @ColumnInfo(name = "color_filter_mode") val colorFilterMode: Int,
    @ColumnInfo(name = "grayscale") val grayscale: Boolean,
    @ColumnInfo(name = "inverted_colors") val invertedColors: Boolean,
    @ColumnInfo(name = "eink_16bit") val eInk16bit: Boolean,
    @ColumnInfo(name = "eink_dither") val eInkDither: Boolean,
    @ColumnInfo(name = "crop_borders_paged") val cropBordersPaged: Boolean,
    @ColumnInfo(name = "crop_borders_webtoon") val cropBordersWebtoon: Boolean,
    @ColumnInfo(name = "webtoon_side_padding") val webtoonSidePadding: Int,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
)
```

- **Scoped to Visual & Ergonomic Controls**: Keep reading direction (`RTL`/`LTR`/`Webtoon`) separate from visual presets by default (or make it optional per preset) so switching from *Daylight* to *Night OLED* does not accidentally override a webtoon's reading mode.
- **Room Migration**: Increment `AppDatabase` version, create `reader_presets`, seed built-in starter presets, and commit the exported schema JSON per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md).

### 3.2 Active Preset Preferences

Add lightweight ID pointers in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt):

- `activeReaderPresetId()` (`Long`, default `-1L` meaning manual/custom).
- `autoSwitchPresetByTheme()` (`Boolean`, default `false`).
- `lightModePresetId()` (`Long`, default `-1L`).
- `darkModePresetId()` (`Long`, default `-1L`).

Add a new enum value to [`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt):

- `ReaderPreset("rp", R.string.reader_presets)`

### 3.3 Apply & Dirty-State Logic (`ApplyReaderPresetUseCase`)

1. Selecting a preset applies all bundled fields to `ReaderPreferences` in one batch and sets `activeReaderPresetId` to the chosen preset ID.
2. If the user later tweaks an individual filter switch manually, mark the active preset chip as "Modified" and offer a quick **Update Preset** or **Save as New** action inside the Reader Settings sheet.
3. When `autoSwitchPresetByTheme` is enabled, observe night mode / configuration changes in `ReaderActivity` and apply `darkModePresetId` or `lightModePresetId` automatically upon opening the reader.

---

## 4. UI / UX Design Specifications

- **Quick-Switch Bottom Sheet**: Tapping the Presets button in the reader overlay opens a compact horizontal row of selectable preset chips (`FilterChip` / `ElevatedCard`) with visual swatch previews (background tone + filter tint + grayscale badge) so the active manga page stays visible behind the sheet.
- **Save / Manage Flow**:
  - Inside the quick sheet: **+ Save Current** opens a single-field name dialog (with uniqueness validation).
  - Inside [`ReaderSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/ReaderSettingsScreen.kt): **Reader Presets** section lets users rename, duplicate, reorder, delete custom presets, and configure Light/Dark auto-binding.
- **Built-In Protection**: Built-in starter presets can be reset to defaults and cannot be accidentally deleted without confirmation (or can be hidden).

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Create `ReaderPresetEntity`, `ReaderPresetDao`, `ReaderPresetRepository`, Room migration with starter presets, and exported schema JSON.
- [ ] **Step 2**: Implement `ApplyReaderPresetUseCase` and `ManageReaderPresetsUseCase` with Injekt constructor defaults.
- [ ] **Step 3**: Add preset preference pointers in [`ReaderPreferences.kt`](../../../app/src/main/java/org/nekomanga/domain/reader/ReaderPreferences.kt) and `ReaderPreset` to [`ReaderBottomButton.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt).
- [ ] **Step 4**: Build the compact `ReaderPresetQuickSheet` composable and the management UI in [`ReaderSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/ReaderSettingsScreen.kt).
- [ ] **Step 5**: Add Robolectric migration tests, DAO tests, and unit tests for preset application, dirty-state detection, and light/dark auto-switching.
