# Technical Proposal: Remove Unused `kotlin-reflect` Dependency

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Build & Dependency Hygiene  
**Implementation State:** 🟡 Ready for Removal (Declared in Catalog, Zero Code Usages)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/kotlinx.versions.toml`](../../../gradle/kotlinx.versions.toml) (line 8) declares `reflect = { module = "org.jetbrains.kotlin:kotlin-reflect", version.ref = "kotlinVersion" }` inside the `kotlin` bundle (`kotlinx.bundles.kotlin`).
> A repo-wide search across `app/`, `core/`, `constants/`, and `baselineprofile/` shows no direct `kotlin.reflect` imports or reflection calls in app code.
>
> **What This Proposal Adds:**
> This proposal removes `org.jetbrains.kotlin:kotlin-reflect` from `gradle/kotlinx.versions.toml` and verifies that no transitive dependency requires it at runtime or in R8 builds.

---

## 1. Executive Summary & Vision

`kotlin-reflect` is a large library (roughly 2–3 MB uncompressed bytecode). Carrying it on the classpath slows compilation, adds unnecessary work for R8, and risks accidental runtime reflection in app code.

### The Objective
Remove `org.jetbrains.kotlin:kotlin-reflect` from `kotlinx.bundles.kotlin` in [`gradle/kotlinx.versions.toml`](../../../gradle/kotlinx.versions.toml) without breaking compilation, tests, or release builds.

### Key Highlights
1. **Smaller Classpath & Faster Builds**: Eliminates a multi-megabyte Kotlin runtime artifact from every build variant.
2. **Cleaner Dependency Graph**: Removes an unused library from `kotlinx.bundles.kotlin`.
3. **Zero Runtime Impact**: Neko uses `kotlinx.serialization` and Injekt rather than Kotlin reflection.

---

## 2. Dependency Removal Flow

```mermaid
flowchart LR
    Catalog["gradle/kotlinx.versions.toml\nreflect = kotlin-reflect"] --> Bundle["kotlinx.bundles.kotlin"]
    Bundle --> Remove["Remove reflect from\nlibrary & bundle"]
    Remove --> Verify["assembleDebug + R8\n+ testDebugUnitTest"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Confirm Zero Transitive or Runtime Reliance
1. Search all modules for `kotlin.reflect`, `::class.members`, `::class.constructors`, or `KClass` reflection APIs.
2. Check Gradle dependency insight (`./gradlew :app:dependencyInsight --dependency kotlin-reflect --configuration debugRuntimeClasspath`) to see whether any third-party library pulls it in transitively.

### 3.2 Phase 2: Remove from Version Catalog
1. Remove the `reflect` entry from [`gradle/kotlinx.versions.toml`](../../../gradle/kotlinx.versions.toml) (line 8).
2. Remove `"reflect"` from the `kotlin` bundle definition in the same file.

### 3.3 Phase 3: Verify Build & R8 Shrink
1. Run debug compilation, unit tests, and a release R8 build to ensure no missing-class warnings or runtime failures occur.
2. Update any baseline profile references only when the next scheduled baseline profile regeneration runs.

---

## 4. Rollback & Risks

- **Risk**: A third-party dependency may rely on `kotlin-reflect` transitively without declaring it.
  - **Mitigation**: Run `./gradlew testDebugUnitTest` and smoke-test release R8 builds (serialization, networking, Room, and settings screens).
- **Rollback**: Re-add the single `reflect` line to [`gradle/kotlinx.versions.toml`](../../../gradle/kotlinx.versions.toml) if a runtime `NoClassDefFoundError` appears.

---

## 5. Verification Checklist

- [ ] **Step 1**: Confirm zero direct `kotlin.reflect` imports remain in `app/`, `core/`, and `constants/`.
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew testDebugUnitTest`.
- [ ] **Step 3**: Run `./gradlew lintDebug`.
- [ ] **Step 4**: Verify a release R8 build launches and loads library, manga details, and settings without reflection errors.
