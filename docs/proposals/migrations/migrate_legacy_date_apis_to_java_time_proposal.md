# Technical Proposal: Migrate Legacy `java.util.Date`, `SimpleDateFormat` & `Calendar` APIs to `java.time`

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Core & Reliability Modernization  
**Implementation State:** 🔴 Completely New Migration (77 Legacy Call Sites Across `app/`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko sets `minSdk = 26` in [`AndroidConfig.kt`](../../../buildSrc/src/main/kotlin/AndroidConfig.kt) and already enables core library desugaring (`desugar_jdk_libs`), which provides full `java.time` support on every supported device. Despite this, 77 call sites across `app/src/main/java/` still use legacy `java.util.Date`, `java.text.SimpleDateFormat`, and `java.util.Calendar`—including [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt), [`Backup.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/Backup.kt), and [`SecuritySettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/SecuritySettingsScreen.kt).
>
> **What This Proposal Adds:**
> This proposal replaces all `java.util.Date`, `SimpleDateFormat`, `DateFormat`, and `Calendar` usages with immutable, thread-safe `java.time` APIs (`Instant`, `LocalDate`, `ZonedDateTime`, `ZoneId`, `DateTimeFormatter`).

---

## 1. Executive Summary & Motivation

Legacy `java.util` date classes introduce subtle production bugs:

1. **Thread-Safety Hazards**: `SimpleDateFormat` holds mutable internal `Calendar` state and corrupts parsed or formatted dates when shared across coroutines or background workers (`WorkManager`, Retrofit parsers).
2. **Error-Prone Date Math**: `Calendar` uses 0-indexed months (`Calendar.JANUARY == 0`) and mutates objects in place.
3. **Inconsistent Timezone Handling**: Mixing `Date().time`, `System.currentTimeMillis()`, and `Calendar.getInstance()` complicates unit testing and daylight-saving transitions.

### The Objective
Standardize every date parsing, formatting, and timestamp calculation in Neko on immutable `java.time` types and injectable `Clock` instances for deterministic unit tests.

---

## 2. Replacement Mapping

```mermaid
flowchart LR
    Date["java.util.Date"] --> Instant["java.time.Instant / System.currentTimeMillis()"]
    Cal["java.util.Calendar"] --> Zdt["java.time.LocalDate / ZonedDateTime"]
    Sdf["java.text.SimpleDateFormat"] --> Dtf["java.time.format.DateTimeFormatter (Thread-Safe)"]
    Now["Date().time (Untestable)"] --> Clock["java.time.Clock (Injectable in UseCases)"]
```

| Legacy API | Target `java.time` Replacement | Notes |
| :--- | :--- | :--- |
| `Date().time` | `clock.millis()` or `Instant.now(clock).toEpochMilli()` | Inject `Clock = Clock.systemDefaultZone()` in testable classes |
| `SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.getDefault())` | `DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm", Locale.getDefault())` | Cache immutable formatters safely in `companion object` |
| `DateFormat.getDateInstance(DateFormat.SHORT)` | `DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)` | Preserve user `PreferencesHelper.dateFormat()` patterns |
| `Calendar.getInstance().apply { add(...) }` | `LocalDate.now(clock).minusDays(...)` / `ZonedDateTime` | Eliminates 0-based month bugs |
| ISO-8601 API timestamps (MangaDex / Trackers) | `OffsetDateTime.parse(...)` / `Instant.parse(...)` | Eliminates custom `SimpleDateFormat` ISO parsers |

---

## 3. Scope & Compatibility Guardrails

1. **User Custom Date Format Strings**: [`PreferencesHelper.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/preference/PreferencesHelper.kt) stores user-chosen format patterns (for example, `MM/dd/yy`, `dd/MM/yy`, `yyyy-MM-dd`). Validate every existing option in `GeneralSettingsScreen` against `DateTimeFormatter.ofPattern(...)` so no pattern throws `IllegalArgumentException`.
2. **Backup Filename Compatibility**: Keep [`Backup.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/backup/models/Backup.kt) generating exact `neko_yyyy-MM-dd_HH-mm.tachibk` filenames matching `Backup.filenameRegex`.
3. **Database Epoch Milliseconds**: Keep existing Room `Long` epoch-millisecond columns unchanged—convert at the boundary with `Instant.ofEpochMilli(ts)` without requiring a Room migration.
4. **Lint / Detekt Guardrail**: Add a Detekt `ForbiddenImport` rule for `java.text.SimpleDateFormat`, `java.util.Date`, and `java.util.Calendar` after migration completes so legacy classes do not creep back in.

---

## 4. Phased Execution Plan

- [ ] **Step 1**: Migrate network & tracker timestamp parsers (`MangaDex`, `AniList`, `MyAnimeList`, `Kitsu`, `MangaUpdates`, `MangaBaka`, merged sources) to `Instant` / `OffsetDateTime` / `DateTimeFormatter`.
- [ ] **Step 2**: Migrate `PreferencesHelper.dateFormat()` and UI formatters (Feed, History, Manga Details, Tracking Date Sheet, Statistics, Backup filenames).
- [ ] **Step 3**: Replace remaining `Date().time` and `Calendar` usages in Security, Jobs, and Workers with `Instant` / `LocalDate` / injectable `Clock`.
- [ ] **Step 4**: Add unit tests verifying all `GeneralSettingsScreen` date patterns, backup filename regex matching, and ISO-8601 parser edge cases.
- [ ] **Step 5**: Enable Detekt `ForbiddenImport` rules and verify `./gradlew testDebugUnitTest lintDebug`.
