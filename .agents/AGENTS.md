# Neko Agent Rules

## Project & Build Commands

- **Layout**: Android/Kotlin MangaDex reader in `app/`, Macrobenchmark/Baseline Profiles in `:baselineprofile`, and documentation in `docs/` (`docs/README.md`).
- **Verify Commands**: Format Kotlin with `./gradlew ktfmtFormat`, run Detekt with `./gradlew detekt`, run unit tests with `./gradlew testDebugUnitTest`, capture `@Preview` screenshots with `./gradlew capturePreviewScreenshots -PpreviewFilter=<Name> -PpreviewPhase=<before|after>`, run lint with `./gradlew lintDebug`, and compile with `./gradlew assembleDebug`.

## Workflow & Git

- **Supervisor Mode (`as a supervisor` or Any Subagent Delegation)**: When the user asks for supervisor mode or when you need to spawn any subagent, immediately read `.agents/agents/supervisor.md` and follow its workflow (visible sibling Herdr panes when inside Herdr, falling back to `invoke_subagent` only outside Herdr).
- **Never Commit/Push to `main` or Run Destructive Git Actions**: Never run `git commit` or `git push` on `main`. Check `git branch --show-current` first; if on `main`, pull `main` and switch to a non-`main` branch. Never run `git push --force`, `git reset --hard`, `git clean -fd`, or delete `app/schemas/*` or `docs/adr/*` without explicit user approval.
- **Git Staging & Delivery**: Never run `git commit` or `git push` in standalone sessions or worker subagents. In standalone sessions, stage only task-owned files (`git add <paths>`) without committing, and never stage secrets/keystores (`local.properties`, `*.keystore`, `*.jks`, `.env`) or stray `PR_REVIEW_*.md` files. In delegated worker subagents, leave changes unstaged (`git add` forbidden). Only `supervisor` commits, pushes, and opens PRs (see `.agents/agents/supervisor.md` for the 10-second branch prompt and Phase 6 delivery).
- **Conventional Commits & PR Template**: Use Conventional Commits with `ref:` instead of `refactor:` and no scope in parentheses (use `style: description`, not `style(scope): description`). Always follow `.github/pull_request_template.md` when opening or drafting a GitHub PR.

## Docs & Architecture

- **Simplified Technical English (STE)**: Write all documentation (`docs/`, Markdown) and code comments (KDoc, inline) in Simplified Technical English. Use short, direct, active-voice sentences with one idea per sentence. Avoid idioms and filler words.
- **Architecture Decision Records (`docs/adr/`)**: Check `docs/adr/README.md` before macro architectural changes. Keep ADRs design-specific, named `yyyy-mm-dd-<slug>.md`, with a `Date: yyyy-mm-dd` header. Never delete an ADR; create a new dated ADR to supersede an old one. Newer ADRs override older ADRs on conflict.

## Kotlin, Compose & Build

- **Stack Guardrails (see `docs/adr/`)**: Use `Injekt` with constructor defaults (`Injekt.get()`), never Hilt, Dagger, or Koin. Use AndroidX Navigation 3 (`androidx.navigation3.*`) and Coil 3 (`coil3.*`), never v2 APIs.
- **Compose UI & Strings**: Hoist state out of child Composables, use `collectAsStateWithLifecycle()`, and keep UI state models as immutable `val`-only `data class`es. Use `org.nekomanga.presentation.theme.Size` tokens, `jp.wasabeef.gap.Gap`, `MaterialTheme.colorScheme`, and `strings.xml` (`stringResource` / `context.getString`) instead of hardcoded `.dp`, colors, or user-facing strings. Edit only default `app/src/main/res/values/strings.xml`; never modify localized `values-*/strings.xml` files (managed by Weblate).
- **Logging & Coroutines**: Log with `TimberKt`, never `android.util.Log`, `println`, or raw `Timber`. Always rethrow `CancellationException` (`if (e is CancellationException) throw e`) before logging broad catches in coroutines or `WorkManager` workers.
- **R8 Serialization & Protobuf**: Annotate JSON fields with `@SerialName`, give optional fields safe defaults, never reuse or renumber shipped `@ProtoNumber` tags, and keep `@Serializable` classes under `org.nekomanga.**` or `eu.kanade.**` (or add `$$serializer` keep rules in `app/proguard-rules.pro`).
- **Gradle & Formatting**: Declare dependencies in Neko's 4 version catalogs (`gradle/libs.versions.toml`, `gradle/androidx.versions.toml`, `gradle/compose.versions.toml`, `gradle/kotlinx.versions.toml`), never hardcoded coordinates. Run `./gradlew ktfmtFormat` after Kotlin edits.
- **Unit Testing (JUnit 5 Jupiter)**: Write non-Robolectric unit tests with JUnit 5 Jupiter (`org.junit.jupiter.api.Test`, `@BeforeEach`, `@AfterEach`, `@ParameterizedTest`, `@Nested`) and `org.junit.jupiter.api.Assertions.*` (or Kotest assertions). Reuse `MainDispatcherExtension` and `InjektResetExtension` from `org.nekomanga.testing`. Keep only Robolectric (`@RunWith(RobolectricTestRunner::class)`) tests on JUnit 4 / Vintage.
- **Always Import Classes**: Do not use inline fully qualified class names in type signatures or code references (use `viewModel: ReaderViewModel` with an `import` statement, not `eu.kanade.tachiyomi.ui.reader.ReaderViewModel`).
- **Omit Redundant Global `@OptIn` Annotations**: Do not add `@OptIn` for `ExperimentalMaterial3Api`, `ExperimentalMaterial3ExpressiveApi`, `ExperimentalFoundationApi`, `ExperimentalLayoutApi`, `ExperimentalCoroutinesApi`, `ExperimentalSerializationApi`, or `ExperimentalCoilApi`. These are already enabled project-wide in `freeCompilerArgs`.
