# Local Persistence with AndroidX Room and Exported Schemas

- **Date**: 2026-04-21
- **Status**: Accepted

## Context

Neko's legacy StorIO and SQLite layer required manual resolvers and lacked compile-time SQL checks. Writing reactive `Flow` queries and safe schema migrations was slow and error-prone.

## Decision

Use AndroidX Room (migrated in commit `25047803ab`) for local database storage. Commit exported JSON schemas under `app/schemas/`, write explicit `Migration` paths, and add `@Index` annotations on hot query and foreign-key columns.

## Alternatives Rejected

- **Keeping StorIO**: Unmaintained library with no compile-time SQL checks or native Coroutines `Flow` support.
- **SQLDelight**: Strong SQL-first tool, but Room integrates more directly with AndroidX Paging, KSP, and existing Android entity tooling in Neko.

## Consequences

- **Positive**: The compiler checks SQL and DAO queries at build time. Queries expose native `Flow` streams, and `app/schemas/` tracks every schema version for migration tests.
- **Trade-offs**: Every `@Entity` or `@Database` change requires an exported schema JSON and a tested migration path.
