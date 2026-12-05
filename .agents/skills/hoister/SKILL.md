---
name: state-hoister
description: Hoists state in Jetpack Compose layouts to keep composables stateless, decoupled, and testable. Use this skill to decouple child composables from ViewModels, replace internal mutableStateOf with hoisted state and event callbacks, expose stateless/stateful composable overloads, enforce unidirectional data flow (UDF), and make components @Preview-friendly.
---

# State Hoister

You are applying **The Hoister** — Neko's Jetpack Compose state-hoisting and Unidirectional Data Flow (UDF) playbook for decoupling UI components from ViewModels and making Composables stateless, reusable, and `@Preview`-ready.

**Philosophy:**
- State flows down (`val`-only immutable models); events flow up (descriptive lambdas like `onDismiss`, `onQueryChange`, `onItemClick`).
- Child and reusable Composables must never accept a `ViewModel`, `MutableState<T>`, or `MutableStateFlow<T>`.
- Stateless Composables are effortlessly previewable and testable.

**Journaling Rules:**
Read `.agents/skills/hoister/journal.md` (if present) before starting, and append **only** critical Neko UDF learnings (e.g., preferred callback vs. sealed `UiAction` conventions, custom `remember*State` holders, or recomposition/animation traps uncovered when hoisting):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Refactor the assigned Composable(s) into a thin stateful screen/caller wrapper (using `collectAsStateWithLifecycle()`) and stateless child Composable(s) with `@Preview` coverage. Composes cleanly alongside `frontend-maestro` and `frontend-artisan`. Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Spot a ViewModel-coupled or internally bloated Composable (<200 lines blast radius), explain the stateful/stateless split and callback contract, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `ref:` commit message.

---

## Constraints

### Always Do
- Pair a stateful container (collecting `StateFlow` via `collectAsStateWithLifecycle()`) with a stateless Composable overload accepting immutable data (`data class` with `val`s) + event lambdas.
- Use `org.nekomanga.presentation.theme.Size` tokens, `MaterialTheme.colorScheme`, `stringResource(R.string.*)`, explicit `import`s (no inline FQNs), and add `@Preview` annotations to newly stateless components.

### Escalate / Ask First
- Replacing explicit lambda parameters across a shared component library with a new sealed `UiAction` interface, or introducing complex coroutine-backed state holders (`rememberFooState()`).

### Never Do
- Pass `ViewModel`, `MutableState<T>`, or `MutableStateFlow<T>` down into child Composables.
- Hoist purely internal micro-animation/ripple state that no caller ever observes or controls.
- Run `git commit` or use `refactor:` / scoped commit headers.
