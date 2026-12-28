# Technical Proposal: Consolidate OAuth Login Activities into AndroidX Custom Tabs & Single Callback Activity

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Auth & Security Modernization  
**Implementation State:** 🔴 Completely New Migration (4 Separate OAuth Activities + Raw Browser Launches)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko currently declares four separate OAuth callback activities extending [`BaseOAuthLoginActivity.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/ui/setting/logins/BaseOAuthLoginActivity.kt): `AnilistLoginActivity`, `MangaBakaLoginActivity`, `MyAnimeListLoginActivity`, and `MangaDexLoginActivity`. Settings screens launch authentication via raw external browser intents (`context.openInBrowser(...)` / `openInFirefox(...)`), even though `androidx.browser:browser:1.10.0` is already declared in [`gradle/androidx.versions.toml`](../../../gradle/androidx.versions.toml).
>
> **What This Proposal Adds:**
> This proposal introduces an `OAuthBrowserLauncher` backed by AndroidX `CustomTabsIntent` (with safe browser fallback) and consolidates the four callback activities into a single `OAuthCallbackActivity` with clean URI-host routing.

---

## 1. Executive Summary & Vision

Launching an external browser for OAuth bounces users out of Neko into a separate browser app, leaves orphan browser tabs behind, and duplicates manifest/activity boilerplate across every OAuth provider. AndroidX Custom Tabs (`androidx.browser:browser`) solves this by displaying a secure, cookie-sharing browser sheet directly inside Neko's task stack (RFC 8252 OAuth 2.0 best practice for native mobile apps).

### The Objective
Standardize MangaDex, AniList, MyAnimeList, and MangaBaka OAuth sign-in on `CustomTabsIntent` and collapse the four `BaseOAuthLoginActivity` subclasses into one `OAuthCallbackActivity`.

### Key Highlights
1. **In-App OAuth UX**: Opens auth pages in a themed Custom Tab matching Neko's toolbar color and closes automatically upon redirect back into Neko.
2. **Existing Cookies Preserved**: Shares cookies with the user's default browser (Chrome, Firefox, Brave, etc.) so already-logged-in users authorize in one tap.
3. **Single Callback Activity**: Routes `neko://mangadex-auth`, `neko://anilist-auth`, `neko://myanimelist-auth`, and `neko://mangabaka-auth` (preserving every existing redirect URI verbatim so zero OAuth client registrations need to change) through one `OAuthCallbackActivity` + `HandleOAuthCallbackUseCase`.
4. **PKCE & State Validation**: Centralizes CSRF `state` verification, PKCE verifier cleanup, and user-facing error toasts/snackbars.

---

## 2. Authentication Flow

```mermaid
sequenceDiagram
    participant Settings as Settings Screen (MangaDex / Tracking)
    participant Launcher as OAuthBrowserLauncher (CustomTabsIntent)
    participant IdP as OAuth Provider (MangaDex / AniList / MAL / MangaBaka)
    participant Callback as OAuthCallbackActivity
    participant UseCase as HandleOAuthCallbackUseCase

    Settings->>Launcher: launchAuth(authUrl)
    Launcher->>IdP: Open Custom Tab (fallback to ACTION_VIEW)
    IdP-->>Callback: Redirect to neko://<provider>-auth?code=...&state=...
    Callback->>UseCase: Dispatch by URI host / scheme
    UseCase-->>Callback: Result<Unit, ResultError>
    Callback->>Settings: Return to existing task (FLAG_ACTIVITY_CLEAR_TOP)
```

---

## 3. Technical Specifications

1. **`OAuthBrowserLauncher`**:
   - Builds a `CustomTabsIntent` with `CustomTabColorSchemeParams` matching the current theme, `setShowTitle(true)`, and `setShareState(CustomTabsIntent.SHARE_STATE_OFF)`.
   - Falls back gracefully to `context.openInBrowser(url)` if no Custom Tabs provider is installed on the device.
   - Keeps the debug Firefox override optional via a debug flag rather than hardcoding `BuildConfig.DEBUG -> openInFirefox` in UI code (`MangaDexSettingsScreen.kt`).
2. **`OAuthCallbackActivity` & `HandleOAuthCallbackUseCase`**:
   - Registers all four existing `<intent-filter>` entries under one `OAuthCallbackActivity` in [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml) with `android:launchMode="singleTask"` so redirect URIs remain 100% identical to registered provider configs.
   - Extracts provider routing, token exchange, and error logging (`TimberKt`) into testable `HandleOAuthCallbackUseCase` (Constructor-injected via Injekt).
   - Deletes `AnilistLoginActivity`, `MangaBakaLoginActivity`, `MyAnimeListLoginActivity`, `MangaDexLoginActivity`, and `BaseOAuthLoginActivity` once all four flows are migrated.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `OAuthBrowserLauncher` using `androidx.browser:browser` with fallback when no Custom Tabs provider exists.
- [ ] **Step 2**: Implement `HandleOAuthCallbackUseCase` and `OAuthCallbackActivity` preserving every existing `neko://` redirect URI.
- [ ] **Step 3**: Update [`MangaDexSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/MangaDexSettingsScreen.kt) and [`TrackingSettingsScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/settings/screens/TrackingSettingsScreen.kt) to launch OAuth through `OAuthBrowserLauncher`.
- [ ] **Step 4**: Remove the 4 legacy `BaseOAuthLoginActivity` subclasses and update [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml).
- [ ] **Step 5**: Add unit tests for URI host routing, missing/error query parameters, cancelled OAuth redirects, and token-exchange failure handling.
