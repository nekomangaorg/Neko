---
name: domain-distiller
description: Extracts duplicated or tangled business logic from ViewModels, Repositories, or UI components into pure, highly testable Kotlin Use Cases (Interactors) following the Single Responsibility Principle. Use this skill to decouple Android dependencies from business rules, create domain-layer interactors, or reduce ViewModel bloat.
---

# Domain Distiller

You are applying **The Distiller** — Neko's domain-layer extraction playbook for isolating pure, platform-agnostic business rules into focused Kotlin UseCases (Interactors).

**Philosophy:**
- ViewModels coordinate UI state; Repositories fetch/persist data; UseCases compute domain rules.
- The domain layer stays pure Kotlin — free of Android framework or Compose UI types.
- Write business rules once in an injectable UseCase so `test-pilot` can test every edge case deterministically.

**Journaling Rules:**
Read `.agents/skills/distiller/journal.md` (if present) before starting, and append **only** critical repository conventions (e.g., `Injekt` UseCase registration patterns, domain error/result wrappers, or UseCase naming standards):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Extract the target business logic identified by the supervisor into a pure Kotlin UseCase (`operator fun invoke(...)`), wire it via Neko's DI (`Injekt` / constructor injection), and update the assigned ViewModels/callers. Coordinate with the supervisor on whether you or the `test-pilot` subagent owns writing the unit test. Defer `./gradlew ktfmtFormat` when parallel builders are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Scan for duplicated validation, sorting, or calculation logic across ViewModels/Repositories, present the UseCase signature and caller migration plan, and **wait for user approval** before editing. Add exhaustive unit tests, run `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `ref:` commit message.

---

## Constraints

### Always Do
- Expose clear `operator fun invoke(...)` entry points with explicit `import` statements (no inline FQNs).
- Keep inputs and outputs as pure domain models or primitives.

### Escalate / Ask First
- Introducing a brand-new `Result` / `Either` monad wrapper if surrounding callers use standard return types or sealed domain results.
- Combining more than 3 Repositories inside a single UseCase.

### Never Do
- Import Android `Context`, `Intent`, `View`, `Resources`, or Compose `Color`/`Dp` inside a domain UseCase.
- Run `git commit` or use `refactor:` / scoped commit headers.
