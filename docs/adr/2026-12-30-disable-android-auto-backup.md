# Disable Android Auto-Backup

- **Date**: 2026-12-30
- **Status**: Accepted

## Context

`app/src/main/AndroidManifest.xml` set `android:allowBackup="true"` with `android:fullBackupContent="@xml/backup_rules"`. Android Auto-Backup and device-to-device transfer can copy app data outside Neko's backup pipeline, including OAuth tokens (MangaDex, MyAnimeList, AniList, MangaUpdates), session cookies, and the Room database (`tachiyomi.db`).

Neko already provides a user-controlled protobuf backup and restore flow. See [Protobuf Backup Serialization and Wire Compatibility](2021-03-03-protobuf-backup-serialization.md).

## Decision

Disable Android Auto-Backup permanently with two settings in `app/src/main/AndroidManifest.xml`:

- Set `android:allowBackup="false"` and remove `android:fullBackupContent="@xml/backup_rules"` and `app/src/main/res/xml/backup_rules.xml`.
- Set `android:dataExtractionRules="@xml/data_extraction_rules"` (with `tools:targetApi="31"`). The file `app/src/main/res/xml/data_extraction_rules.xml` excludes all domains (`root`, `file`, `database`, `sharedpref`, and `external` with `path="."`) in both `<cloud-backup>` and `<device-transfer>`.

On Android 12+ (API 31+), `android:allowBackup="false"` alone does not block device-to-device transfers. The `<device-transfer>` exclusions close that gap.

All user backups and restores use Neko's built-in protobuf backup flow.

## Alternatives Rejected

- **Keep `allowBackup="true"` with selective XML exclusion rules**: Rejected because selective exclusion lists risk backing up new credential stores, DataStore files, or database artifacts.

## Consequences

- **Positive**: Blocks OAuth tokens, session cookies, and Room database files from leaving the device via Android cloud backup or Android 12+ device-to-device transfer. Prevents partial or stale database restores outside Neko's backup pipeline. Removes the unused `backup_rules.xml` file.
- **Trade-offs**: Users who expect Android Auto-Backup or device-to-device transfer to restore app data must restore from Neko's protobuf backup instead.
