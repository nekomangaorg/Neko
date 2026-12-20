package eu.kanade.tachiyomi.jobs.tracking

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notificationManager
import eu.kanade.tachiyomi.util.system.tryToSetForeground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.logging.TimberKt
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/** WorkManager job that syncs tracking from trackers to Neko */
class TrackingSyncJob(val context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    private val trackingSyncService: TrackSyncProcessor by injectLazy()

    private val progressNotification =
        with(applicationContext.notificationBuilder(Notifications.Channel.Tracking)) {
            setContentTitle(context.getString(R.string.refresh_tracking_metadata))
            setSmallIcon(R.drawable.ic_neko_notification)
            setOngoing(true)
            setAutoCancel(false)
            setOnlyAlertOnce(true)
            addAction(
                R.drawable.ic_close_24dp,
                context.getString(R.string.cancel),
                NotificationReceiver.cancelTrackingSyncPendingIntent(context),
            )
        }

    private val completeNotification =
        with(applicationContext.notificationBuilder(Notifications.Channel.Tracking)) {
            setContentTitle(context.getString(R.string.refresh_tracking_complete))
            setSmallIcon(R.drawable.ic_neko_notification)
        }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = progressNotification.build()
        // Progress updates post on this id too, so the sync shows one notification
        val id = Notifications.Id.Tracking.Progress
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id, notification)
        }
    }

    override suspend fun doWork(): Result = coroutineScope {
        if (Injekt.get<LibraryRepairGate>().isRunning) return@coroutineScope Result.retry()
        tryToSetForeground()

        try {
            refreshTracking()

            return@coroutineScope Result.success()
        } catch (e: Exception) {
            TimberKt.e(e) { "error refreshing tracking metadata" }
            return@coroutineScope Result.failure()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                applicationContext.notificationManager.cancel(Notifications.Id.Tracking.Progress)
            }
        }
    }

    /**
     * Refreshes the tracking and posts the newest title at most twice a second. A title without a
     * tracker takes no time, and Android drops updates to a posted notification while an app posts
     * more than five a second. A dropped update leaves an old title on screen, and the complete
     * notification is such an update when an earlier one is still showing. A title that still waits
     * for its turn when the refresh ends is not posted.
     */
    private suspend fun refreshTracking() = coroutineScope {
        val progress = MutableStateFlow<Progress?>(null)
        val updates = launch {
            progress.filterNotNull().collect { (title, done, total) ->
                updateNotificationProgress(title, done, total)
                delay(PROGRESS_INTERVAL_MS)
            }
        }
        trackingSyncService.process(
            { title, done, total -> progress.value = Progress(title, done, total) },
            ::completeNotification,
        )
        // The collector never ends by itself, and this scope would wait for it forever
        updates.cancel()
    }

    private fun updateNotificationProgress(title: String, progress: Int, total: Int) {
        val notification =
            progressNotification.setContentText(title).setProgress(total, progress, false).build()
        applicationContext.notificationManager.notify(
            Notifications.Id.Tracking.Progress,
            notification,
        )
    }

    private fun completeNotification() {
        val notification = completeNotification.build()
        applicationContext.notificationManager.notify(
            Notifications.Id.Tracking.Complete,
            notification,
        )
    }

    private data class Progress(val title: String, val done: Int, val total: Int)

    companion object {

        val TAG = "tracking_sync_job"
        private const val PROGRESS_INTERVAL_MS = 500L

        fun doWorkNow(context: Context) {
            if (Injekt.get<LibraryRepairGate>().refuseStart()) return
            val constraints =
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<TrackingSyncJob>()
                    .addTag(TAG)
                    .setConstraints(constraints)
                    .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(TAG, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
