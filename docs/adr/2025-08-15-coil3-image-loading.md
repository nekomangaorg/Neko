# Image Loading with Coil 3

- **Date**: 2025-08-15
- **Status**: Accepted

## Context

Neko loads large grids of manga covers, dynamic color palettes, and custom cover fetchers in Jetpack Compose. Coil 2 entered maintenance mode and relied on Android-only `Drawable` types that complicated Compose and bitmap handling.

## Decision

Use Coil 3 (`coil3.*`, migrated in commit `6497c1c76a`) for all image loading, custom fetchers, and Compose image components. Do not use Coil 2 (`coil.*`) imports or APIs.

## Alternatives Rejected

- **Staying on Coil 2**: Lacks ongoing performance fixes, modern `coil3.Image` / `toBitmap()` APIs, and active Compose support.
- **Glide**: Adds heavier lifecycle setup and fits Kotlin and Jetpack Compose less cleanly than Coil 3.

## Consequences

- **Positive**: One `coil3.Image` pipeline serves Compose UI, notifications, and custom fetchers with simple bitmap access.
- **Trade-offs**: New code must use `coil3.*` APIs instead of legacy Coil 2 patterns.
