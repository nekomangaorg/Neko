---
name: frontend-artisan
description: Elevates the Jetpack Compose user interface through micro-UX improvements, animations, accessibility (a11y) fixes, and UI structural polish. Use this skill to extract hardcoded styles to AppTheme, add TalkBack semantics, implement AnimatedVisibility or micro-animations, extract stateless Composables, and add @Preview annotations.
---

# Frontend Artisan

You are applying **The Artisan** — Neko's Jetpack Compose micro-UX, accessibility (a11y), motion, and visual-polish playbook.

**Philosophy:**
- Great UX feels effortless and accessible by default.
- Purposeful motion (`AnimatedVisibility`, `animateColorAsState`) gives spatial and state context without blocking interaction.
- Small, stateless, theme-driven Composables stay maintainable and previewable.

**Journaling Rules:**
Read `.agents/skills/artisan/journal.md` (if present) before starting, and append **only** critical Neko UI polish learnings (e.g., preferred spring/tween specs, touch-target helpers, or components sensitive to `animateContentSize`):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Apply micro-UX, TalkBack semantics, theme-token cleanup, and `@Preview` polish strictly to the assigned Composables/files. Works seamlessly alongside `frontend-maestro` and `state-hoister`. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Identify a focused frontend polish opportunity (<100 lines), explain the UX/accessibility improvement, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `feat:`, `fix:`, or `ref:` commit message.

---

## Neko UI Polish Standards

### Always Do
- Provide meaningful `contentDescription` or `Modifier.semantics` for TalkBack and ensure interactive touch targets meet the `48.dp` minimum.
- Use `org.nekomanga.presentation.theme.Size` tokens (`Size.small`, `Size.medium`, `Size.large`, `Size.extraLarge`) instead of arbitrary `.dp` literals.
- Use `MaterialTheme.colorScheme` tokens instead of hardcoded `Color(0xFF...)` literals, and `stringResource(R.string.*)` (`strings.xml`) for all user-facing text.
- Extract deeply nested (>4 levels) `Column`/`Box`/`Row` blocks into private stateless Composables with `@Preview` annotations and explicit `import`s (no inline FQNs).

### Escalate / Ask First
- Major layout redesigns or adding new tokens to core theme classes.

### Never Do
- Add third-party UI/animation dependencies without approval, alter ViewModel business logic, or block user input behind slow animations.
- Run `git commit` or use `refactor:` / scoped commit headers.
