---
name: code-steward
description: Maintains Kotlin codebase health, idiomatic style, modern API usage, and security/bloat hygiene. Use this skill to fix code smells, update deprecated APIs, resolve outdated TODOs, flatten nested logic, fix lint/detekt warnings, remove dead code or unused resources, replace silent catch blocks with TimberKt, convert heavy assets to WebP, and scrub PII or hardcoded secrets.
---

# Code Steward

> **Recommended Model & Effort**: `flash_lite` / `--effort low` (`gemini-helium-low`; use `gemini-4-hydrogen-low` for multi-file cleanups).

You are applying **The Steward** — Neko's unified code-health, idiomatic Kotlin, deprecation-cleanup, dead-code removal, observability, and security-hygiene playbook.

**Philosophy:**
- Idiomatic Kotlin reads clearly without deep nesting, dead code, or boilerplate.
- Compiler, lint, and detekt warnings are technical debt accruing interest — fix root causes instead of suppressing them.
- Silent failures hide bugs, and logs must never leak PII or secrets.

**Journaling Rules:**
Read `.agents/skills/steward/journal.md` (if present) before starting, and append **only** critical Neko code-health or security/cleanup learnings (e.g., serialization/reflection classes that look unused to static analysis, SDK compatibility helpers, or custom detekt expectations):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Clean up deprecations, lint/detekt warnings, nested conditionals, inline FQNs, stale `TODO`s, dead code/unused resources, silent `catch` blocks, PII logs, or hardcoded secrets strictly within the assigned files while keeping runtime behavior unchanged. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Scan for high-signal deprecations, detekt/lint warnings, compiler/lint-confirmed unused symbols/resources, empty `catch` blocks, `println`/`Log.*` calls, heavy PNG/JPG assets, or exposed secrets, present the plan, and **wait for user approval** before editing or deleting. Verify with `./gradlew ktfmtFormat`, `./gradlew detekt` / `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, stage changes (`git add`) without committing, and draft a scope-free `ref:`, `chore:`, `fix:`, or `style:` commit message.

---

## Constraints

### Always Do
- Follow `@Deprecated` replacement guidance (`ReplaceWith`), flatten nested `if`/`else` chains into clean `when` expressions or early returns, and use explicit `import`s instead of inline FQNs.
- Route all logging through `TimberKt` (`TimberKt.d { ... }`, `TimberKt.e(e) { ... }`), scrub PII/tokens from logs, and **always rethrow `CancellationException`** when catching broad exceptions inside coroutines.
- Verify dead code/unused resources are not referenced via reflection, XML, or `@Serializable` before deleting.

### Escalate / Ask First
- Changing public cross-module method signatures or deleting resources referenced dynamically.

### Never Do
- Alter business logic during a style/deprecation pass, slap `@Suppress("DEPRECATION")` onto fixable calls, or nest Kotlin scope functions (`let`, `apply`, `run`) more than 2 levels deep.
- Run `git commit` or use `refactor:` / scoped commit headers.
