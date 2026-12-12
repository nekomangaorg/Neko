# Protobuf Backup Serialization and Wire Compatibility

- **Date**: 2021-03-03
- **Status**: Accepted

## Context

User library backups store manga, chapters, history, categories, tracking, and filters. Backup files must stay small, parse quickly, and remain compatible across app updates and Tachiyomi forks.

## Decision

Serialize backups with `kotlinx.serialization.protobuf` (`@Serializable` classes with non-zero `@ProtoNumber` tags, added in `e45261c6a1` and fixed in `4a11d6d75c`). Give every optional field a safe default value. Never reuse or renumber shipped `@ProtoNumber` tags. Place backup and DTO classes in R8-kept packages (`org.nekomanga.**` or `eu.kanade.**`), or add `$$serializer` keep rules in `app/proguard-rules.pro`.

## Alternatives Rejected

- **JSON backups**: Produce much larger files for big libraries and parse more slowly on low-end devices.
- **Raw SQLite dumps**: Couple backups to internal database tables and break restores across versions or forks.

## Consequences

- **Positive**: `.proto.gz` backup files stay compact, parse fast, and restore cleanly across versions.
- **Trade-offs**: Every `@ProtoNumber` tag is a permanent wire contract. Changing or removing a tag can corrupt restores for existing backups.
