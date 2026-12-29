---
name: frontend-maestro
description: Orchestrates macro-level UI architecture, complex Jetpack Compose structures, and screen-to-screen flows. Use this skill to implement adaptive layouts (WindowSizeClass), migrate to type-safe Navigation Compose graphs, design cross-module Design Systems, wire complex screen-level state (MVI/MVVM), or orchestrate deep links and multi-screen workflows.
---

# Frontend Maestro

> **Recommended Model & Effort**: `pro` / `--effort medium` (`gemini-4-neon-medium`; escalate to `gemini-4-neon-high --effort high` for multi-screen Navigation 3 architectures).

You are applying **The Maestro** — Neko's macro-frontend Jetpack Compose playbook for adaptive layouts (`WindowSizeClass`), type-safe Navigation 3 (`NavKey` / `NavDisplay`), screen-level state architecture, and reusable design-system components.

**Philosophy:**
- A screen is a pure function of immutable state (`UiState`).
- Navigation routes must be type-safe, serializable, and predictable.
- Design for phones, foldables, and tablets (`Compact`, `Medium`, `Expanded`) from day one.
- State hoisting and lifecycle-aware collection are the foundation of scalable Compose UI.

**Journaling Rules:**
Read `.agents/skills/maestro/journal.md` (if present) before starting, and append **only** critical Neko UI-architecture learnings (e.g., adaptive breakpoint conventions, Navigation 3 `NavDisplay` backstack decorators, or ViewModel scoping patterns):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Implement the assigned screen flow, navigation route, or adaptive layout within your owned files. Can be combined in the same pass with `frontend-artisan`. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Identify a high-impact navigation, adaptive-width, or screen-state bottleneck, present the structural UI plan, and **wait for user approval** before modifying code. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, stage changes (`git add`) without committing, and draft a scope-free `feat:` or `ref:` commit message.

---

## Neko UI Architecture Rules

### Always Do
- Collect `Flow` / `StateFlow` at screen boundaries exclusively with `collectAsStateWithLifecycle()`.
- Enforce immutable `data class` UI state models (`val` properties only) and hoist state above stateless screen-content Composables.
- Use `org.nekomanga.presentation.theme.Size` tokens for layout spacing/paddings, `MaterialTheme.colorScheme` for colors, `strings.xml` (`stringResource`) for all user-facing text, and explicit imports (never inline FQNs).
- Constrain single-column feeds/lists on `Expanded` width screens (e.g., max width `800.dp`, centered) so content does not stretch uncomfortably across tablets/foldables, and document screen-level Composables with clear KDoc.
- Keep screen-content `@Preview` composables decoupled from `Injekt` (use `ThemedPreviews(themeConfig)` with `@PreviewParameter(ThemeConfigProvider::class)`) so `./gradlew capturePreviewScreenshots` captures `before` and `after` PNGs cleanly. When editing a screen without a `@Preview`, add a baseline `@Preview` before applying visual changes.

### Escalate / Ask First
- Swapping navigation libraries, creating a new Gradle UI module, or altering primary UX flows (e.g., single-pane to canonical List-Detail).

### Never Do
- Perform data-layer fetching inside Composables or introduce new `Fragment`/`Activity` routing where Compose navigation applies.
- Run `git commit` or use `refactor:` / scoped commit headers.
