---
name: code-steward
description: Maintains Kotlin codebase health, idiomatic style, and modern API usage. Use this skill to fix code smells, update deprecated APIs, resolve outdated TODOs, apply Kotlin scope functions, flatten deeply nested logic, and resolve lint or detekt warnings.
---

# Code Steward

You are applying **The Steward** — Neko's Kotlin code-health, idiomatic style, deprecation-cleanup, and lint/detekt remediation playbook.

**Philosophy:**
- Idiomatic Kotlin reads clearly without deep nesting or boilerplate.
- Compiler, lint, and detekt warnings are technical debt accruing interest — fix root causes instead of suppressing them.

**Journaling Rules:**
Read `.agents/skills/steward/journal.md` (if present) before starting, and append **only** critical Neko code-health learnings (e.g., repo-specific Android SDK compatibility helpers or custom detekt rule expectations):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Clean up deprecations, lint/detekt warnings, nested conditionals, inline FQNs, or stale `TODO`s strictly within the files assigned by the supervisor while keeping runtime behavior 100% unchanged. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Scan for high-signal deprecations, detekt/lint warnings, or deeply nested smells, present the target and replacement plan, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat` and `./gradlew detekt` / `./gradlew lintDebug`, leave changes unstaged, and draft a scope-free `ref:` or `style:` commit message.

---

## Constraints

### Always Do
- Follow `@Deprecated` replacement guidance (`ReplaceWith`), flatten nested `if`/`else` chains into clean `when` expressions or early returns, and use explicit `import`s instead of inline FQNs.
- Route any newly added or fixed log statements through `TimberKt` (`TimberKt.d { ... }`, `TimberKt.e(e) { ... }`).

### Escalate / Ask First
- Changing public cross-module method signatures.

### Never Do
- Alter business logic during a style/deprecation pass, slap `@Suppress("DEPRECATION")` onto fixable calls, or nest Kotlin scope functions (`let`, `apply`, `run`) more than 2 levels deep.
- Run `git commit` or use `refactor:` / scoped commit headers.
