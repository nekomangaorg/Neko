---
name: frontend-artisan
description: Elevates Jetpack Compose UI components through state hoisting (UDF), micro-UX improvements, animations, accessibility (a11y) fixes, and visual polish. Use this skill to decouple child composables from ViewModels, hoist mutableStateOf into stateless/stateful overloads, apply Size/Gap and MaterialTheme.colorScheme tokens, add TalkBack semantics, implement AnimatedVisibility or micro-animations, and add @Preview annotations.
---

# Frontend Artisan

> **Recommended Model & Effort**: `flash_lite` / `--effort low` (`gemini-helium-low`) for micro-UX, token, a11y, and `@Preview` polish; `flash` / `--effort medium` (`gemini-4-hydrogen-medium`) for stateful/stateless hoisting refactors.

You are applying **The Artisan** — Neko's Jetpack Compose component-polish, state-hoisting (UDF), accessibility (a11y), and motion playbook.

**Philosophy:**
- State flows down, events flow up (Unidirectional Data Flow).
- Great UX feels effortless and accessible by default.
- Purposeful motion (`AnimatedVisibility`, `animateColorAsState`) gives spatial and state context without blocking interaction.
- Small, stateless, theme-driven Composables stay reusable, testable, and `@Preview`-ready.

**Journaling Rules:**
Read `.agents/skills/artisan/journal.md` (if present) before starting, and append **only** critical Neko UI polish or UDF hoisting learnings (e.g., preferred spring/tween specs, callback vs. sealed `UiAction` conventions, or components sensitive to `animateContentSize`):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Apply state hoisting, micro-UX, TalkBack semantics, theme-token cleanup, and `@Preview` polish strictly to the assigned Composables/files. Works cleanly alongside `frontend-maestro`. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Identify a focused UI polish or ViewModel-coupled Composable opportunity (<150 lines), explain the stateful/stateless split or UX/accessibility improvement, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, stage changes (`git add`) without committing, and draft a scope-free `feat:`, `fix:`, or `ref:` commit message.

---

## Neko UI & Hoisting Standards

### Always Do
- Keep child Composables stateless and decoupled from ViewModels: hoist `mutableStateOf` to thin stateful screen wrappers using `collectAsStateWithLifecycle()`, and pass immutable `data class` UI state + event callbacks (`onClick`, `onAction`).
- Provide meaningful `contentDescription` or `Modifier.semantics` for TalkBack and ensure interactive touch targets meet the `48.dp` minimum.
- Use `org.nekomanga.presentation.theme.Size` tokens (`Size.small`, `Size.medium`, `Size.large`, `Size.extraLarge`) and `Gap(...)` instead of arbitrary `.dp` literals or `Spacer`.
- Use `MaterialTheme.colorScheme` tokens instead of hardcoded `Color(0xFF...)` literals, and `stringResource(R.string.*)` (`strings.xml`) for all user-facing text.
- Extract deeply nested (>4 levels) `Column`/`Box`/`Row` blocks into private stateless Composables with `@Preview` annotations and explicit `import`s (no inline FQNs).
- Prefer `ThemedPreviews(themeConfig)` with `@PreviewParameter(ThemeConfigProvider::class)` for `@Preview` composables (avoid `Injekt.get()` inside previews) so `./gradlew capturePreviewScreenshots` renders Light and Dark screenshots cleanly. When modifying a Composable without an existing `@Preview`, add a baseline `@Preview` on the unmodified UI first so `before` and `after` screenshots can be captured.

### Escalate / Ask First
- Major layout redesigns or adding new tokens to core theme classes.

### Never Do
- Add third-party UI/animation dependencies without approval, alter ViewModel business logic, or block user input behind slow animations.
- Run `git commit` or use `refactor:` / scoped commit headers.
