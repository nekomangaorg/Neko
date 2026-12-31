# Restrict Android Backup and Device Transfer to Library Database

- **Date**: 2026-12-30
- **Status**: Accepted

## Context

`app/src/main/AndroidManifest.xml` set `android:allowBackup="true"` with `android:fullBackupContent="@xml/backup_rules"` to back up only `tachiyomi.db`. On Android 12+ (API 31+), the system ignores `android:fullBackupContent` for device-to-device transfers when `android:dataExtractionRules` is missing. Without `android:dataExtractionRules`, device-to-device transfers can copy `sharedpref` files that hold OAuth tokens (MangaDex, MyAnimeList, AniList, MangaUpdates) and session cookies.

Users still benefit from automatic library restoration when they reinstall Neko or switch devices without a manual protobuf backup. See [Protobuf Backup Serialization and Wire Compatibility](2021-03-03-protobuf-backup-serialization.md).

## Decision

Keep Android Auto-Backup enabled and restrict both cloud backup and Android 12+ device-to-device transfer to the library database (`tachiyomi.db`) only:

- Keep `android:allowBackup="true"` and `android:fullBackupContent="@xml/backup_rules"` in `app/src/main/AndroidManifest.xml` for Android 11 and below.
- Add `android:dataExtractionRules="@xml/data_extraction_rules"` (with `tools:targetApi="31"`) in `app/src/main/AndroidManifest.xml`.
- In `app/src/main/res/xml/data_extraction_rules.xml`, include only `<include domain="database" path="tachiyomi.db" />` in both `<cloud-backup>` and `<device-transfer>`.

Because both XML files use an explicit `<include>` allowlist, Android excludes all other domains (`sharedpref`, `file`, `root`, `external`, and other databases) automatically.

## Alternatives Rejected

- **Disable Android Auto-Backup and device transfer completely (`allowBackup="false"` and exclude all domains)**: Rejected because it removes automatic library restoration for users who switch phones without a manual protobuf backup.
- **Keep only `android:fullBackupContent` without `android:dataExtractionRules`**: Rejected because Android 12+ device-to-device transfers ignore `fullBackupContent` and can copy OAuth tokens and cookies from `sharedpref`.

## Consequences

- **Positive**: Preserves automatic library restoration (`tachiyomi.db`) across reinstalls and device upgrades while blocking OAuth tokens, session cookies, and preferences from cloud backup and Android 12+ device-to-device transfer.
- **Trade-offs**: Android cloud backup still has a 25 MB per-app size limit, so users with very large libraries or custom preferences should continue to use Neko's protobuf backup.
