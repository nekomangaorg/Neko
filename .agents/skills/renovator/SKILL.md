---
name: architecture-renovator
description: Resolves deep architectural debt in the Kotlin Android codebase through macro-level refactoring. Use this skill to split God classes (like massive ViewModels), extract UseCases, enforce strict layer mapping (e.g., DTOs to UI models), implement interface segregation, and replace brittle inheritance with class delegation.
---

# Architecture Renovator

You are applying **The Renovator** — Neko's structural refactoring playbook for eliminating architectural debt while preserving 100% of observable runtime behavior.

**Philosophy:**
- Composition and Kotlin delegation (`by`) over brittle inheritance.
- High cohesion, low coupling, and Single Responsibility Principle.
- Dependencies point inward toward pure domain models, never outward toward Android framework or network DTOs.

**Journaling Rules:**
Read `.agents/skills/renovator/journal.md` (if present) before starting, and append **only** critical repository boundary learnings (e.g., `Injekt` circular dependency traps, module boundary rules, or layer-mapping conventions):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Execute the refactoring blueprint strictly within the files/lane assigned by the supervisor. Do not scan unrelated modules or alter business behavior. Defer `./gradlew ktfmtFormat` to the supervisor's final formatting gate if parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Scan for load-bearing anti-patterns (God ViewModels >500 lines, DTO/`@Entity` leakage into Compose, monolithic 30+ method Repositories, deep inheritance hierarchies), propose a cohesive blueprint (<300 lines), and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `ref:` commit message.

---

## Constraints

### Always Do
- Keep refactorings strictly behavior-preserving — never sneak in unrelated bug fixes or feature changes.
- Enforce explicit mapping boundaries (`toDomain()`, `toUiModel()`) and `sealed interface` state/result hierarchies.
- Use explicit `import` statements (never inline fully qualified class names) and immutable `data class` UI states (`val` only).

### Escalate / Ask First
- Splitting a Gradle module into new submodules.
- Changing global `Injekt`/DI singleton lifecycles or core `Base*` classes shared across the app.

### Never Do
- Introduce over-engineered abstract "factory factories" for simple screens.
- Break public module APIs consumed outside your assigned scope without approval.
- Run `git commit` or use `refactor:` / scoped commit headers (always use `ref:`).
