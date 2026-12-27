# Technical Proposal: Migrate `buildSrc` & `subprojects {}` to Gradle Convention Plugins (`build-logic`)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 4.0 Build Modernization  
**Implementation State:** 🔴 Completely New Migration (`buildSrc/` and Root `subprojects {}` Blocks Active)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`buildSrc/src/main/kotlin/AndroidConfig.kt`](../../../buildSrc/src/main/kotlin/AndroidConfig.kt) and `Commands.kt` store shared SDK constants and shell helpers, while root [`build.gradle.kts`](../../../build.gradle.kts) applies shared Android, Kotlin, and formatting rules via `subprojects {}` cross-project configuration blocks.
>
> **What This Proposal Adds:**
> This proposal replaces `buildSrc/` and `subprojects {}` with an included Gradle composite build (`build-logic/`) exposing typed convention plugins (`neko.android.application`, `neko.android.library`, `neko.kotlin.jvm`, `neko.android.compose`, `neko.code.quality`).

---

## 1. Executive Summary & Vision

Using `buildSrc/` plus `subprojects {}` has three well-known Gradle drawbacks:

1. **Full Cache Invalidation**: Editing any file inside `buildSrc/` invalidates the Gradle build cache for every task across every module.
2. **Blocks Gradle Project Isolation**: `subprojects {}` mutates child projects from the root project, which breaks Gradle's Project Isolation and slows configuration phase performance.
3. **Scales Poorly with Modularization**: Adding `:domain` and `:data` modules (see [Extract `:domain` and `:data` Modules from `:app`](modularize_domain_and_data_modules_proposal.md)) becomes noisy without reusable convention plugins.

### The Objective
Move shared build configuration into an included `build-logic/` composite build with explicit per-module plugin application, retiring `buildSrc/` and `subprojects {}`.

---

## 2. Target Build Architecture

```mermaid
graph TD
    Settings[settings.gradle.kts] -->|"includeBuild(build-logic)"| BL["build-logic/convention"]
    BL --> P1[neko.android.application]
    BL --> P2[neko.android.library]
    BL --> P3[neko.android.compose]
    BL --> P4[neko.kotlin.jvm]
    BL --> P5[neko.code.quality]

    App[:app] --> P1
    App --> P3
    App --> P5
    Core[:core] --> P2
    Core --> P5
    Constants[:constants] --> P4
    Constants --> P5
```

---

## 3. Convention Plugin Specifications

Create `build-logic/settings.gradle.kts` (importing Neko's existing `gradle/*.versions.toml` catalogs) and `build-logic/convention/build.gradle.kts`:

1. **`neko.android.application`**: Configures `compileSdk`, `minSdk`, `targetSdk`, Java 17 / `JvmTarget.JVM_17`, and core library desugaring.
2. **`neko.android.library`**: Configures shared library SDK versions, JVM target, and default test options for `:core` (and future `:data`).
3. **`neko.kotlin.jvm`**: Configures pure JVM modules (`:constants`, future `:domain`).
4. **`neko.android.compose`**: Configures Compose compiler plugin, shared `freeCompilerArgs` project-wide `@OptIn` flags, and Compose stability metrics / compiler config file.
5. **`neko.code.quality`**: Configures `ktfmt` and `detekt` uniformly per module without root `subprojects {}`.
6. **Version-Info Helper**: Move git commit count / SHA helpers from `buildSrc/.../Commands.kt` into a Configuration-Cache-compatible `ValueSource` provider inside `build-logic/`.

---

## 4. Phased Migration Plan

- [ ] **Step 1**: Scaffold `build-logic/` composite build in [`settings.gradle.kts`](../../../settings.gradle.kts) and implement `neko.code.quality` and `neko.kotlin.jvm` first.
- [ ] **Step 2**: Implement `neko.android.library`, `neko.android.application`, and `neko.android.compose`, migrating `AndroidConfig` constants and Configuration-Cache-safe `Commands` `ValueSource`.
- [ ] **Step 3**: Apply the convention plugins explicitly in `:app`, `:core`, `:constants`, and `:baselineprofile`, removing `subprojects {}` from root [`build.gradle.kts`](../../../build.gradle.kts).
- [ ] **Step 4**: Delete `buildSrc/` once zero references remain.
- [ ] **Step 5**: Verify `./gradlew assembleDebug testDebugUnitTest lintDebug ktfmtCheck --configuration-cache` passes with zero configuration-cache violations.
