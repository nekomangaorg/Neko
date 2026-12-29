# Technical Proposal: Remove Retrofit Scalars Converter Dependency

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Network & Dependency Hygiene  
**Implementation State:** 🟡 Ready for Removal (Single Usage in `NetworkServices.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) (line 92) declares `retrofit-scalars = { module = "com.squareup.retrofit2:converter-scalars", version.ref = "retrofitVersion" }`.
> It is used in only one file: [`app/src/main/java/eu/kanade/tachiyomi/network/services/NetworkServices.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/services/NetworkServices.kt) (line 11: `import retrofit2.converter.scalars.ScalarsConverterFactory`; lines 18–20: `scalarsRetrofitClient`; line 66: usage).
>
> **What This Proposal Adds:**
> This proposal replaces `ScalarsConverterFactory` and `scalarsRetrofitClient` with `okhttp3.ResponseBody` or a direct OkHttp call, then removes `retrofit-scalars` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and `app/build.gradle.kts`.

---

## 1. Executive Summary & Vision

Maintaining a separate `Retrofit` instance and external converter artifact solely for plain-text responses adds unnecessary dependency and initialization overhead. `ResponseBody.string()` (already built into OkHttp/Retrofit) handles raw text responses directly.

### The Objective
Eliminate `com.squareup.retrofit2:converter-scalars` and `scalarsRetrofitClient` in [`NetworkServices.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/services/NetworkServices.kt) while keeping identical response parsing behavior.

### Key Highlights
1. **Fewer Dependencies**: Removes `retrofit-scalars` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml).
2. **Simpler Network Layer**: Drops the dedicated `scalarsRetrofitClient` builder in `NetworkServices.kt`.
3. **Zero New Libraries**: Uses OkHttp's built-in `ResponseBody` or `client.newCall(...)`.

---

## 2. Migration Flow

```mermaid
flowchart LR
    Old["scalarsRetrofitClient\n+ ScalarsConverterFactory\n(NetworkServices.kt:18-20, 66)"] --> New["ResponseBody / Direct OkHttp Call"]
    New --> Remove["Remove retrofit-scalars from\ngradle/libs.versions.toml"]
    Remove --> Verify["assembleDebug + Unit Tests\n+ Network Smoke Test"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Replace Scalar Endpoint Return Type
1. Inspect the service created from `scalarsRetrofitClient` at [`NetworkServices.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/services/NetworkServices.kt) (line 66).
2. Change the Retrofit method return type to `ResponseBody` (and read `body.string()` inside `use { ... }`) or replace the single endpoint with a direct OkHttp call.

### 3.2 Phase 2: Remove `scalarsRetrofitClient`
1. Delete `scalarsRetrofitClient` (lines 18–20) and `import retrofit2.converter.scalars.ScalarsConverterFactory` (line 11) from [`NetworkServices.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/services/NetworkServices.kt).

### 3.3 Phase 3: Remove Dependency
1. Remove `retrofit-scalars` from [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) (line 92).
2. Remove the matching reference from `app/build.gradle.kts`.

---

## 4. Rollback & Risks

- **Risk**: Forgetting to close `ResponseBody` could leak connections.
  - **Mitigation**: Always read `ResponseBody` inside Kotlin's `.use { it.string() }` block.
- **Rollback**: Restore `retrofit-scalars` in [`gradle/libs.versions.toml`](../../../gradle/libs.versions.toml) and revert [`NetworkServices.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/services/NetworkServices.kt).

---

## 5. Verification Checklist

- [ ] **Step 1**: Confirm zero `converter.scalars` or `ScalarsConverterFactory` references remain.
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew lintDebug`.
- [ ] **Step 3**: Run `./gradlew testDebugUnitTest`.
- [ ] **Step 4**: Smoke-test the affected network endpoint to confirm plain-text responses parse properly.
