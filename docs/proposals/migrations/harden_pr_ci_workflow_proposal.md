# Technical Proposal: Harden PR CI Workflow with `ktfmtCheck`, `detekt`, `lintDebug`, and Room Schema Checks

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Engineering Quality & CI  
**Implementation State:** 🟡 Partially Present Baseline (`pr-ci.yaml` runs unit tests and debug APK build; Formatting, Detekt, Lint, and Schema Gates are Missing)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`.github/workflows/pr-ci.yaml`](../../../.github/workflows/pr-ci.yaml) currently runs only `./gradlew testDebugUnitTest :app:assembleDebug` and installs an obsolete `build-tools;29.0.3` package even though `compileSdkVersion = 37`. Meanwhile, [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) already declares `ktfmt` and `detekt` plugins, and `AGENTS.md` requires `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and exported Room schemas—but PR CI does not enforce them automatically.
>
> **What This Proposal Adds:**
> This proposal hardens `.github/workflows/pr-ci.yaml` with fast parallel verification jobs for Kotlin formatting (`ktfmtCheck`), Android Lint (`lintDebug`), configured `detekt` rules, and Room schema export verification, while removing the stale `build-tools;29.0.3` step.

---

## 1. Executive Summary & Vision

Relying solely on local manual checks means formatting diffs, unused resources, Android Lint warnings, and forgotten Room schema JSON files regularly slip into pull requests and cause noisy follow-up cleanup commits.

### The Objective
Turn Neko's existing engineering standards into automated, fast, parallel GitHub Actions PR gates without slowing down contributor feedback loops.

---

## 2. Target PR CI Pipeline

```mermaid
flowchart LR
    PR[Pull Request] --> Wrapper[Validate Gradle Wrapper]
    PR --> Format["Static Checks\n(ktfmtCheck + detekt)"]
    PR --> BuildTest["Build & Unit Tests\n(:app:assembleDebug + testDebugUnitTest)"]
    PR --> LintSchema["Lint & Schema Gate\n(:app:lintDebug + Room Schema Diff Check)"]
```

---

## 3. Technical Specifications

### 3.1 Clean Up Obsolete SDK Step
- Remove `sdkmanager "build-tools;29.0.3"` from [`.github/workflows/pr-ci.yaml`](../../../.github/workflows/pr-ci.yaml); let AGP automatically resolve the current matching build-tools version.

### 3.2 Add `ktfmtCheck` Gate
- Run `./gradlew ktfmtCheck` on every PR so unformatted Kotlin code fails fast in under 2 minutes with exact file diffs.

### 3.3 Configure `detekt` With Baseline
- Create `config/detekt/detekt.yml` tailored to Neko's rules:
  - Enforce `ForbiddenImport` rules (e.g., disallow `android.util.Log`, raw `timber.log.Timber`, and `javax.inject` / Hilt / Koin).
  - Flag swallowed `CancellationException` and empty catch blocks.
- Generate an initial `config/detekt/baseline.xml` for existing technical debt so PR CI blocks **new** violations immediately without requiring a giant upfront rewrite.

### 3.4 Add `lintDebug` & Room Schema Export Verification
- Run `./gradlew :app:lintDebug` (uploading HTML/SARIF lint report as a workflow artifact on failure for quick inspection).
- Verify `git diff --exit-code app/schemas/` after compilation/KSP so any Room `@Database` change without a committed schema JSON fails CI immediately per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md).

### 3.5 Gradle Caching & Concurrency
- Keep `gradle/actions/setup-gradle@v6` caching enabled across jobs and preserve `cancel-in-progress: true` so rapid pushes never waste runner minutes.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Create `config/detekt/detekt.yml`, wire the `detekt` plugin in root/module Gradle files, and generate `config/detekt/baseline.xml`.
- [ ] **Step 2**: Remove obsolete `build-tools;29.0.3` from [`.github/workflows/pr-ci.yaml`](../../../.github/workflows/pr-ci.yaml) and add parallel `ktfmtCheck`, `detekt`, `lintDebug`, and `app/schemas/` check jobs.
- [ ] **Step 3**: Upload test reports and Android Lint HTML reports on failure via `actions/upload-artifact`.
- [ ] **Step 4**: Verify total wall-clock PR CI runtime remains fast and deterministic on a test pull request.
