# Technical Proposal: Upgrade `androidx.biometric` and Unify Auth Prompt

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Security & Dependency Modernization  
**Implementation State:** 🟡 Ready for Upgrade (`biometric-ktx:1.2.0-alpha05` in Catalog)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) (line 22) pins `biometric = "androidx.biometric:biometric-ktx:1.2.0-alpha05"` inside the `androidx` bundle (line 46).
> Biometric APIs are used in three security files:
> - [`app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/SecureActivityDelegate.kt) (line 8)
> - [`app/src/main/java/eu/kanade/tachiyomi/ui/security/BiometricActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/BiometricActivity.kt) (lines 4–5, 20, 57)
> - [`app/src/main/java/eu/kanade/tachiyomi/util/system/AuthenticatorUtil.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/system/AuthenticatorUtil.kt) (lines 5–10, 21–85)
>
> **What This Proposal Adds:**
> This proposal upgrades from the alpha `biometric-ktx:1.2.0-alpha05` artifact to the stable `androidx.biometric:biometric` release and unifies prompt launching between `BiometricActivity.kt` and `AuthenticatorUtil.kt`.

---

## 1. Executive Summary & Vision

`androidx.biometric:biometric-ktx:1.2.0-alpha05` is an unmaintained alpha release. In addition, Neko currently splits biometric prompt logic between `BiometricActivity.kt` (direct `BiometricPrompt`) and `AuthenticatorUtil.kt` (`startClass2BiometricOrCredentialAuthentication`), which duplicates error handling and authenticator flags.

### The Objective
Upgrade `biometric` in [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) to stable `androidx.biometric:biometric` and consolidate auth prompt logic into one shared flow.

### Key Highlights
1. **Stable Artifact**: Replaces `biometric-ktx:1.2.0-alpha05` with stable `androidx.biometric:biometric`.
2. **Unified Prompt Logic**: Removes duplicated `BiometricPrompt` setup across `BiometricActivity.kt` and `AuthenticatorUtil.kt`.
3. **Consistent Error Handling**: Ensures cancellation, lockout, and credential fallback behave identically everywhere.

---

## 2. Unification Architecture

```mermaid
flowchart LR
    Catalog["gradle/androidx.versions.toml\nbiometric-ktx:1.2.0-alpha05"] --> Stable["Stable androidx.biometric:biometric"]
    BiometricAct["BiometricActivity.kt"] --> Shared["Unified AuthenticatorUtil\nPrompt Builder & Callback"]
    AuthUtil["AuthenticatorUtil.kt"] --> Shared
    SecureDel["SecureActivityDelegate.kt"] --> Shared
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Upgrade Version Catalog
1. Replace `biometric = "androidx.biometric:biometric-ktx:1.2.0-alpha05"` in [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) (line 22) with the latest stable `androidx.biometric:biometric` version.
2. Confirm no `-ktx`-only extensions are required after switching.

### 3.2 Phase 2: Unify `BiometricActivity.kt` and `AuthenticatorUtil.kt`
1. Extract shared `BiometricPrompt.PromptInfo` configuration (allowed authenticators, titles, subtitles) into [`AuthenticatorUtil.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/util/system/AuthenticatorUtil.kt).
2. Update [`BiometricActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/security/BiometricActivity.kt) to reuse the shared prompt builder and callback handling.
3. Replace `startClass2BiometricOrCredentialAuthentication` if dropped in the stable artifact with the standard `BiometricPrompt` API.

### 3.3 Phase 3: Verify Lock & Settings Flows
1. Test enabling/disabling biometric lock in `SecuritySettingsScreen.kt`.
2. Test unlocking with fingerprint, face, and device credential (PIN/pattern/password).

---

## 4. Rollback & Risks

- **Risk**: Differences in `BIOMETRIC_WEAK` vs `DEVICE_CREDENTIAL` handling across Android versions could break unlock on older devices.
  - **Mitigation**: Test both API 28–29 (legacy fallback) and API 30+ (unified `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`).
- **Rollback**: Restore `biometric-ktx:1.2.0-alpha05` in [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml) and revert the `AuthenticatorUtil.kt` / `BiometricActivity.kt` edits.

---

## 5. Verification Checklist

- [ ] **Step 1**: Verify `biometric-ktx` alpha is removed from [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml).
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew lintDebug`.
- [ ] **Step 3**: Run `./gradlew testDebugUnitTest`.
- [ ] **Step 4**: Manually test app lock with biometric, cancel, error lockout, and device credential fallback.
