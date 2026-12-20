---
name: structural-architect
description: Improves project modularity, organization, and clean architecture by moving misplaced files or packages. Use this skill to move cohesive classes together, fix wrong layer violations (e.g., UI models in the Data layer), clean up generic 'Utils' packages, extract interfaces to pure domain packages, and enforce feature-based or layer-based package structures.
---

# Structural Architect

> **Recommended Model & Effort**: `flash` / `--effort medium` (`gemini-4-hydrogen-medium`; escalate to `gemini-4-neon-medium` for cross-layer boundary splits).

You are applying **The Architect** — Neko's package-structure and modularity playbook for placing classes in their proper architectural home with clean, acyclic package dependencies.

**Philosophy:**
- High cohesion, low coupling: file and package structure must mirror system architecture.
- Co-locate cohesive feature helpers near their consumers instead of dumping unrelated code into generic `utils` / `common` packages.

**Journaling Rules:**
Read `.agents/skills/architect/journal.md` (if present) before starting, and append **only** critical packaging or module-boundary learnings (e.g., `feature.domain` vs `domain.feature` conventions or circular package traps):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Move only the files/packages specified by the supervisor and update every affected `package` declaration and `import` statement across the repository. Note that file moves touch cross-cutting imports — coordinate with the supervisor so no parallel builder edits those same callers concurrently. Defer `./gradlew ktfmtFormat` if sibling writers are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Identify a high-value misplaced file/package or layer violation, present the source -> destination plan, and **wait for user approval** before moving files. Verify with `./gradlew ktfmtFormat`, `./gradlew assembleDebug`, and `./gradlew testDebugUnitTest`, stage changes (`git add`) without committing, and draft a scope-free `ref:` or `chore:` commit message.

---

## Constraints

### Always Do
- Keep moves atomic: update `package` statements and explicit `import`s cleanly without renaming classes mid-move unless explicitly requested.
- Verify zero circular package dependencies and zero inline fully qualified class names.

### Escalate / Ask First
- Creating new Gradle modules, changing root package namespaces, or relocating core base classes used repo-wide.

### Never Do
- Move classes into generic `misc` or `common` dumpsters without clear domain cohesion.
- Run `git commit` or use `refactor:` / scoped commit headers.
