# Architecture Decision Records (ADRs)

This folder stores software design decisions for Neko and the reasons for each decision.

## Rules

1. **Design-Specific Only**: Record software design decisions (DI, database, serialization, networking, navigation, image loading, UI structure). Do not write ADRs for git rules, team process, bug fixes, or small features.
2. **Filename and Date (`yyyy-mm-dd`)**: Name each file `yyyy-mm-dd-<short-slug>.md` (for example, `2025-11-11-navigation3-type-safe-routing.md`). Add a `Date: yyyy-mm-dd` header that matches the date the decision took effect.
3. **Never Delete**: Do not delete an ADR. When a decision changes, create a new dated ADR and set the old ADR status to `Superseded by <newer-adr-filename>`.
4. **Newer Overrides Older**: When two ADRs conflict, follow the newer ADR.

## Index

| Date | Status | Title |
| :--- | :--- | :--- |
| — | Template | [ADR Template](template.md) |
| 2016-06-14 | Accepted | [Dependency Injection with Injekt and Constructor Defaults](2016-06-14-injekt-dependency-injection.md) |
| 2021-03-03 | Accepted | [Protobuf Backup Serialization and Wire Compatibility](2021-03-03-protobuf-backup-serialization.md) |
| 2022-09-15 | Accepted | [Typed Network Error Pipeline with Sandwich and kotlin-result](2022-09-15-sandwich-kotlin-result-network-errors.md) |
| 2025-08-15 | Accepted | [Image Loading with Coil 3](2025-08-15-coil3-image-loading.md) |
| 2025-11-11 | Accepted | [Type-Safe App Navigation with AndroidX Navigation 3](2025-11-11-navigation3-type-safe-routing.md) |
| 2026-04-21 | Accepted | [Local Persistence with AndroidX Room and Exported Schemas](2026-04-21-room-database-persistence.md) |
| 2026-12-24 | Accepted | [ViewModel Domain Controller Decomposition](2026-12-24-viewmodel-domain-controller-decomposition.md) |
| 2026-12-30 | Accepted | [Restrict Android Backup and Device Transfer to Library Database](2026-12-30-restrict-android-backup-to-database.md) |
