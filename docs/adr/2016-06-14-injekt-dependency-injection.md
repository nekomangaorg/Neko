# Dependency Injection with Injekt and Constructor Defaults

- **Date**: 2016-06-14
- **Status**: Accepted

## Context

Neko needs simple dependency injection for Android components, repositories, preferences, and background workers. Annotation-processing DI tools add slow build steps and large setup code.

## Decision

Use `uy.kohesive.injekt` (`Injekt.get()`) and register bindings in `AppModule.kt`. Pass dependencies through primary constructor parameters with `Injekt.get()` defaults (for example, `private val db: Database = Injekt.get()`).

## Alternatives Rejected

- **Dagger 2 / Hilt**: Removed in commit `21ba371a32` because code generation slowed builds and added graph boilerplate.
- **Koin**: Adds a second DI library and forces a large migration with little benefit.
- **Calling `Injekt.get()` inside methods**: Ties classes to global state and makes unit tests fragile.

## Consequences

- **Positive**: Builds need no DI code generation. Unit tests pass MockK doubles directly to constructors without changing global DI state.
- **Trade-offs**: Missing bindings fail at runtime. Verify every new binding in `AppModule.kt`.
