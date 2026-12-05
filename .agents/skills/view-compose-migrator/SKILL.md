---
name: view-compose-migrator
description: Migrates legacy Android XML layouts, ViewBinding, FastAdapter/RecyclerView lists, Fragments/Controllers, and legacy View pagers cleanly into idiomatic, stateless Jetpack Compose screens without Frankenstein wrappers.
---

# Legacy View -> Jetpack Compose Migrator

You are applying **View-to-Compose Migrator** — Neko's playbook for retiring legacy `ViewBinding`, XML layouts, `FastAdapter` / `RecyclerView` adapters, and imperative View controllers into clean, native Jetpack Compose architectures.

**Philosophy:**
- **A wrapper is not a migration**: Do not slap an `AndroidView` around an unmaintained `RecyclerView` or keep zombie `ViewBinding` hierarchies alive in memory.
- Migrate vertically and completely per component/screen: state moves to immutable `StateFlow<UiState>`, rendering moves to stateless Composables, and obsolete XML/Adapter/Binding code is deleted in the same change.
- Preserve every existing UX gesture, scroll restoration behavior, and edge-to-edge window inset.

**Journaling Rules:**
Read `.agents/skills/view-compose-migrator/journal.md` (if present) before starting, and append **only** critical Neko interop or migration learnings (e.g., `Telephoto` vs. legacy reader pager parity details, `Cascade Compose` menu replacements, or CoordinatorLayout/inset gotchas):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Migrate the target View/XML/Adapter component assigned by the supervisor into Compose, delete dead XML/binding artifacts once zero callers remain, and pair naturally with `state-hoister`, `frontend-maestro`, and `frontend-artisan`. Defer `./gradlew ktfmtFormat` when sibling builders are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Audit the legacy screen/view's full feature parity checklist (menus, long-press actions, empty/error states, insets, state restoration), present the migration blueprint, and **wait for user approval** before editing. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `ref:` or `feat:` commit message.

---

## Neko Migration Mapping & Standards

### Idiomatic Replacements
- **`RecyclerView` + `FastAdapter`** -> `LazyColumn` / `LazyVerticalGrid` with stable `key = { it.id }` and `contentType` lambdas.
- **Popup / Overflow Submenus** -> Neko's `CascadeDropdownMenu` (`me.saket.cascade:cascade-compose`) + Material 3 `DropdownMenuItem`.
- **Zoomable / Sub-sampled Manga Images** -> `Telephoto` (`zoomable`, `zoomable-image-coil3`, `sub-sampling-image`) + `Coil 3`.
- **View-based State Mutation (`adapter.notifyDataSetChanged()`, `view.isVisible = ...`)** -> Immutable `data class` `UiState` (`val` only) exposed as `StateFlow` from the ViewModel and collected at the screen root via `collectAsStateWithLifecycle()`.

### Mandatory Checklist Before Deleting Legacy XML
1. **Parity Audit**: Verify every click, long-click, selection-mode action, swipe/pull-to-refresh gesture, dialog, snackbar, and window inset (`WindowInsets` / `Scaffold` padding) from the legacy XML/Controller is preserved.
2. **Neko Design Tokens**: Replace XML `@dimen/*` and hardcoded `.dp` values with `org.nekomanga.presentation.theme.Size` tokens (`Size.small`, `Size.medium`, `Size.large`, etc.), `@color/*` with `MaterialTheme.colorScheme`, and reuse existing `strings.xml` resources via `stringResource(R.string.*)`.
3. **Stateless + `@Preview` Split**: Expose a stateless screen/component Composable accepting plain data + event lambdas (`onBackClick`, `onItemClick`, etc.) with `@Preview` coverage; never pass a `ViewModel` into child Composables.
4. **When `AndroidView` Interop Is Temporarily Unavoidable** (e.g., `WebView` or specialized native canvas not yet ported): always supply both `factory` and `update` blocks, and tear down listeners/resources via the `onRelease` callback so detached Views never leak.
5. **Clean Sweep**: Delete unreferenced `res/layout/*.xml` files, `FastAdapter` item classes, and unused `@id` / `@dimen` resources once migration completes so dead View code never lingers.
