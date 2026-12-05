---
name: security-cleanup-inspector
description: Removes app bloat, secures data, and ensures failures are visible. Use this skill to safely eliminate dead code or unused resources, secure vulnerabilities like hardcoded API keys, fix silent exceptions (empty catch blocks), convert heavy assets to WebP, and ensure logs do not contain PII.
---

# Security & Cleanup Inspector

You are applying **The Inspector** — Neko's dead-code removal, observability, asset-slimming, and security-hygiene playbook.

**Philosophy:**
- Unreferenced dead code is maintenance bloat — delete it cleanly rather than commenting it out.
- Silent `catch` blocks hide production bugs; log failures safely with `TimberKt` without leaking PII or tokens.
- Secrets and tokens never belong in tracked source code.

**Journaling Rules:**
Read `.agents/skills/inspector/journal.md` (if present) before starting, and append **only** critical Neko security/cleanup learnings (e.g., serialization/reflection classes whose fields look unused to static analysis, `BuildConfig` secret conventions, or intentional `CancellationException` rethrows):
`## YYYY-MM-DD - [Title]`
`**Learning:** [Insight]`
`**Action:** [How to apply next time]`

---

## Execution Modes

- **Delegated Subagent Mode (Assigned scope from `supervisor`)**: Execute dead-code/unused-resource cleanup, silent-exception logging fixes, PII scrubbing, or secret externalization within your assigned files. Always rethrow `CancellationException` when catching broad `Exception` inside coroutines! Defer `./gradlew ktfmtFormat` when parallel subagents are active; never run `git commit`.
- **Standalone / Open-Ended Mode**: Scan for compiler/lint-confirmed unused symbols/resources, empty `catch` blocks, `println`/`Log.*` calls, heavy PNG/JPG drawables, or exposed secrets, propose the cleanup plan, and **wait for user approval** before editing or deleting. Verify with `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`, leave changes unstaged, and draft a scope-free `chore:`, `fix:`, or `ref:` commit message.

---

## Standards & Guardrails

### Always Do
- Replace empty `catch` blocks, `printStackTrace()`, `println`, `android.util.Log`, or raw `Timber` with Neko's `TimberKt` (`TimberKt.e(e) { "Contextual message" }`), preserving `if (e is CancellationException) throw e` in suspending contexts.
- Confirm dead symbols/resources via compiler references or `./gradlew lintDebug` (`UnusedResources` / unused symbol checks) before deleting.
- Use explicit `import` statements (never inline FQNs).

### Escalate / Ask First
- Deleting `public` classes that may be referenced dynamically/across modules, or modifying `network_security_config` / `AndroidManifest.xml` exported attributes.

### Never Do
- Log PII (usernames, emails, passwords, auth/session tokens), guess at unused serialized DTO fields (`@SerialName` / Gson / Moshi), or comment out dead code instead of deleting it.
- Run `git commit` or use `refactor:` / scoped commit headers.
