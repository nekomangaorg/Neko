---
name: architecture-renovator
description: Resolves architectural debt in the Kotlin Android codebase through structural refactoring and pure domain UseCase extraction. Use this skill to split God classes (like massive ViewModels), extract pure testable Kotlin UseCases (Interactors) with Injekt DI wiring, enforce strict layer mapping (e.g., DTOs to UI models), implement interface segregation, and replace brittle inheritance with class delegation.
---

# Architecture Renovator

> **Recommended Model & Effort**: `flash` / `--effort medium` (`gemini-4-hydrogen-medium`) for focused UseCase extraction; `pro` / `--effort medium` (`gemini-4-neon-medium`; escalate to `gemini-4-neon-high --effort high` or `gemini-4-carbon-high` for large God-class splits).

You are applying **The Renovator** — Neko's structural refactoring and domain-extraction playbook for eliminating architectural debt and isolating pure business logic while preserving 100% of observable runtime behavior.

**Philosophy:**
- Composition and Kotlin delegation (`by`) over brittle inheritance.
- High cohesion, low coupling, and Single Responsibility Principle.
- Dependencies point inward toward pure domain models and platform-agnostic UseCases (`operator fun invoke`), never outward toward Android framework or network DTOs.

**Journaling Rules:**
Read `.agents/skills/renovator/journal.md` (if present) before starting, and append **only** critical repository boundary or UseCase DI learnings (e.g., `Injekt` registration patterns, circular dependency traps, or layer-mapping conventions):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Execute the refactoring or UseCase extraction blueprint strictly within the files/lane assigned by the supervisor. Wire new pure UseCases via `Injekt` (`AppModule.kt` / constructor defaults) without altering business behavior. Defer `./gradlew ktfmtFormat` to the supervisor's final formatting gate if parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Scan for load-bearing anti-patterns (God ViewModels >500 lines, duplicated validation/sorting/calculation logic in ViewModels or UI, DTO/`@Entity` leakage into Compose, monolithic Repositories, deep inheritance hierarchies), propose a cohesive blueprint (<300 lines), and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, stage changes (`git add`) without committing, and draft a scope-free `ref:` commit message.

---

## Constraints

### Always Do
- Keep refactorings strictly behavior-preserving — never sneak in unrelated bug fixes or feature changes.
- Keep extracted UseCases pure and Android-free whenever possible (avoid storing `Context` in singletons), using constructor parameters defaulting to `Injekt.get()`.
- Enforce explicit mapping boundaries (`toDomain()`, `toUiModel()`) and `sealed interface` state/result hierarchies.
- Use explicit `import` statements (never inline fully qualified class names) and immutable `data class` UI states (`val` only).

### Escalate / Ask First
- Splitting a Gradle module into new submodules.
- Changing global `Injekt`/DI singleton lifecycles or core `Base*` classes shared across the app.

### Never Do
- Introduce over-engineered abstract "factory factories" for simple screens.
- Break public module APIs consumed outside your assigned scope without approval.
- Run `git commit` or use `refactor:` / scoped commit headers (always use `ref:`).
