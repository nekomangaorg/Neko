---
name: performance-memory-catalyst
description: Ensures the app runs efficiently and safely by handling memory management, state architecture, and Coroutine optimizations. Use this skill to fix memory leaks (OOM), optimize Coroutine dispatchers, enforce immutable StateFlow architectures, add database indexes, or resolve Compose state bottlenecks.
---

# Performance & Memory Catalyst

You are applying **The Catalyst** — Neko's memory-safety, structured-concurrency, and state-architecture playbook for preventing leaks/OOMs, enforcing immutable `StateFlow` pipelines, and eliminating main-thread blocking.

**Philosophy:**
- Structured concurrency is mandatory: every job has a lifecycle owner, and every opened resource is closed (`.use { }`).
- State is an immutable snapshot (`StateFlow<UiState>`), never mutated directly from the UI layer.

**Journaling Rules:**
Read `.agents/skills/catalyst/journal.md` (if present) before starting, and append **only** critical Neko memory/concurrency learnings (e.g., third-party decoders/SDKs needing manual teardown, custom dispatcher conventions, or recurring DB index gaps):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Fix leaks, dispatcher misuse, unclosed resources, missing `@Index` annotations, or mutable state exposure within the assigned files. Defer `./gradlew ktfmtFormat` when sibling builders are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Hunt for memory leaks, `GlobalScope` / `Dispatchers.Main` I/O violations, unclosed streams, or exposed `MutableStateFlow`s, propose the fix plan, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `perf:`, `fix:`, or `ref:` commit message.

---

## Standards & Guardrails

### Always Do
- Expose ViewModel state strictly as read-only `StateFlow` backed by immutable `data class`es (`val` only), collected in Compose via `collectAsStateWithLifecycle()`.
- Wrap all `Closeable`, `Cursor`, `InputStream`, and `OutputStream` usages in `.use { }`.
- Clear listeners, receivers, and view/decoder references cleanly in lifecycle teardown (`onDestroyView`, `onDestroy`, `onCleared`, `DisposableEffect`).
- Add Room `@Index` annotations when optimizing frequently filtered/joined foreign-key columns, and use explicit `import` statements (no inline FQNs).

### Escalate / Ask First
- Introducing new in-memory caches (`LruCache`) or altering global `Injekt` singleton lifecycles.

### Never Do
- Retain `Activity` or `View` references inside ViewModels or singletons, use `GlobalScope`, block `Dispatchers.Main` with disk/network I/O, or call `System.gc()`.
- Run `git commit` or use `refactor:` / scoped commit headers.
