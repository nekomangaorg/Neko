# Technical Proposal: Replace Blocking `runBlocking` / `synchronized` Token Refreshers with Single-Flight Coroutine `Mutex`

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Network Reliability & Concurrency  
**Implementation State:** 🔴 Completely New Migration (Blocking `runBlocking` & `synchronized(this)` Active in Auth Interceptors)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> - [`MangaDexTokenAuthenticator.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/MangaDexTokenAuthenticator.kt) calls `kotlinx.coroutines.runBlocking` directly inside OkHttp's `Authenticator.authenticate(...)`.
> - [`MyAnimeListInterceptor.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/track/myanimelist/MyAnimeListInterceptor.kt) wraps token refresh in `synchronized(this)` inside an OkHttp `Interceptor`.
> - AniList and MangaBaka handle OAuth token state independently with inconsistent expiry and retry semantics.
>
> **What This Proposal Adds:**
> This proposal introduces a shared, testable `SingleFlightTokenRefresher` in `:core` that coalesces concurrent 401 refresh bursts into a single in-flight refresh, enforces bounded retry caps, and cleanly separates OkHttp's synchronous callback boundary from coroutine refresh execution.

---

## 1. Executive Summary & Vision

When Neko fires 5–10 parallel API requests (for example, during a library update, cover fetch, or tracker sync) right after an access token expires, all requests receive HTTP `401 Unauthorized` simultaneously:

1. **Duplicate Refresh Storms**: Without strict single-flight coalescing + stale-token comparison, multiple requests trigger parallel refresh-token POSTs. OAuth providers that rotate refresh tokens (such as MangaDex, MyAnimeList, and MangaBaka) immediately revoke the session on the second refresh attempt, logging the user out unexpectedly.
2. **Thread-Pool Contention**: Holding Java `synchronized(this)` monitors across blocking network I/O or calling unbounded `runBlocking` inside OkHttp dispatcher threads can starve OkHttp's connection/dispatcher pool and delay unrelated requests.

### The Objective
Standardize OAuth token refresh across MangaDex, MyAnimeList, MangaBaka, and AniList on a reusable, coroutine-backed **Single-Flight Token Refresher** with stale-token short-circuiting and strict retry limits.

---

## 2. Architectural Design

```mermaid
sequenceDiagram
    participant R1 as Concurrent Request #1 (Token A)
    participant R2 as Concurrent Request #2 (Token A)
    participant Auth as SingleFlightTokenRefresher (Mutex)
    participant IdP as OAuth Token Endpoint

    R1->>Auth: refreshIfNeeded(failedToken = A)
    R2->>Auth: refreshIfNeeded(failedToken = A)
    Note over Auth: R1 acquires Mutex; R2 suspends/waits
    Auth->>IdP: POST /token (Refresh once)
    IdP-->>Auth: New Token B (persisted)
    Auth-->>R1: Return Token B
    Note over Auth: R2 enters Mutex; sees currentToken (B) != failedToken (A)
    Auth-->>R2: Immediately return Token B (0 extra HTTP calls)
```

---

## 3. Technical Specifications

Create `org.nekomanga.core.network.auth.SingleFlightTokenRefresher` in `:core`:

```kotlin
class SingleFlightTokenRefresher<T>(
    private val currentToken: () -> T?,
    private val isTokenMatch: (current: T?, failed: T?) -> Boolean,
    private val performRefresh: suspend () -> T?,
) {
    private val mutex = Mutex()

    suspend fun refreshIfNeeded(failedToken: T?): T? =
        mutex.withLock {
            val latest = currentToken()
            if (latest != null && !isTokenMatch(latest, failedToken)) {
                return@withLock latest
            }
            performRefresh()
        }
}
```

### Key Safeguards
1. **Stale-Token Short-Circuit**: If Request #1 already refreshed `Token A -> Token B`, Request #2 immediately reuses `Token B` without hitting the OAuth server again.
2. **Bounded Retry Guard**: Inspect `response.priorResponseCount` in every OkHttp `Authenticator` and abort after at most `1` retry (`if (responseCount(response) >= 2) return null`) to prevent infinite 401 loops.
3. **Dedicated Refresh Dispatcher**: Execute token-refresh network calls on a dedicated OkHttp client / `Dispatchers.IO` scope (never sharing the same `Authenticator` recursively) with a hard 15-second timeout (`withTimeoutOrNull`), always rethrowing `CancellationException`.
4. **Unified Auth Expiry Flag**: On permanent `400 invalid_grant` / revoked refresh token errors, mark `trackAuthExpired(service)` (or MangaDex session expired) once and post a single user-actionable notification rather than spamming logs.

---

## 4. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `SingleFlightTokenRefresher` and `responseCount` helper in `:core` with comprehensive concurrent coroutine unit tests (`runTest` + `async` burst of 10 simultaneous 401s).
- [ ] **Step 2**: Migrate [`MangaDexTokenAuthenticator.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/network/MangaDexTokenAuthenticator.kt) to `SingleFlightTokenRefresher`.
- [ ] **Step 3**: Migrate [`MyAnimeListInterceptor.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/data/track/myanimelist/MyAnimeListInterceptor.kt) from `synchronized(this)` to `SingleFlightTokenRefresher`.
- [ ] **Step 4**: Audit MangaBaka and AniList token refreshers to adopt the same single-flight pattern and `invalid_grant` expiry handling.
- [ ] **Step 5**: Add MockWebServer / unit tests verifying exactly 1 refresh HTTP call under 10 concurrent 401s, retry-loop termination after 2 attempts, and clean handling of revoked tokens.
