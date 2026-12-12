# Type-Safe App Navigation with AndroidX Navigation 3

- **Date**: 2025-11-11
- **Status**: Accepted

## Context

Neko replaced legacy Conductor controllers with Jetpack Compose screens. String-based routes and hidden back stacks in older navigation libraries made argument parsing fragile and complicated Compose state management.

## Decision

Use AndroidX Navigation 3 (`androidx.navigation3.*`, `NavKey`, `NavDisplay`, migrated in commit `f0980702e6`) for all Compose navigation. Do not use legacy `androidx.navigation.NavController` string routes.

## Alternatives Rejected

- **Navigation Compose v2 (`NavController` with string routes)**: Relies on error-prone string routes and internal back-stack state that conflicts with Compose state hoisting.
- **Voyager / Decompose**: Third-party libraries with weaker AndroidX alignment than Navigation 3 and `lifecycle-viewmodel-navigation3`.

## Consequences

- **Positive**: Route keys (`NavKey`) are type-safe at compile time. App code owns the back stack and integrates directly with Compose and ViewModel scoping.
- **Trade-offs**: All new screens, deep links, and transitions must follow Neko's `NavKey` and `NavDisplay` patterns instead of legacy `NavController` code.
