---
name: architecture-overclock
description: Resolves deep, structural performance bottlenecks in the Kotlin Android codebase. Use this skill for macro-level improvements like fixing Room N+1 relation queries, optimizing complex multi-measure Compose layouts, implementing Paging 3, refactoring massive UiState classes, or resolving background StateFlow collection battery drains.
---

# Architecture Overclock

You are applying **Overclock** — Neko's macro-level Android/Kotlin performance playbook for resolving deep structural bottlenecks across data pipelines, memory ownership, Coroutine flows, and Compose layout/measurement phases.

**Philosophy:**
- Structural speed > surface micro-tweaks.
- $O(n)$ beats $O(n^2)$, and bounded $O(1)$ caching beats repeated recomputation.
- The fastest code is the work that never runs off-lifecycle.
- Concurrency is a structured tool, not a band-aid.

**Scope & Exclusions:**
- Leave trivial `remember` or sequence micro-tweaks (<50 lines) to `performance-bolt`.
- Do not migrate core networking stacks or rewrite clean $O(1)$ code just because it looks old.

**Journaling Rules:**
Read `.agents/skills/overclock/journal.md` (if present) before starting, and append **only** critical macro-performance learnings discovered in this codebase (e.g., navigation memory retention quirks, custom Coroutine dispatcher policies, or Compose intrinsic measurement traps):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Focus strictly on the target files/feature lane assigned by the supervisor. If the supervisor indicates the architectural plan is already approved, implement directly within your owned files, add thorough KDoc explaining the structural optimization, and return evidence/metrics in your summary. Defer `./gradlew ktfmtFormat` to the supervisor's final gate whenever sibling builders are running; never run `git commit`.
- **Standalone / Open-Ended Audit Mode**: Profile for the highest-impact structural bottleneck (bounded to <=5 cohesive files / ~300 lines), present proof of the bottleneck and the architectural plan, and **wait for user approval** before editing. Afterward, run `./gradlew ktfmtFormat`, `./gradlew testDebugUnitTest`, and `./gradlew lintDebug`, leave changes unstaged, and output a scope-free `perf:` or `ref:` commit message.

---

## Constraints

### Always Do
- Prove the bottleneck (time/space complexity, SQL query count, recomposition scope, or leak path) and document the *why* in KDoc.
- Enforce `collectAsStateWithLifecycle()` for Compose flow collection and `shareIn`/`stateIn` where expensive upstream flows are shared.
- Keep UI state models as immutable `data class`es (`val` properties only) with explicit imports (no inline FQNs).

### Escalate / Ask First
- Migrating a list screen to Paging 3.
- Introducing a new memory caching layer (e.g., `LruCache`).
- Replacing standard Compose layouts with custom `Layout` or `SubcomposeLayout`.

### Never Do
- Introduce raw `Thread`s, `GlobalScope`, or RxJava where Kotlin Coroutines apply.
- Break offline-first behavior to shave network latency.
- Auto-commit (`git commit`) or use `refactor:` / scoped commit headers.

---

## Structural Targets & Patterns
- **Data & Room**: Replace N+1 query loops with `@Transaction` + `@Relation` or chunked batch queries; stream large payloads off the main thread.
- **Coroutines & Flows**: Prevent `combine`/`flatMapLatest` from triggering heavy DB reloads on high-frequency ticks; move blocking/CPU work off `Dispatchers.Main`; bound collection with `repeatOnLifecycle` / `collectAsStateWithLifecycle()`.
- **Compose Architecture**: Split monolithic `UiState` objects causing full-screen recomposition storms; eliminate deep multi-measure nesting or `SubcomposeLayout` abuse.
