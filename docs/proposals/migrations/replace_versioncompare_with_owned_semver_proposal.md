# Technical Proposal: Replace `versioncompare` with Owned SemVer Comparator

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Build & Dependency Hygiene  
**Implementation State:** 🟡 Ready for Migration (Single Call Site in `AppUpdateChecker.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) (line 80) declares `versioncompare = "io.github.g00fy2:versioncompare:1.5.0"`.
> The library is imported in only one source file: [`app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt) (line 9: `import io.github.g00fy2.versioncompare.Version`).
> Generated baseline profile files (`app/src/standardRelease/generated/baselineProfiles/baseline-prof.txt` and `startup-prof.txt`) also record `Lio/github/g00fy2/versioncompare/Version;` entries.
>
> **What This Proposal Adds:**
> This proposal replaces `io.github.g00fy2:versioncompare:1.5.0` with a small, owned, unit-tested Kotlin `SemVer` comparator in the updater package.

---

## 1. Executive Summary & Vision

Carrying an external dependency for a single version-comparison call adds supply-chain surface, dependency resolution cost, and extra baseline profile entries. Neko only compares GitHub release tags against the installed app version.

### The Objective
Replace `io.github.g00fy2:versioncompare:1.5.0` with an owned Kotlin `SemVer` parser and comparator covered by unit tests.

### Key Highlights
1. **Zero External Dependency**: Removes `versioncompare` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and `app/build.gradle.kts`.
2. **Exact Behavior**: Supports standard `major.minor.patch`, optional leading `v`, and pre-release qualifiers (such as `-alpha`, `-beta`, `-rc`).
3. **Full Test Coverage**: Adds focused JUnit tests for ordering, malformed tags, and pre-release edge cases.

---

## 2. Replacement Flow

```mermaid
flowchart LR
    Old["io.github.g00fy2:versioncompare:1.5.0\n(AppUpdateChecker.kt:9)"] --> New["Owned Kotlin SemVer\nComparable<SemVer>"]
    New --> Tests["Unit Tests\n(SemVerTest.kt)"]
    New --> Remove["Remove versioncompare from\ngradle/libs.versions.toml"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Add Owned `SemVer` Comparator
1. Create a small immutable `data class SemVer` (implementing `Comparable<SemVer>`) in `eu.kanade.tachiyomi.data.updater`.
2. Handle optional leading `v`/`V`, numeric segments (`major.minor.patch`), and pre-release tags (`alpha < beta < rc < stable`).
3. Add unit tests in `app/src/test/` covering equal versions, higher/lower patch/minor/major versions, pre-release ordering, and invalid strings.

### 3.2 Phase 2: Migrate `AppUpdateChecker.kt`
1. Replace `import io.github.g00fy2.versioncompare.Version` in [`AppUpdateChecker.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt) (line 9) with the new `SemVer` type.
2. Confirm release tag comparison behavior matches the current updater logic.

### 3.3 Phase 3: Remove Dependency
1. Remove `versioncompare = "io.github.g00fy2:versioncompare:1.5.0"` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) (line 80).
2. Remove the corresponding reference from `app/build.gradle.kts`.
3. Do not manually edit generated baseline profiles; let the next regeneration drop old `versioncompare` entries.

---

## 4. Rollback & Risks

- **Risk**: A subtle ordering mismatch could skip a valid update or show a false update prompt.
  - **Mitigation**: Mirror the existing `Version.isHigherThan` cases in unit tests using real Neko release tag formats (for example `2.18.0`, `v3.0.0-alpha.1`).
- **Rollback**: Revert the `AppUpdateChecker.kt` change and restore `versioncompare` in [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml).

---

## 5. Verification Checklist

- [ ] **Step 1**: Verify `SemVerTest` passes with edge-case coverage.
- [ ] **Step 2**: Confirm no `io.github.g00fy2` imports remain in `app/src/`.
- [ ] **Step 3**: Run `./gradlew testDebugUnitTest` and `./gradlew lintDebug`.
- [ ] **Step 4**: Run `./gradlew assembleDebug` and verify update check logic.
