# Technical Proposal: Audit and Restrict Android Auto-Backup Rules

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Security & Privacy Hardening  
**Implementation State:** 🟡 Action Required (`android:allowBackup="true"` with no explicit rules cited)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`app/src/main/AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml) (line 42) sets `android:allowBackup="true"`.
> Without strict `android:dataExtractionRules` (Android 12+) and `android:fullBackupContent` (Android 11 and below) exclusions, Android Auto-Backup can copy sensitive app data (such as OAuth tokens, tracker credentials, and the Room database) to cloud backups or device-to-device transfers.
>
> **What This Proposal Adds:**
> This proposal audits all backup-eligible storage paths in Neko and either disables Android Auto-Backup or enforces explicit allow/deny XML rules to protect OAuth tokens, session cookies, and the Room database.

---

## 1. Executive Summary & Vision

Neko already provides its own user-controlled protobuf backup and restore flow. Leaving unrestricted `android:allowBackup="true"` active exposes authentication tokens to cloud backups and can cause inconsistent database states after restoring on a new device.

### The Objective
Protect OAuth tokens, tracker secrets, and the Room database by restricting or disabling Android Auto-Backup in [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml).

### Key Highlights
1. **Token Protection**: Prevents OAuth tokens and session cookies from leaving the device via Google cloud backup.
2. **Database Integrity**: Avoids partial or stale Room database restores outside Neko's backup pipeline.
3. **Clear Policy**: Chooses either explicit `dataExtractionRules` / `fullBackupContent` exclusions or `android:allowBackup="false"`.

---

## 2. Backup Protection Flow

```mermaid
flowchart LR
    Manifest["AndroidManifest.xml:42\nandroid:allowBackup=true"] --> Audit["Audit SharedPrefs, DataStore,\nRoom DB, and Caches"]
    Audit --> OptionA["Option A: allowBackup=false\n(Use Neko protobuf backup only)"]
    Audit --> OptionB["Option B: Strict XML Rules\ndataExtractionRules + fullBackupContent"]
    OptionB --> Excl["Exclude OAuth prefs, cookies,\nand Room DB files"]
```

---

## 3. Detailed Migration Steps

### 3.1 Phase 1: Audit Stored App Data
1. Inventory all `SharedPreferences` files, DataStore files, Room database files, and cached credential stores.
2. Mark which files contain OAuth tokens (MangaDex, MAL, AniList, MangaUpdates), cookies, or device-bound secrets.

### 3.2 Phase 2: Choose and Apply Policy
1. **Recommended Option A (Simplest)**: Set `android:allowBackup="false"` in [`AndroidManifest.xml`](../../../app/src/main/AndroidManifest.xml) (line 42) and direct users to Neko's built-in backup/restore feature.
2. **Alternative Option B (Selective Backup)**: Keep `android:allowBackup="true"`, add `android:dataExtractionRules="@xml/data_extraction_rules"` (API 31+) and `android:fullBackupContent="@xml/backup_rules"` (API 30-), and explicitly exclude sensitive prefs, databases, and WebView/cookie data.

### 3.3 Phase 3: Document Behavior
1. Document the chosen backup policy in `docs/adr/` if Neko switches permanently to `allowBackup="false"`.

---

## 4. Rollback & Risks

- **Risk**: Users who expect Android cloud backup to restore preferences may notice missing settings on a new device.
  - **Mitigation**: Neko's built-in backup already covers library, chapters, history, and preferences. Keep Option B if preserving non-sensitive preferences via Auto-Backup is desired.
- **Rollback**: Revert the manifest and XML rule changes.

---

## 5. Verification Checklist

- [ ] **Step 1**: Verify no OAuth tokens, cookies, or Room DB files are included in backup rules (or `allowBackup="false"` is set).
- [ ] **Step 2**: Run `./gradlew assembleDebug` and `./gradlew lintDebug`.
- [ ] **Step 3**: Confirm `lintDebug` reports no `AllowBackup` or `DataExtractionRules` warnings.
- [ ] **Step 4**: Verify Neko's own protobuf backup and restore still works end to end.
