package eu.kanade.tachiyomi.jobs.follows

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.util.lang.toDisplayMessage
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notificationManager
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.tryToSetForeground
import eu.kanade.tachiyomi.util.system.withUIContext
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/** WorkManager job that syncs FollowsList to and from Neko */
class StatusSyncJob(val context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    private val followsSyncProcessor: FollowsSyncProcessor by injectLazy()
    val source: SourceManager by injectLazy()
    private val loginHelper: MangaDexLoginHelper by injectLazy()
    private val mangaDexPreferences: MangaDexPreferences by injectLazy()

    private val progressNotification =
        applicationContext.notificationBuilder(Notifications.Channel.Status).apply {
            setContentTitle(context.getString(R.string.syncing_follows))
            setSmallIcon(R.drawable.ic_neko_notification)
            setAutoCancel(true)
            addAction(
                R.drawable.ic_close_24dp,
                context.getString(R.string.cancel),
                NotificationReceiver.cancelFollowSyncPendingIntent(context),
            )
        }

    /** The title the sync is at. Null before the first one. */
    private val progress = MutableStateFlow<Progress?>(null)

    /** Posts [progress] while the sync runs */
    private var progressUpdates: Job? = null

    /** Set when the sync is complete, and shown until the job ends */
    private var completeNotification: Notification? = null

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = completeNotification ?: progressNotification.build()
        val id = Notifications.Id.Status.Progress
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    override suspend fun doWork(): Result = coroutineScope {
        if (Injekt.get<LibraryRepairGate>().isRunning) return@coroutineScope Result.retry()
        TimberKt.d { "Doing work" }
        val selected = inputData.getBoolean(SELECTED_MANGA, false)
        // A push queued behind another one finds no ids when that one already sent them
        if (selected && mangaDexPreferences.followsPushIds().get().isBlank()) {
            return@coroutineScope Result.success()
        }
        tryToSetForeground()
        TimberKt.d { "Checking if logged in" }
        if (!loginHelper.isLoggedIn()) {
            showLoggedOut()
            // The pushes queued behind this job fail with it
            clearPushIds()
            return@coroutineScope Result.failure()
        }
        val syncType = inputData.getString(SYNC_TYPE)
        // A push leaves the error of a failed Pull up, because it does not run that Pull again
        val errorId =
            if (syncType == followsFromDex) {
                Notifications.Id.Status.Error
            } else {
                Notifications.Id.Status.PushError
            }
        var failed = false
        progressUpdates = launch { postProgressUpdates() }
        try {
            context.notificationManager.cancel(errorId)
            when {
                selected -> {
                    TimberKt.d { "sync selected manga to MangaDex" }
                    val ids = mangaDexPreferences.followsPushIds().get()
                    followsSyncProcessor.toMangaDex(
                        ::updateNotificationProgress,
                        ::completeNotificationToDex,
                        ids,
                    )
                    // Last, because WorkManager runs a stopped job again with the same input. Ids
                    // selected during the push stay for the push queued behind this one.
                    removePushIds(ids)
                }
                syncType == entireLibraryToDex -> {
                    TimberKt.d { "sync entire library to MangaDex" }
                    followsSyncProcessor.toMangaDex(
                        ::updateNotificationProgress,
                        ::completeNotificationToDex,
                        null,
                    )
                }
                syncType == followsFromDex -> {
                    TimberKt.d { "sync from MangaDex" }
                    // Null after a failed Pull. The job still succeeds then, because the pushes
                    // queued behind it would fail with it.
                    val total =
                        followsSyncProcessor.fromMangaDex(
                            { reason -> showFailed(errorId, reason) },
                            ::updateNotificationProgress,
                            ::completeNotificationFromDex,
                            ::updateManga,
                        )
                    withUIContext {
                        applicationContext.toast(
                            if (total == null) {
                                applicationContext.getString(R.string.sync_follows_failed)
                            } else {
                                applicationContext.getString(
                                    R.string.pull_follows_to_library_toast,
                                    total,
                                )
                            },
                            Toast.LENGTH_LONG,
                        )
                    }
                }
                // Queued by a version that put the selected ids in SYNC_TYPE
                !syncType.isNullOrBlank() -> {
                    TimberKt.d { "sync to MangaDex with given ids" }

                    followsSyncProcessor.toMangaDex(
                        ::updateNotificationProgress,
                        ::completeNotificationToDex,
                        syncType,
                    )
                }
            }

            return@coroutineScope Result.success()
        } catch (e: Exception) {
            // A stopped sync did not fail. WorkManager runs it again, or the user cancelled it.
            ensureActive()
            TimberKt.e(e) { "error syncing follows" }
            failed = true
            showFailed(errorId, e.toDisplayMessage())
            withUIContext {
                applicationContext.toast(
                    applicationContext.getString(R.string.sync_follows_failed),
                    Toast.LENGTH_LONG,
                )
            }
            return@coroutineScope Result.failure()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                // First, because a late update would bring the progress notification back
                progressUpdates?.cancelAndJoin()
                // The notification that says the sync is complete goes away with the job
                if (completeNotification != null) delay(3.seconds.inWholeMilliseconds)
                context.notificationManager.cancel(Notifications.Id.Status.Progress)
                context.notificationManager.cancel(Notifications.Id.Status.LoggedOut)
            }
            // A stopped job runs again and needs its ids. A failed one does not, and the pushes
            // queued behind it fail with it, including any selected while it ran.
            if (failed && !isStopped) clearPushIds()
        }
    }

    private fun updateNotificationProgress(title: String, done: Int, total: Int) {
        progress.value = Progress(title, done, total)
    }

    /**
     * Posts the newest title at most twice a second. A title that needs no request takes no time,
     * and Android drops updates to a posted notification while an app posts more than five a
     * second. A dropped update leaves an old title on screen.
     */
    private suspend fun postProgressUpdates() {
        progress.filterNotNull().collect { (title, done, total) ->
            val notification =
                progressNotification.setContentTitle(title).setProgress(total, done, false).build()
            applicationContext.notificationManager.notify(
                Notifications.Id.Status.Progress,
                notification,
            )
            delay(PROGRESS_INTERVAL_MS)
        }
    }

    private suspend fun completeNotificationToDex(total: Int) {
        showComplete(R.string.sync_to_follows_complete)
        withUIContext {
            applicationContext.toast(
                applicationContext.getString(R.string.push_favorites_to_mangadex_toast, total),
                Toast.LENGTH_LONG,
            )
        }
    }

    private suspend fun completeNotificationFromDex() {
        showComplete(R.string.sync_follows_complete)
    }

    private suspend fun updateManga(libraryMangaList: List<Long>) {
        if (libraryMangaList.isNotEmpty()) {
            LibraryUpdateJob.startNow(context.applicationContext, mangaIdsToUse = libraryMangaList)
        }
    }

    /**
     * Takes the place of the progress notification, because Android does not let the app remove
     * that one while the job runs in the foreground
     */
    private suspend fun showComplete(@StringRes title: Int) {
        // First, because a late update would take the place of this notification
        progressUpdates?.cancelAndJoin()
        val notification =
            finishedNotification(title)
                // Android drops quick updates of a notification, but not one with a full bar
                .setProgress(1, 1, false)
                .build()
        completeNotification = notification
        context.notificationManager.notify(Notifications.Id.Status.Progress, notification)
        // WorkManager needs it too. It posts its own copy again when another job goes to the
        // foreground, such as the library update that a Pull starts.
        tryToSetForeground()
    }

    private suspend fun showLoggedOut() {
        val notification = errorNotification(R.string.not_logged_into_mangadex_cannot_sync).build()
        context.notificationManager.notify(Notifications.Id.Status.LoggedOut, notification)
        withUIContext {
            applicationContext.toast(
                applicationContext.getString(R.string.not_logged_into_mangadex_cannot_sync),
                Toast.LENGTH_LONG,
            )
        }
    }

    /** Has no Cancel action, because that would stop the next sync */
    private fun finishedNotification(@StringRes title: Int): NotificationCompat.Builder =
        context.notificationBuilder(Notifications.Channel.Status) {
            setContentTitle(context.getString(title))
            setSmallIcon(R.drawable.ic_neko_notification)
        }

    /** A tap removes it and opens the MangaDex settings, which have the login and the syncs */
    private fun errorNotification(@StringRes title: Int): NotificationCompat.Builder =
        finishedNotification(title)
            .setContentIntent(NotificationHandler.openMangaDexSettingsPendingActivity(context))
            .setAutoCancel(true)

    /**
     * Stays up after the job, so it has its own ids. Every job clears Progress and LoggedOut when
     * it ends, a push queued behind a failed Pull too.
     */
    private fun showFailed(id: Int, reason: String) {
        val notification =
            errorNotification(R.string.sync_follows_failed)
                .setContentText(reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
                .build()
        context.notificationManager.notify(id, notification)
    }

    private data class Progress(val title: String, val done: Int, val total: Int)

    companion object {

        val TAG = "follow_sync_job"
        private const val SYNC_TYPE = "sync_type"
        private const val PROGRESS_INTERVAL_MS = 500L

        // The ids wait in followsPushIds, since WorkManager refuses input over 10240 bytes, about
        // 1500 ids
        private const val SELECTED_MANGA = "selected_manga"

        const val entireLibraryToDex: String = "0"
        const val followsFromDex = "1"

        fun startNow(context: Context, syncType: String) {
            if (Injekt.get<LibraryRepairGate>().refuseStart()) return
            enqueue(
                WorkManager.getInstance(context),
                Data.Builder().putString(SYNC_TYPE, syncType).build(),
            )
        }

        /** Guards the read, change and write of followsPushIds by the screen and the job */
        private val pushIdsLock = Any()

        fun startSelectedNow(workManager: WorkManager, mangaIds: List<Long>) {
            if (Injekt.get<LibraryRepairGate>().refuseStart()) return
            if (mangaIds.isEmpty()) return
            val pushIds = Injekt.get<MangaDexPreferences>().followsPushIds()
            synchronized(pushIdsLock) {
                pushIds.set((pushIds.get().toMangaIds() + mangaIds).distinct().joinToString(","))
            }
            // Queued behind a running or waiting sync, where KEEP would drop it
            enqueue(
                workManager,
                Data.Builder().putBoolean(SELECTED_MANGA, true).build(),
                ExistingWorkPolicy.APPEND_OR_REPLACE,
            )
        }

        private fun removePushIds(pushed: String) {
            val pushIds = Injekt.get<MangaDexPreferences>().followsPushIds()
            synchronized(pushIdsLock) {
                val pushedIds = pushed.toMangaIds().toSet()
                val left = pushIds.get().toMangaIds().filterNot { it in pushedIds }
                if (left.isEmpty()) pushIds.delete() else pushIds.set(left.joinToString(","))
            }
        }

        private fun clearPushIds() {
            synchronized(pushIdsLock) {
                Injekt.get<MangaDexPreferences>().followsPushIds().delete()
            }
        }

        private fun String.toMangaIds() = split(",").mapNotNull { it.trim().toLongOrNull() }

        private fun enqueue(
            workManager: WorkManager,
            input: Data,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
        ) {
            val request =
                OneTimeWorkRequestBuilder<StatusSyncJob>()
                    .addTag(TAG)
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .setInputData(input)
                    .build()
            workManager.enqueueUniqueWork(TAG, policy, request)
        }

        fun stop(context: Context) {
            // Cancelling also drops the pushes queued behind the running job
            clearPushIds()
            WorkManager.getInstance(context).cancelUniqueWork(TAG)
        }
    }
}
