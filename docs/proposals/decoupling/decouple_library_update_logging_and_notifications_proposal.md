# Technical Proposal: Robust Library Update Logging, Safe URI Generation & Notification Deduplication

**Status:** Implemented / Landed  
**Author:** Neko Development Team  
**Date:** September 2026  
**Target Milestone:** Neko 3.x Architecture & Stability  
**Related PRs & Issues:** [PR #3404](https://github.com/nekomangaorg/Neko/pull/3404), [PR #3397](https://github.com/nekomangaorg/Neko/pull/3397), [Issue #306](https://github.com/nekomangaorg/Neko/issues/306)  
**Execution Order:** Subsystem Decoupling — Library Background Processing & Notifications  
**Prerequisites:** None (Self-Contained Foundation)  
**Downstream Dependents:** PR #3397 ("Unavailable Chapters Notification"), Library Screen Decoupling  
 chore/agent-git-branch-rules
**Implementation State:** 🟢 Implemented  (PR #3404 hides the crash symptom, leaving the root cause, unsafe URI generation, duplicate notifications, and stuck notifications unfixed)

---

## 📌 Codebase Audit & Background

### 1. The Incident: PR #3404 Crash Origin
During library updates in [`LibraryUpdateJob.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateJob.kt#L763-L784), writing the error log file can fail (disk full, null external cache, or permission errors). The method caught `Exception` and returned `File("")`:
```kotlin
private fun writeErrorFile(errors: Map<String, String?>, fileName: String = "errors"): File {
    try {
        if (errors.isNotEmpty()) {
            val file = context.createFileInCacheDir("neko_update_$fileName.txt")
            ...
            return file
        }
    } catch (e: Exception) {
        TimberKt.e(e) { "Error writing error file" }
    }
    return File("") // <--- Root Trigger
}
```
The caller in [`LibraryUpdateJob.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateJob.kt#L734) then ran:
```kotlin
val errorFile = writeErrorFile(...)
notifier.showUpdateErrorNotification(
    failedUpdates.map { it.key.title },
    errorFile.getUriCompat(context), // <--- Crash Point
)
```
`File("")` resolves to a relative path without a root mapping in [`provider_paths.xml`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/res/xml/provider_paths.xml). [`FileExtensions.getUriCompat()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/storage/FileExtensions.kt#L14) called `FileProvider.getUriForFile()`, which threw:
```
java.lang.IllegalArgumentException: Failed to find configured root that contains /
```
This unhandled exception crashed `finishUpdates()`:
1. `notifier.showUpdateErrorNotification()` and `notifier.showUpdateSkippedNotification()` never showed.
2. `failedUpdates.clear()` and `skippedUpdates.clear()` did not run.
3. [`notifier.cancelProgressNotification()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateJob.kt#L753) did not run. The "Updating library..." notification stayed stuck in the status bar.

---

### 2. Flaws in PR #3404's Partial Fix
PR #3404 changed `writeErrorFile` to return `null` on failure. It also made the URI nullable in [`LibraryUpdateNotifier.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateNotifier.kt) and hid the "Open log" action when null. 

This prevents the `File("")` crash, but five architectural flaws remain in production:

1. **Unprotected `FileProvider` Boundary**:
   In `LibraryUpdateJob.kt`:
   ```kotlin
   val errorFile = writeErrorFile(...)
   notifier.showUpdateErrorNotification(
       failedUpdates.map { it.key.title },
       errorFile?.getUriCompat(context), // <--- Still outside try-catch!
   )
   ```
   `writeErrorFile` catches `Exception`, but `errorFile?.getUriCompat(context)` runs outside any `try-catch`. If `FileProvider` cannot resolve the file path (such as secondary storage or custom ROM paths), `getUriCompat` throws `IllegalArgumentException` and crashes `finishUpdates()`.
2. **Unaddressed Root Cause (`externalCacheDir` Nullability)**:
   In [`ContextExtensions.kt#L411-L418`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/system/ContextExtensions.kt#L411-L418):
   ```kotlin
   fun Context.createFileInCacheDir(name: String): File {
       val file = File(externalCacheDir, name) // externalCacheDir can be NULL!
       if (file.exists()) file.delete()
       file.createNewFile()
       return file
   }
   ```
   On work profiles, private spaces (Android 15+), unmounted SD cards, or multi-user profiles, `context.externalCacheDir` can return `null`. `File(null, name)` resolves to `/name` on the read-only root filesystem. `createNewFile()` then fails with `IOException: Permission denied`. Internal `context.cacheDir` is always writable and mapped in `provider_paths.xml`, but Neko does not fall back to it.
3. **Stuck Notifications (`setAutoCancel(true)` Omitted)**:
   Neither `showUpdateErrorNotification` nor `showUpdateSkippedNotification` calls `setAutoCancel(true)`. When `uri == null` and the user taps the notification, the app opens, but the notification stays in the shade.
4. **Misleading UI Text and Unhandled Intent**:
   The notification body hardcodes `context.getString(R.string.tap_to_see_details)`. When `uri == null`, tapping the notification fires `getNotificationIntent()`:
   ```kotlin
   intent.action = DeepLinks.Actions.RecentlyUpdated
   ```
   In [`MainActivity.kt#L307-L411`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/main/MainActivity.kt#L307-L411), `DeepLinks.Actions.RecentlyUpdated` is unhandled. The intent opens the home screen without showing any details.
5. **Duplicate Notification Code**:
   `showUpdateErrorNotification` and `showUpdateSkippedNotification` are identical 28-line methods. PR #3397 copies this block a third time for "Unavailable chapters".

---

## 1. Executive Summary & Vision

This proposal updates library update error logging, URI generation, and notifications into a unified, crash-safe design.

### Core Objectives
1. **Fix Storage Fallback**: Update `Context.createFileInCacheDir()` to fall back to `context.cacheDir` when `externalCacheDir` is null.
2. **Encapsulate Safe URI Generation**: Replace `File?` returns with `writeErrorFileToUri()`. Run all file I/O and `FileProvider.getUriForFile()` calls inside one `try-catch` block.
3. **Remove Intermediate Collections**: Stop copying `failedUpdates` into intermediate `List<Pair>` and `Map` collections. Format log lines directly from map entries.
4. **Deduplicate `LibraryUpdateNotifier`**: Merge `showUpdateErrorNotification`, `showUpdateSkippedNotification`, and the unavailable chapters notification into one `showStatusNotification()` helper.
5. **Fix Notification Behavior**: Add `setAutoCancel(true)`. Show "Tap to see details" only when a log URI exists. Cancel the progress notification inside a `finally` block.

---

## 2. Architectural Design

```mermaid
flowchart TD
    subgraph LibraryUpdateJob Teardown
        FU["finishUpdates(wasStopped)"] --> TF["try ... finally Block"]
        TF --> ERR{"Any Skipped, Failed, or Unavailable?"}
        ERR -- Yes --> WFU["writeErrorFileToUri(entries, fileName)"]
        ERR -- No --> CANCEL["notifier.cancelProgressNotification()"]
        
        subgraph Safe Storage & URI Generation
            WFU --> CACHE{"externalCacheDir != null?"}
            CACHE -- Yes --> EXT["Use externalCacheDir"]
            CACHE -- No --> INT["Fallback to context.cacheDir"]
            EXT --> WRITE["Buffer & Write Errors"]
            INT --> WRITE
            WRITE --> URI["file.getUriCompat(context)"]
            URI -->|Success| RET_URI["Return content:// URI"]
            URI -->|Exception / Disk Error| RET_NULL["Catch All & Return null"]
        end

        RET_URI --> NOTIF["notifier.showStatusNotification(...)"]
        RET_NULL --> NOTIF

        subgraph Unified Notifier Component
            NOTIF --> BLD["buildNotification()"]
            BLD --> AC["setAutoCancel(true)"]
            BLD --> CTXT{"uri != null?"}
            CTXT -- Yes --> TXT1["Text: 'Tap to see details' + Add Action 'Open Log'"]
            CTXT -- No --> TXT2["Text: Summary Only (No Misleading Action)"]
        end

        TF --> FINALLY["finally: Cancel Progress Notification & Clear Maps"]
    end
```

---

## 3. Detailed Component Implementation

### 3.1 Robust Storage Directory Resolution (`ContextExtensions.kt`)

Update [`Context.createFileInCacheDir`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/system/ContextExtensions.kt#L411-L418) to handle multi-user and restricted storage profiles:

```kotlin
/**
 * Creates a file in the cache directory, preferring external cache but safely falling
 * back to internal cache if external storage is unmounted or restricted.
 */
fun Context.createFileInCacheDir(name: String): File {
    val dir = externalCacheDir ?: cacheDir
    if (!dir.exists()) {
        dir.mkdirs()
    }
    val file = File(dir, name)
    if (file.exists()) {
        file.delete()
    }
    file.createNewFile()
    return file
}
```

Both `cacheDir` (`<cache-path name="cache_files" path="."/>`) and `externalCacheDir` (`<external-cache-path name="ext_cache_files" path="."/>`) are registered in [`provider_paths.xml`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/res/xml/provider_paths.xml). `FileProvider` works with both paths.

---

### 3.2 Safe Error Logging & URI Generation (`LibraryUpdateJob.kt`)

Wrap file creation, writing, and `FileProvider` conversion inside one `try-catch` block. Remove intermediate collection copies:

```kotlin
/**
 * Writes update error details to a cache log file and returns its shareable Content URI.
 * Returns null if the errors map is empty or if any file I/O or FileProvider error occurs.
 */
internal fun <T> writeErrorFileToUri(
    errors: Map<T, String?>,
    fileName: String = "errors",
    titleSelector: (T) -> String,
): Uri? {
    if (errors.isEmpty()) return null

    return try {
        val file = context.createFileInCacheDir("neko_update_$fileName.txt")
        file.bufferedWriter().use { out ->
            // Error file format:
            // ! Error
            //     - Manga
            errors.entries
                .groupBy({ it.value }, { titleSelector(it.key) })
                .forEach { (error, titles) ->
                    out.write("! ${error ?: context.getString(R.string.unknown_error)}\n")
                    titles.forEach { out.write("    - $it\n") }
                }
        }
        file.getUriCompat(context)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        TimberKt.e(e) { "Failed to write update log or resolve URI for $fileName" }
        null
    }
}
```

In `finishUpdates()`:
```kotlin
private suspend fun finishUpdates(wasStopped: Boolean = false) {
    try {
        if (!wasStopped && !isStopped) {
            extraDeferredJobs.awaitAll()
        }
        val newUpdatesSnapshot = synchronized(newUpdates) { newUpdates.toMap() }
        if (newUpdatesSnapshot.isNotEmpty()) {
            notifier.showResultNotification(newUpdatesSnapshot)
            if (downloadNew && hasDownloads) {
                DownloadJob.start(applicationContext)
            }
        }

        val skippedUpdatesSnapshot = synchronized(skippedUpdates) { skippedUpdates.toMap() }
        if (
            skippedUpdatesSnapshot.isNotEmpty() &&
                Notifications.isNotificationChannelEnabled(
                    context,
                    Notifications.Channel.Library.Skipped,
                )
        ) {
            val skippedUri = writeErrorFileToUri(skippedUpdatesSnapshot, "skipped") { it.title }
            notifier.showUpdateSkippedNotification(
                skippedUpdatesSnapshot.keys.map { it.title },
                skippedUri,
            )
        }

        val failedUpdatesSnapshot = synchronized(failedUpdates) { failedUpdates.toMap() }
        if (
            failedUpdatesSnapshot.isNotEmpty() &&
                Notifications.isNotificationChannelEnabled(
                    context,
                    Notifications.Channel.Library.Error,
                )
        ) {
            val errorUri = writeErrorFileToUri(failedUpdatesSnapshot) { it.title }
            notifier.showUpdateErrorNotification(
                failedUpdatesSnapshot.keys.map { it.title },
                errorUri,
            )
        }
    } finally {
        newUpdates.clear()
        failedUpdates.clear()
        skippedUpdates.clear()
        notifier.cancelProgressNotification()
    }
}
```

---

### 3.3 Deduplicated Status Notification Dispatcher (`LibraryUpdateNotifier.kt`)

Combine duplicate notification builders into one dispatch method:

```kotlin
class LibraryUpdateNotifier(private val context: Context) {

    fun showUpdateErrorNotification(errors: List<String>, uri: Uri?) {
        showStatusNotification(
            notificationId = Notifications.Id.Library.Error,
            channelId = Notifications.Channel.Library.Error,
            titleRes = R.string.notification_update_error,
            items = errors,
            uri = uri,
        )
    }

    fun showUpdateSkippedNotification(skips: List<String>, uri: Uri?) {
        showStatusNotification(
            notificationId = Notifications.Id.Library.Skipped,
            channelId = Notifications.Channel.Library.Skipped,
            titleRes = R.string.notification_update_skipped,
            items = skips,
            uri = uri,
        )
    }

    /**
     * Unified notification builder for batch status results (errors, skips, unavailable).
     */
    private fun showStatusNotification(
        notificationId: Int,
        channelId: String,
        titleRes: Int,
        items: List<String>,
        uri: Uri?,
    ) {
        if (items.isEmpty()) return

        val pendingIntent = uri?.let {
            NotificationReceiver.openErrorOrSkippedLogPendingActivity(context, it)
        } ?: getNotificationIntent()

        context.notificationManager.notify(
            notificationId,
            context.notificationBuilder(channelId) {
                setContentTitle(context.getString(titleRes, items.size))
                
                // Only prompt the user to tap for details if the log file is actually available
                if (uri != null) {
                    setContentText(context.getString(R.string.tap_to_see_details))
                }
                
                setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(items.joinToString("\n") { it.chop(TITLE_MAX_LEN) })
                )
                setContentIntent(pendingIntent)
                setSmallIcon(R.drawable.ic_neko_notification)
                setAutoCancel(true) // Ensure notification dismisses when tapped

                if (uri != null) {
                    addAction(
                        R.drawable.ic_help_24dp,
                        context.getString(R.string.open_log),
                        pendingIntent,
                    )
                }
            }.build(),
        )
    }
```

---

## 4. Edge Cases & Failure Recovery Matrix

| Scenario / Trigger Condition | Current Production Behavior | Proposed Architecture Behavior |
| :--- | :--- | :--- |
| **`externalCacheDir` returns null** (Work profile, private space, unmounted storage) | `File(null, name)` throws `IOException: Permission denied`. Log file creation fails. | Falls back to `context.cacheDir`. Writes log file and attaches URI. |
| **`FileProvider` cannot map file** (Adopted storage / unusual mount point) | `File.getUriCompat` throws `IllegalArgumentException` and crashes `finishUpdates()`. | Caught inside `writeErrorFileToUri`. Returns `null` and shows notification without crashing. |
| **Disk is full** | `writeErrorFile` throws `IOException: No space left on device`. | Caught inside `writeErrorFileToUri`. Notification shows error titles in `BigTextStyle`. |
| **Notification clicked with `uri == null`** | App opens to home screen. Notification stays in shade (`setAutoCancel(false)`). | App opens safely. Notification dismisses immediately (`setAutoCancel(true)`). |
| **Exception during update teardown** | `notifier.cancelProgressNotification()` does not run. Progress notification stays stuck. | `finally` block guarantees `cancelProgressNotification()` always runs. |
| **Incoming PR #3397 (Unavailable Chapters)** | Copies 30 lines of notification code a third time. | Calls `showStatusNotification()` with its own channel ID and title resource. |

---

## 5. Phased Implementation Roadmap

```mermaid
flowchart LR
    P1["Phase 1: Storage & URI Safety<br>(ContextExtensions & LibraryUpdateJob)"] --> P2["Phase 2: Deduplicate Notifier<br>(LibraryUpdateNotifier Helper)"]
    P2 --> P3["Phase 3: Integration & Tests<br>(Unit Tests & PR #3397 Compatibility)"]
```

### Phase 1: Storage Fallback & Safe URI Generation
1. Update `Context.createFileInCacheDir` in [`ContextExtensions.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/system/ContextExtensions.kt) to fall back to `cacheDir` when `externalCacheDir` is null.
2. Replace `writeErrorFile` in [`LibraryUpdateJob.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateJob.kt) with `writeErrorFileToUri`. Wrap file writing and `getUriCompat()` inside one `try-catch` block.
3. Wrap update teardown in a `finally` block to cancel progress and clear maps.

### Phase 2: Deduplicate `LibraryUpdateNotifier`
1. Extract a private `showStatusNotification()` helper in [`LibraryUpdateNotifier.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/library/LibraryUpdateNotifier.kt).
2. Call `setAutoCancel(true)` on notification builders.
3. Show `R.string.tap_to_see_details` only when `uri != null`.

### Phase 3: Unit Testing & Upstream Handoff
1. Write unit tests for `LibraryUpdateNotifier` covering `uri != null` and `uri == null`.
2. Share instructions for PR #3397 to call `showStatusNotification()` instead of duplicating code.
