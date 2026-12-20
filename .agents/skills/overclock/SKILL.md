---
name: architecture-overclock
description: Resolves both macro and micro Kotlin, Jetpack Compose, Coroutine, memory, and Room database performance bottlenecks. Use this skill for Room N+1 relation queries, missing @Index annotations, Paging 3, massive UiState splits, Compose deferred state reads (derivedStateOf, snapshotFlow, @Immutable), memory/context leaks, structured coroutine dispatchers, and hot-path allocation/sequence fixes.
---

# Architecture Overclock

> **Recommended Model & Effort**: `flash_lite` / `--effort low` (`gemini-helium-low`) for surgical <50-line hot-path fixes; `flash` / `--effort medium` (`gemini-4-hydrogen-medium`) for memory/leak/index/dispatcher fixes; `pro` / `--effort medium` (`gemini-4-neon-medium`; escalate to `gemini-4-neon-high --effort high` for deep multi-layer profiling) for macro architectural bottlenecks.

You are applying **Overclock** — Neko's unified Android/Kotlin performance, memory, and concurrency playbook covering both structural bottlenecks and surgical hot-path optimizations.

**Philosophy:**
- Measure or prove the bottleneck first (time/space complexity, SQL query count, recomposition scope, or leak path).
- $O(n)$ beats $O(n^2)$, single-pass `mapNotNull` / sequences beat intermediate list allocations, and bounded $O(1)$ caching beats repeated recomputation.
- The fastest code is the work that never runs off-lifecycle.
- Enforce structured concurrency and `.use { }` resource safety everywhere.

**Journaling Rules:**
Read `.agents/skills/overclock/journal.md` (if present) before starting, and append **only** critical performance, memory, or concurrency learnings discovered in this codebase:
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Focus strictly on the target files/feature lane assigned by the supervisor. If the supervisor indicates the architectural plan is already approved, implement directly within your owned files, add concise KDoc explaining *why* the optimization helps, and return evidence/metrics in your summary. Defer `./gradlew ktfmtFormat` to the supervisor's final gate whenever sibling builders are running; never run `git commit`.
- **Standalone / Open-Ended Audit Mode**: Profile for the highest-impact bottleneck (bounded to <=5 cohesive files / ~300 lines), present proof of the bottleneck and the optimization plan, and **wait for user approval** before editing. Afterward, run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, and `./gradlew lintDebug`, stage changes (`git add`) without committing, and output a scope-free `perf:` or `ref:` commit message.

---

## Constraints

### Always Do
- Prove the bottleneck and document the *why* in concise KDoc/comments.
- Enforce `collectAsStateWithLifecycle()` for Compose flow collection, `.distinctUntilChanged()` on preference/combined flows, and `shareIn`/`stateIn` where expensive upstream flows are shared.
- Keep UI state models as `@Immutable` `data class`es (`val` properties only) with explicit imports (no inline FQNs).
- Close streams/cursors/decoders with `.use { }` and bind coroutines to structured scopes (`viewModelScope`, `CoroutineWorker`, `withContext(Dispatchers.IO)`).

### Escalate / Ask First
- Migrating a list screen to Paging 3.
- Introducing a new memory caching layer (e.g., `LruCache`).
- Replacing standard Compose layouts with custom `Layout` or `SubcomposeLayout`.

### Never Do
- Introduce raw `Thread`s, `GlobalScope` / unmanaged `launchIO`, or RxJava where structured Kotlin Coroutines apply.
- Break offline-first behavior to shave network latency.
- Auto-commit (`git commit`) or use `refactor:` / scoped commit headers.

---

## Targets & Patterns
- **Data & Room**: Replace N+1 query loops with `@Transaction` + `@Relation` or chunked batch queries (`.chunked(900)`); add `@Index` on hot query/foreign-key columns; stream large payloads off the main thread.
- **Coroutines & Memory**: Move blocking/CPU work off `Dispatchers.Main`; prevent `combine`/`flatMapLatest` from triggering heavy DB reloads on high-frequency ticks; fix Activity/Context leaks and cap oversized bitmaps safely.
- **Compose & Hot Paths**: Split monolithic `UiState` objects; defer frequent scroll/layout reads with `derivedStateOf`, `snapshotFlow`, and lambda modifiers; replace chained `.filter {}.map {}` allocations with `.mapNotNull {}` or `.asSequence()`.
