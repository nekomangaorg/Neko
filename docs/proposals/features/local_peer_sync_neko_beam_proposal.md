# Technical Proposal: Local Peer-to-Peer Sync & Direct Chapter Transfer (Neko Beam)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.5 Multi-Device & Data  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Cross-device sync in Neko currently uses two methods:
> 1. Users export a full backup file ([`BackupCreator.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupCreator.kt)) to local storage or Google Drive, move it, and restore it manually on a second device ([`BackupRestorer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestorer.kt)).
> 2. MangaDex account library sync ([`StatusSyncJob.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/jobs/follows/StatusSyncJob.kt)) syncs only MangaDex follow status. It omits custom categories, detailed read history timestamps, non-MangaDex merged sources, and downloaded chapters.
>
> **What This Proposal Adds:**
> This proposal adds a local peer-to-peer sync engine ("Neko Beam") over local Wi-Fi or Wi-Fi Direct without cloud servers. Users with multiple Android devices (for example, a phone and a tablet or e-reader) pair devices with a QR code or Network Service Discovery (NSD). Paired devices sync read positions, history, and custom categories, and transfer downloaded chapter archives over the local network.

---

## 1. Executive Summary & Vision

Many users read manga on multiple devices, such as a phone during commutes and a tablet or e-reader at home. Syncing these devices today requires manual backup exports or partial MangaDex account sync. Users must also re-download chapters separately on each device.

### The Objective
This proposal defines **Neko Beam**, an encrypted local Wi-Fi peer sync and chapter transfer protocol. Devices on the same local network discover each other or pair with a QR code. Paired devices perform one-tap delta state sync and direct peer-to-peer chapter file transfers.

### Key Highlights:
1. **Local Discovery (NSD / mDNS)**: Detects active Neko instances on the local Wi-Fi network with Android Network Service Discovery.
2. **QR-Code TLS Handshake**: Creates a one-time TLS pairing session using a displayed QR code. This prevents unauthorized access on public Wi-Fi networks.
3. **Bi-Directional Delta Sync**: Resolves conflicts with Last-Write-Wins (LWW) timestamps across these fields:
   - Chapter read flags and last-read page offsets.
   - History logs and reading duration timestamps.
   - Custom categories and library entries.
   - Merged source mappings and tracker credentials.
4. **Direct Chapter Transfer**: Sends downloaded manga from one device to another over local Wi-Fi at 30–80 MB/s. This avoids internet data usage and MangaDex CDN rate limits.

---

## 2. Architectural Design

```mermaid
sequenceDiagram
    autonumber
    participant DeviceA as Phone (Sender / Master)
    participant DeviceB as Tablet (Receiver / Client)
    
    DeviceA->>DeviceA: Generate Ephemeral TLS Cert & Port
    DeviceA->>DeviceA: Display Pairing QR Code (IP + Token + Fingerprint)
    DeviceB->>DeviceA: Scan QR Code & Establish TLS Socket Connection
    DeviceA-->>DeviceB: Handshake Verified (Encrypted Local Channel)
    
    Note over DeviceA,DeviceB: Phase 1: Database Delta Sync
    DeviceB->>DeviceA: Send Local Sync Vector (Latest Timestamp per Table)
    DeviceA->>DeviceB: Send Delta Change Payload (History, Read Flags, Categories)
    DeviceB->>DeviceB: Apply Changes via Room Database Transaction
    
    Note over DeviceA,DeviceB: Phase 2: Optional Chapter P2P Transfer
    DeviceB->>DeviceA: Request Missing Downloaded Chapters (CBZ / Directory)
    DeviceA->>DeviceB: Stream Raw Chapter Payload over TCP (Chunked)
    DeviceB->>DeviceB: Save to Disk & Register with DownloadManager
    
    DeviceA-->>DeviceB: Sync Complete Notification
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.sync

import androidx.compose.runtime.Immutable

@Immutable
data class PeerDevice(
    val deviceName: String,
    val ipAddress: String,
    val port: Int,
    val fingerprint: String,
    val isPaired: Boolean,
)

@Immutable
data class SyncDeltaPayload(
    val syncTimestamp: Long,
    val historyUpdates: List<HistorySyncDto>,
    val chapterProgressUpdates: List<ChapterProgressSyncDto>,
    val categoryUpdates: List<CategorySyncDto>,
    val mergeRecords: List<MergeSyncDto>,
)

@Immutable
data class NekoBeamState(
    val isHosting: Boolean = false,
    val isConnecting: Boolean = false,
    val connectedPeer: PeerDevice? = null,
    val currentStep: SyncStep = SyncStep.Idle,
    val transferProgress: Float = 0.0f, // 0.0 to 1.0
    val error: String? = null,
)

enum class SyncStep { Idle, Discovering, Pairing, SyncingDatabase, TransferringChapters, Completed }
```

### 3.2 P2P Server & Client Engine

```kotlin
package org.nekomanga.data.sync

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

class NekoBeamServer(private val appDatabase: AppDatabase) {
    fun startHosting(onQrReady: (String) -> Unit) {
        // Spin up lightweight embedded Ktor/Netty HTTP/2 TLS server
        // Broadcast mDNS service: _neko_sync._tcp
    }
}
```

---

## 4. UI / UX Design Specifications

### 4.1 Neko Beam Center ([DataStorageSettingsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/DataStorageSettingsScreen.kt))
- Open this screen from **Settings $\rightarrow$ Data and Storage $\rightarrow$ Neko Beam (Local Sync)**.
- Display two main buttons: **"Send to Nearby Device"** (shows the QR code) and **"Receive from Nearby Device"** (opens the camera scanner).

### 4.2 Sync Progress and Chapter Transfer Sheet
- Show a radar pulse animation during device discovery.
- Show transfer progress details during sync:
  - 🔄 Updating 45 chapter read markers...
  - 📁 Transferring *Chainsaw Man (Ch. 120–140)* [120 MB / 450 MB] @ 42 MB/s.
- Trigger haptic feedback when sync finishes.

---

## 5. Technical Footprint & Integration

1. **Networking Layer**:
   - Add `io.ktor:ktor-server-netty` and `io.ktor:ktor-client-cio` for local binary streaming.
   - Use Android `NsdManager` for local network service discovery.
2. **Camera and QR Scanner**:
   - Use Google ML Kit Barcode Scanning to read pairing QR codes.
3. **Database Transactions**:
   - Create `SyncConflictResolver.kt` to run Room batch transactions with SQLite `INSERT OR REPLACE` rules.

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement the TLS socket handshake and QR code payload encoder and decoder.
- [ ] **Step 2**: Implement delta database extraction queries and conflict resolution logic.
- [ ] **Step 3**: Build the local chapter streaming pipeline with chunked checksum verification.
- [ ] **Step 4**: Build the Compose `NekoBeamScreen` and `QrScannerView`.
