# ViewModel Domain Controller Decomposition

- **Date**: 2026-12-24
- **Status**: Accepted

## Context

Large screens in Neko combine several independent workflows inside one `ViewModel`. In Phase 4 Step 15, `MangaViewModel` had grown to 3,082 lines with 24 `Injekt.get()` dependencies. That structure caused overlapping responsibilities and made unit testing impractical because tests had to mock every dependency. Upcoming Phase 6 splits (`LibraryViewModel`, `FeedViewModel`, `ReaderViewModel`) face the same problem.

## Decision

Split large God `ViewModel`s into focused domain controllers using this standard pattern:

1. **Package layout**: Place each controller contract (`<Domain>Controller` interface) and implementation (`<Domain>ControllerImpl` class) in a `controller/` subpackage beside the owning `ViewModel`.
2. **Dependency injection**: Inject dependencies through constructor parameters with `Injekt.get()` defaults so production callers stay concise and tests pass fakes or mocks directly.
3. **Lifecycle scope**: Pass the `ViewModel`'s `CoroutineScope` into each controller instead of creating unmanaged scopes.
4. **State composition**: Each controller exposes an immutable `StateFlow` slice. The owning `ViewModel` acts as a lean coordinator that combines those flows into one screen UI state and delegates UI actions.
5. **Unit testing**: Test each controller in isolation with constructor-injected dependencies. Do not build full `ViewModel` mock graphs for domain logic tests.

## Alternatives Rejected

- **Keep all logic in one ViewModel**: Rejected because file size, dependency fan-out, and mock setup continue to grow.
- **Create separate AndroidX ViewModels per sheet or section**: Rejected because Neko screens need one coordinated UI state and shared lifecycle tied to the screen entry.
- **Use a new DI framework (Hilt, Dagger, or Koin)**: Rejected because it conflicts with [Dependency Injection with Injekt and Constructor Defaults](2016-06-14-injekt-dependency-injection.md).

## Consequences

- **Positive**: Each controller has a small dependency list and clear domain boundary. Unit tests run fast without mocking unrelated subsystems. Phase 6 refactors (`LibraryViewModel`, `FeedViewModel`, `ReaderViewModel`) reuse one consistent pattern.
- **Trade-offs**: Adds interface and implementation boilerplate under `controller/`. Coordinator `ViewModel`s must explicitly wire `CoroutineScope` and combine controller flows.
