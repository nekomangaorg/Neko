# Technical Proposal: Replace Archived `compose-webview` with an Owned `AndroidView(WebView)` Wrapper

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Dependency & WebView Modernization  
**Implementation State:** 🔴 Completely New Migration (2 Consumer Files: `WebViewScreen.kt` & `WebviewTopBar.kt`)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) includes `compose-webview = "io.github.kevinnzou:compose-webview:0.33.6"`, an archived fork of Google's deprecated `accompanist-webview`. Only two files import it: [`WebViewScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/WebViewScreen.kt) (using `AccompanistWebViewClient`, `LoadingState`, `WebView`, `rememberWebViewNavigator`, `rememberWebViewState`) and [`WebviewTopBar.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/webview/WebviewTopBar.kt).
>
> **What This Proposal Adds:**
> This proposal replaces `io.github.kevinnzou:compose-webview` with a lean, owned `NekoWebView` Compose component built directly on `AndroidView(::WebView)` and removes the unmaintained dependency.

---

## 1. Executive Summary & Vision

`io.github.kevinnzou:compose-webview:0.33.6` is no longer maintained and compiles against an older Compose runtime. Future Compose upgrades can break it with binary incompatibilities or focus/back-navigation regressions. Because Neko uses it in only two files, owning a small ~150-line `AndroidView` wrapper eliminates upstream abandonment risk and gives full control over Cloudflare/WAF cookie syncing and `WebView` teardown.

### The Objective
Build an owned `NekoWebView`, `NekoWebViewState`, and `NekoWebViewNavigator` inside `org.nekomanga.presentation.screens.webview`, swap `WebViewScreen` and `WebviewTopBar` onto it, and delete `compose-webview`.

---

## 2. Architectural Design

```mermaid
graph TD
    Screen[WebViewScreen.kt] --> TopBar[WebviewTopBar.kt]
    Screen --> NekoWV["NekoWebView (AndroidView Wrapper)"]
    Screen --> State[NekoWebViewState]
    Screen --> Nav[NekoWebViewNavigator]

    Nav -->|"Back / Forward / Reload / Stop"| NekoWV
    NekoWV -->|"LoadingProgress, Title, URL, SSL State"| State
    NekoWV --> Client["SecureWebViewClient + Cookie Sync"]
```

---

## 3. Component Specifications

Create `org.nekomanga.presentation.screens.webview.NekoWebView.kt`:

1. **`NekoWebViewLoadingState`**: Sealed interface (`Initializing`, `Loading(progress: Float)`, `Finished`) replacing `com.kevinnzou.web.LoadingState`.
2. **`NekoWebViewState`**: Holds `lastLoadedUrl`, `pageTitle`, `loadingState`, `canGoBack`, `canGoForward`, and `errorsForCurrentRequest` via Compose state snapshots.
3. **`NekoWebViewNavigator`**: Emits navigation commands (`navigateBack`, `navigateForward`, `reload`, `stopLoading`, `loadUrl`) through a `MutableSharedFlow` collected safely inside `LaunchedEffect`.
4. **`NekoWebView` Composable**:
   - Hosts an `AndroidView(factory = { ... }, update = { ... }, onRelease = { webView -> ... })`.
   - Applies Neko's headers, user-agent, JavaScript/DOM storage settings, and `WebViewClient` / `WebChromeClient` (updating progress bar and page title cleanly).
   - Handles system back navigation via `BackHandler(enabled = state.canGoBack) { navigator.navigateBack() }`.
   - Cleans up reliably in `onRelease` (`stopLoading()`, detach client, `removeAllViews()`, `destroy()`) to prevent Activity/WebView memory leaks.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `NekoWebView`, `NekoWebViewState`, and `NekoWebViewNavigator` in `org.nekomanga.presentation.screens.webview`.
- [ ] **Step 2**: Update [`WebViewScreen.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/WebViewScreen.kt) and [`WebviewTopBar.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/webview/WebviewTopBar.kt) to use the owned wrapper, preserving headers, cookie sync, share, open-in-browser, and clear-cookies actions.
- [ ] **Step 3**: Remove `compose-webview` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml).
- [ ] **Step 4**: Verify in-app WebView browsing, Cloudflare WAF cookie capture, MangaUpdates 429 handling, rotation/lifecycle cleanup, and `./gradlew testDebugUnitTest lintDebug`.
