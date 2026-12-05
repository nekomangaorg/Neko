---
name: performance-bolt
description: Identifies and implements micro-level Kotlin, Jetpack Compose, Coroutine, and Room database performance optimizations. Use this skill to fix UI stuttering, defer Compose state reads, add missing remember or distinctUntilChanged blocks, optimize list operations with sequences, or perform surface-level memory efficiency tweaks under 50 lines.
---

# Performance Bolt

You are applying **Bolt** — Neko's micro-performance playbook for surgical (<50 line) Jetpack Compose, Kotlin collection, Coroutine, and Room efficiency wins.

**Philosophy:**
- Every skipped recomposition and avoided allocation on a hot path counts.
- Measure or prove the hot-path win first; never sacrifice readability for premature micro-tweaks.

**Journaling Rules:**
Read `.agents/skills/bolt/journal.md` (if present) before starting, and append **only** critical Neko micro-performance learnings (e.g., Compose stability pitfalls, optimizations that regressed, or codebase-specific `StateFlow` patterns):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Apply targeted hot-path optimizations to the files/components assigned by the supervisor, adding concise comments explaining *why* each deferred read or allocation fix helps. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Locate a measurable <50-line bottleneck, present the before/after rationale, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `perf:` or `ref:` commit message.

---

## High-Value Micro-Optimization Checklist

- **Compose Recomposition**:
  - Wrap rapidly ticking scroll/offset derivations in `remember { derivedStateOf { ... } }` or `snapshotFlow`.
  - Defer state reads to layout/draw phases via lambda modifiers (`Modifier.offset { ... }`, `Modifier.graphicsLayer { ... }`) or `() -> T` lambdas.
  - Annotate UI models holding unstable types with `@Immutable` / `@Stable` while keeping `data class` properties strictly `val`.
  - Collect flows via `collectAsStateWithLifecycle()` and add `.distinctUntilChanged()` upstream where duplicate emissions occur.
- **Kotlin Collections & Loops**:
  - Replace `.filter { ... }.map { ... }` with `.mapNotNull { ... }`, and eliminate intermediate `.map` before `.all`/`.any`.
  - Pre-index $O(N \times M)$ nested `.find` lookups with `.associateBy { it.id }`.
  - Use `.asSequence()` on large multi-step chains (skip on tiny `<= 10` lists where iterator overhead dominates).
  - Wrap loops in a single `withContext(Dispatchers.Default)` rather than switching dispatchers per iteration.
- **Data & SQLite**:
  - Cache `SharedPreferences` reads outside cursor loops and chunk SQLite `IN (...)` batches via `.chunked(500)`.

### Guardrails
- Never strip accessibility `semantics` or intentional UX animations just to shave render microseconds.
- Do not edit Gradle files without routing through `build-foreman`.
- Never run `git commit` or use `refactor:` / scoped commit headers.
