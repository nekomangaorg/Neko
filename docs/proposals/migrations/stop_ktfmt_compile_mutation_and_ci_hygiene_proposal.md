# Technical Proposal: Stop `ktfmtFormat` Compile Mutation & CI Hygiene

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Build & CI Modernization  
**Implementation State:** 🟡 Action Required (Compile-Time Mutation & CI Drift Present)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> - [`build.gradle.kts`](../../../build.gradle.kts) (line 50) attaches `this.dependsOn("ktfmtFormat")` to `KotlinCompile`, mutating source files during local compilation.
> - [`.github/workflows/ci-draft-release.yml`](../../../.github/workflows/ci-draft-release.yml) (line 44) and [`.github/workflows/pr-ci.yaml`](../../../.github/workflows/pr-ci.yaml) (line 34) install obsolete `build-tools;29.0.3`.
> - [`.github/workflows/ci-draft-release.yml`](../../../.github/workflows/ci-draft-release.yml) (line 136) prints `echo "The current SHA is: -->current_sha<--"` with a missing `$` before `current_sha`.
> - Third-party GitHub Actions in `.github/workflows/` should be pinned to full commit SHAs for supply-chain safety.
>
> **What This Proposal Adds:**
> This proposal stops compile-time source mutation, removes obsolete SDK build-tools installation from CI, pins third-party GitHub Action SHAs, and fixes the `current_sha` shell typo in the release workflow.

---

## 1. Executive Summary & Vision

Running `ktfmtFormat` as a prerequisite of `KotlinCompile` modifies files unexpectedly during builds, breaks Gradle build cache assumptions, and adds overhead to every incremental compile. Obsolete `build-tools;29.0.3` wastes CI runner time, unpinned action tags carry supply-chain risk, and the missing `$` in `ci-draft-release.yml` hides the real commit SHA in release logs.

### The Objective
Make builds side-effect free, remove obsolete CI tooling, pin third-party GitHub Actions to commit SHAs, and fix the `current_sha` logging bug.

### Key Highlights
1. **No Compile-Time Source Mutation**: Removes `dependsOn("ktfmtFormat")` from `KotlinCompile` in [`build.gradle.kts`](../../../build.gradle.kts) (line 50).
2. **Faster CI Setup**: Removes `build-tools;29.0.3` from `ci-draft-release.yml` and `pr-ci.yaml`.
3. **Supply-Chain Hardening**: Pins third-party GitHub Actions to immutable commit SHAs.
4. **Release Log Fix**: Changes `-->current_sha<--` to `-->${current_sha}<--` in [`ci-draft-release.yml`](../../../.github/workflows/ci-draft-release.yml) (line 136).

---

## 2. CI & Build Cleanup Flow

```mermaid
flowchart LR
    Build["build.gradle.kts:50\ndependsOn(ktfmtFormat)"] --> Check["Remove auto-format hook;\nrun ktfmtCheck in CI"]
    CI["pr-ci.yaml:34 &\nci-draft-release.yml:44"] --> Tools["Remove build-tools;29.0.3"]
    Actions[".github/workflows/*"] --> Pin["Pin third-party Actions\nto full commit SHAs"]
    Typo["ci-draft-release.yml:136\n-->current_sha<--"] --> Fix["Fix to -->$current_sha<--"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Decouple `ktfmtFormat` from `KotlinCompile`
1. Remove `this.dependsOn("ktfmtFormat")` from [`build.gradle.kts`](../../../build.gradle.kts) (line 50).
2. Keep `./gradlew ktfmtFormat` available for manual formatting and use `./gradlew ktfmtCheck` in CI for non-mutating verification.

### 3.2 Phase 2: Clean Up CI Workflows & Fix Typo
1. Remove the `sdkmanager "build-tools;29.0.3"` step from [`.github/workflows/ci-draft-release.yml`](../../../.github/workflows/ci-draft-release.yml) (line 44) and [`.github/workflows/pr-ci.yaml`](../../../.github/workflows/pr-ci.yaml) (line 34).
2. Fix line 136 of [`.github/workflows/ci-draft-release.yml`](../../../.github/workflows/ci-draft-release.yml) from `-->current_sha<--` to `-->$current_sha<--`.

### 3.3 Phase 3: Pin Third-Party GitHub Actions
1. Replace mutable version tags (such as `@v4`) on third-party actions with their full 40-character commit SHA and a trailing version comment (for example `# v4.x.x`).

---

## 4. Rollback & Risks

- **Risk**: Developers might forget to format code locally without the compile hook.
  - **Mitigation**: Enforce `./gradlew ktfmtCheck` in `pr-ci.yaml` so unformatted Kotlin fails fast in CI.
- **Rollback**: Revert the workflow or `build.gradle.kts` edits independently if a CI step regresses.

---

## 5. Verification Checklist

- [ ] **Step 1**: Verify `./gradlew assembleDebug` does not modify tracked `.kt` files.
- [ ] **Step 2**: Confirm `build-tools;29.0.3` is absent from `.github/workflows/`.
- [ ] **Step 3**: Confirm `ci-draft-release.yml:136` expands `$current_sha`.
- [ ] **Step 4**: Verify all third-party actions in `.github/workflows/` use pinned commit SHAs.
