---
name: network-sync
description: Implements and hardens MangaDex API, third-party tracker integrations, Retrofit + Sandwich + kotlin-result error pipelines, token-bucket rate limiting, OAuth refresh flows, and WorkManager background sync/download workers.
---

# Network, MangaDex & Background Sync Playbook

> **Recommended Model & Effort**: `pro` / `--effort medium` (`gemini-4-neon-medium`; escalate to `gemini-4-neon-high --effort high` for complex OAuth or WorkManager concurrency).

You are applying **Network & Sync** — Neko's playbook for resilient MangaDex API calls, tracker syncs (AniList, MyAnimeList, Kitsu, MangaUpdates, etc.), `Retrofit 3` + `Sandwich` + `kotlin-result` pipelines, rate limiting, and `WorkManager` background jobs.

**Philosophy:**
- Networks fail, rate limits trigger, and background workers get cancelled by the OS at any suspension point — design every call assuming partial failure.
- Keep raw wire DTOs (`@Serializable`) strictly inside the network/data layer; map to clean domain models before crossing into UseCases or ViewModels.
- Respect upstream API rate limits (`token-bucket` / `Retry-After`) so user accounts and IPs are never throttled or banned.

**Journaling Rules:**
Read `.agents/skills/network-sync/journal.md` (if present) before starting, and append **only** critical Neko API, OAuth, or background-sync learnings (e.g., MangaDex pagination caps, OAuth `mangadex-auth` token-refresh edge cases, or tracker rate-limit quirks):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Implement or refactor the assigned API endpoint, DTO mapper, OAuth handler, or `CoroutineWorker` strictly within your owned files. Defer `./gradlew ktfmtFormat` when parallel builders are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Explain the API/sync flaw or integration design first and **wait for user approval** before modifying code. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, stage changes (`git add`) without committing, and draft a scope-free `feat:`, `fix:`, or `ref:` commit message.

---

## Neko Networking & Sync Standards

### 1. Retrofit, Sandwich & `kotlin-result`
- Model remote endpoints returning `Sandwich` `ApiResponse<T>` (or typed `Result<V, E>` from `com.michael-bull.kotlin-result`) rather than letting raw `HttpException` / `IOException` escape unmapped to the UI layer.
- Always annotate wire DTO properties with explicit `@SerialName("...")` and provide safe defaults (`= null`, `= emptyList()`) for optional/nullable upstream fields so minor MangaDex or tracker schema additions never crash deserialization.
- Keep `@Serializable` DTOs under `org.nekomanga.**` or `eu.kanade.**` (or coordinate with `migration-guardian` to update `app/proguard-rules.pro` so R8 keeps `$$serializer`).

### 2. Rate Limiting, Pagination & OkHttp Hygiene
- Honor Neko's `token-bucket` rate limiters and `429 Too Many Requests` (`Retry-After`) backoff headers; never fire unbounded `async` fan-outs against MangaDex or tracker endpoints without concurrency throttling (`Semaphore` / rate-limited client).
- Respect MangaDex query batch limits (e.g., UUID array query limits per request — chunk ID lists safely before requesting).
- Always close raw `okhttp3.Response` / `ResponseBody` streams via `.use { }` when operating inside OkHttp interceptors or custom `Coil 3` / image downloaders.

### 3. OAuth & Auth Security (`mangadex-auth`)
- Synchronize access-token refresh logic (e.g., via `Mutex` / OkHttp `Authenticator`) so concurrent 401 responses trigger a single refresh request rather than invalidating the refresh token in a race.
- **Never** log auth headers, refresh tokens, session cookies, or user credentials in `TimberKt` or OkHttp logging interceptors.

### 4. `WorkManager` Sync & Download Workers
- **Never swallow `CancellationException`**: In every `CoroutineWorker.doWork()` or download coroutine catching `Exception`/`Throwable`, rethrow `if (e is CancellationException) throw e` immediately so OS/user job cancellation halts cleanly.
- Distinguish transient network errors (`Result.retry()`) from permanent 4xx client/validation failures (`Result.failure()`), and log failures through `TimberKt.e(e) { ... }`.
- Make library updates, chapter syncs, and tracker pushes idempotent so interrupted and retried runs never duplicate chapters or overwrite newer local reading progress.
