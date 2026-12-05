package eu.kanade.tachiyomi.data.notification

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import androidx.core.app.TaskStackBuilder
import androidx.core.net.toUri
import androidx.work.WorkManager
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.backup.BackupRestoreJob
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.canDeleteChapter
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.download.DownloadJob
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.updater.AppDownloadInstallJob
import eu.kanade.tachiyomi.jobs.follows.StatusSyncJob
import eu.kanade.tachiyomi.jobs.library.LibraryRepairJob
import eu.kanade.tachiyomi.jobs.tracking.TrackingSyncJob
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.ui.main.DeepLinks
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.chapter.updateTrackChapterMarkedAsRead
import eu.kanade.tachiyomi.util.storage.getUriWithAuthority
import eu.kanade.tachiyomi.util.system.getParcelableExtraCompat
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.notificationManager
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.withUIContext
import java.io.File
import kotlinx.coroutines.coroutineScope
import org.nekomanga.BuildConfig.APPLICATION_ID as ID
import org.nekomanga.R
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/**
 * Global [BroadcastReceiver] that runs on UI thread Pending Broadcasts should be made from here.
 * NOTE: Use local broadcasts if possible.
 */
class NotificationReceiver : BroadcastReceiver() {
    /** Download manager. */
    private val downloadManager: DownloadManager by injectLazy()

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            // Dismiss notification
            ACTION_DISMISS_NOTIFICATION ->
                dismissNotification(context, intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1))
            // Resume the download service
            ACTION_RESUME_DOWNLOADS -> DownloadJob.start(context)
            // Pause the download service
            ACTION_PAUSE_DOWNLOADS -> {
                downloadManager.pauseDownloads()
            }
            // Clear the download
            ACTION_CLEAR_DOWNLOADS -> downloadManager.clearQueue()
            // Delete image and dismiss notification
            ACTION_DELETE_IMAGE -> {
                val pendingResult = goAsync()
                launchIO {
                    try {
                        val uri =
                            intent.getParcelableExtraCompat<Uri>(EXTRA_URI)
                                ?: intent.getStringExtra(EXTRA_FILE_LOCATION)?.let { path ->
                                    if (path.startsWith("content://")) Uri.parse(path)
                                    else File(path).toUri()
                                }
                        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                        if (uri != null) {
                            deleteImage(context, uri, notificationId)
                        } else {
                            TimberKt.e { "ACTION_DELETE_IMAGE received with null URI extra" }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            // Cancel library update and dismiss notification
            ACTION_CANCEL_LIBRARY_UPDATE -> {
                val pendingResult = goAsync()
                launchIO {
                    try {
                        cancelLibraryUpdate(context)
                    } catch (e: Exception) {
                        TimberKt.e(e) { "Failed to cancel library update from notification" }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_CANCEL_TRACKING_SYNC -> cancelTrackingSync(context)
            ACTION_CANCEL_FOLLOW_SYNC -> cancelFollowSync(context)
            ACTION_CANCEL_UPDATE_DOWNLOAD -> cancelDownloadUpdate(context)
            ACTION_CANCEL_RESTORE -> cancelRestoreUpdate(context)
            ACTION_CANCEL_LIBRARY_REPAIR -> LibraryRepairJob.stop(context)
            ACTION_START_APP_UPDATE -> {
                val url = intent.getStringExtra(AppDownloadInstallJob.EXTRA_DOWNLOAD_URL) ?: return
                val version = intent.getStringExtra(AppDownloadInstallJob.EXTRA_VERSION) ?: return
                val notifyOnInstall =
                    intent.getBooleanExtra(AppDownloadInstallJob.EXTRA_NOTIFY_ON_INSTALL, false)
                val pendingResult = goAsync()
                launchIO {
                    try {
                        AppDownloadInstallJob.start(
                            context,
                            url,
                            notifyOnInstall,
                            version = version,
                        )
                    } catch (e: Exception) {
                        TimberKt.e(e) { "Failed to start app update from notification" }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            // Share backup file
            ACTION_SHARE_BACKUP -> {
                val uri = intent.getParcelableExtraCompat<Uri>(EXTRA_URI)
                val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                if (uri != null) {
                    shareBackup(context, uri, notificationId)
                } else {
                    TimberKt.e { "ACTION_SHARE_BACKUP received with null URI extra" }
                }
            }
            // Open reader activity
            ACTION_OPEN_CHAPTER -> {
                val pendingResult = goAsync()
                launchIO {
                    try {
                        openChapter(
                            context,
                            intent.getLongExtra(EXTRA_MANGA_ID, -1),
                            intent.getLongExtra(EXTRA_CHAPTER_ID, -1),
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_MARK_AS_READ -> {
                val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                if (notificationId > -1) {
                    dismissNotification(
                        context,
                        notificationId,
                        intent.getIntExtra(EXTRA_GROUP_ID, 0),
                    )
                }
                val urls = intent.getStringArrayExtra(EXTRA_CHAPTER_URL) ?: return
                val mangaId = intent.getLongExtra(EXTRA_MANGA_ID, -1)
                val pendingResult = goAsync()
                launchIO {
                    try {
                        markAsRead(urls, mangaId)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            // download manga chapter
            ACTION_DOWNLOAD_CHAPTER -> {
                val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                if (notificationId > -1) {
                    dismissNotification(
                        context,
                        notificationId,
                        intent.getIntExtra(EXTRA_GROUP_ID, 0),
                    )
                }
                val urls = intent.getStringArrayExtra(EXTRA_CHAPTER_URL) ?: return
                val mangaId = intent.getLongExtra(EXTRA_MANGA_ID, -1)
                if (mangaId > -1) {
                    val pendingResult = goAsync()
                    launchIO {
                        try {
                            downloadChapters(urls, mangaId)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }

            // Share crash dump file
            ACTION_SHARE_CRASH_LOG ->
                shareFile(
                    context,
                    intent.getParcelableExtraCompat<Uri>(EXTRA_URI)!!,
                    "text/plain",
                    intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1),
                )
        }
    }

    /**
     * Dismiss the notification
     *
     * @param notificationId the id of the notification
     */
    private fun dismissNotification(context: Context, notificationId: Int) {
        context.notificationManager.cancel(notificationId)
    }

    /**
     * Called to start share intent to share backup file
     *
     * @param context context of application
     * @param path path of file
     * @param notificationId id of notification
     */
    private fun shareBackup(context: Context, uri: Uri, notificationId: Int) {
        val sendIntent =
            Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_STREAM, uri)
                type = "application/x-protobuf+gzip"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
        // Dismiss notification
        dismissNotification(context, notificationId)
        // Launch share activity
        context.startActivity(sendIntent)
    }

    /**
     * Starts reader activity
     *
     * @param context context of application
     * @param mangaId id of manga
     * @param chapterId id of chapter
     */
    internal suspend fun openChapter(context: Context, mangaId: Long, chapterId: Long) {
        dismissNotification(context, Notifications.ID_NEW_CHAPTERS)
        coroutineScope {
            val chapterRepository: ChapterRepository = Injekt.get()
            val mangaRepository: MangaRepository = Injekt.get()
            val manga = mangaRepository.getMangaById(mangaId)
            val chapter = chapterRepository.getChapterById(chapterId)
            if (manga != null && chapter != null) {
                val mangaIntent =
                    MainActivity.openMangaIntent(context, manga.id).apply {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                val readerIntent = ReaderActivity.newIntent(context, manga, chapter)
                TaskStackBuilder.create(context).run {
                    addNextIntent(mangaIntent)
                    addNextIntent(readerIntent)
                    startActivities()
                }
            } else {
                context.toast(context.getString(R.string.next_chapter_not_found))
            }
        }
    }

    /**
     * Called to start share intent to share backup file
     *
     * @param context context of application
     * @param path path of file
     * @param notificationId id of notification
     */
    private fun shareFile(context: Context, uri: Uri, fileMimeType: String, notificationId: Int) {
        val sendIntent =
            Intent(Intent.ACTION_SEND).apply {
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(null, uri)
                type = fileMimeType
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
        // Dismiss notification
        dismissNotification(context, notificationId)
        // Launch share activity
        context.startActivity(sendIntent)
    }

    /**
     * Called to delete image
     *
     * @param uri uri of the saved image
     * @param notificationId id of notification
     */
    private suspend fun deleteImage(context: Context, uri: Uri, notificationId: Int) {
        val deleted = UniFile.fromUri(context, uri)?.delete() == true
        if (deleted) {
            // Dismiss notification only after successful deletion
            dismissNotification(context, notificationId)
            DiskUtil.scanMedia(context, uri)
        } else {
            TimberKt.e { "Could not delete saved page $uri" }
            withUIContext { context.toast(R.string.could_not_delete_picture) }
        }
    }

    /**
     * Method called when user wants to stop a library update
     *
     * @param context context of application
     * @param notificationId id of notification
     */
    private suspend fun cancelLibraryUpdate(context: Context) {
        LibraryUpdateJob.stop(context)
    }

    private fun cancelTrackingSync(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TrackingSyncJob.TAG)
        Handler().post { dismissNotification(context, Notifications.Id.Tracking.Progress) }
    }

    private fun cancelFollowSync(context: Context) {
        StatusSyncJob.stop(context)
    }

    /** Method called when user wants to mark as read */
    private suspend fun markAsRead(chapterUrls: Array<String>, mangaId: Long) {
        val preferences: PreferencesHelper = Injekt.get()
        val mangaDexPreference: MangaDexPreferences = Injekt.get()
        val chapterRepository: ChapterRepository = Injekt.get()
        val mangaRepository: MangaRepository = Injekt.get()

        val manga = mangaRepository.getMangaById(mangaId) ?: return

        val dbChapters = chapterUrls.mapNotNull { chapterUrl ->
            val chapter =
                chapterRepository.getChapterByUrlAndMangaId(chapterUrl, mangaId)
                    ?: return@mapNotNull null
            chapter.read = true
            chapterRepository.updateChaptersProgress(listOf(chapter))
            chapter
        }
        if (preferences.removeAfterMarkedAsRead().get()) {
            val chaptersToDelete = dbChapters.filter { it.canDeleteChapter() }
            downloadManager.deleteChapters(manga, chaptersToDelete)
        }

        if (mangaDexPreference.readingSync().get()) {
            val (mergedChapters, nonMergedChapters) = dbChapters.partition { it.isMergedChapter() }
            if (nonMergedChapters.isNotEmpty()) {
                val statusHandler: StatusHandler = Injekt.get()
                statusHandler.markChaptersStatus(
                    manga.uuid(),
                    nonMergedChapters.map { it.mangadex_chapter_id },
                )
            }
            if (mergedChapters.isNotEmpty()) {
                val statusHandler: StatusHandler = Injekt.get()
                statusHandler.markMergedChaptersStatus(mergedChapters)
            }
        }
        val newLastChapter = dbChapters.maxByOrNull { it.chapter_number.toInt() }
        LibraryUpdateJob.updateMutableFlow.tryEmit(manga.id)

        updateTrackChapterMarkedAsRead(newLastChapter, mangaId, 0)
    }

    /**
     * Method called when user wants to stop a restore
     *
     * @param context context of application
     */
    private fun cancelRestoreUpdate(context: Context) {
        BackupRestoreJob.stop(context)
    }

    private fun cancelDownloadUpdate(context: Context) {
        AppDownloadInstallJob.stop(context)
        dismissNotification(context, Notifications.ID_UPDATER)
    }

    /**
     * Method called when user wants to download chapters
     *
     * @param chapterUrls URLs of chapter to download
     * @param mangaId id of manga
     */
    private suspend fun downloadChapters(chapterUrls: Array<String>, mangaId: Long) {
        val chapterRepository: ChapterRepository = Injekt.get()
        val mangaRepository: MangaRepository = Injekt.get()

        val manga = mangaRepository.getMangaById(mangaId)
        val chapters = chapterUrls.mapNotNull {
            chapterRepository.getChapterByUrlAndMangaId(it, mangaId)
        }
        if (manga != null && chapters.isNotEmpty()) {
            downloadManager.downloadChapters(manga, chapters)
        }
    }

    companion object {
        private const val NAME = "NotificationReceiver"

        // Called to delete image.
        private const val ACTION_DELETE_IMAGE = "$ID.$NAME.DELETE_IMAGE"

        // Called to launch send intent.
        private const val ACTION_SHARE_BACKUP = "$ID.$NAME.SEND_BACKUP"

        private const val ACTION_SHARE_CRASH_LOG = "$ID.$NAME.SEND_CRASH_LOG"

        // Called to cancel library update.
        private const val ACTION_CANCEL_LIBRARY_UPDATE = "$ID.$NAME.CANCEL_LIBRARY_UPDATE"

        // Called to cancel tracking sync update.
        private const val ACTION_CANCEL_TRACKING_SYNC = "$ID.$NAME.CANCEL_TRACKING_SYNC"

        // Called to cancel follow sync update.
        private const val ACTION_CANCEL_FOLLOW_SYNC = "$ID.$NAME.CANCEL_FOLLOW_SYNC"

        private const val ACTION_CANCEL_UPDATE_DOWNLOAD = "$ID.$NAME.CANCEL_UPDATE_DOWNLOAD"

        private const val ACTION_START_APP_UPDATE = "$ID.$NAME.START_APP_UPDATE"

        // Called to mark as read
        private const val ACTION_MARK_AS_READ = "$ID.$NAME.MARK_AS_READ"

        // Called to cancel restore
        private const val ACTION_CANCEL_RESTORE = "$ID.$NAME.CANCEL_RESTORE"

        // Called to stop the library repair
        private const val ACTION_CANCEL_LIBRARY_REPAIR = "$ID.$NAME.CANCEL_LIBRARY_REPAIR"

        // Called to open chapter
        private const val ACTION_OPEN_CHAPTER = "$ID.$NAME.ACTION_OPEN_CHAPTER"

        // Called to download a chapter
        private const val ACTION_DOWNLOAD_CHAPTER = "$ID.$NAME.ACTION_DOWNLOAD_CHAPTER"

        // Called to resume downloads.
        private const val ACTION_RESUME_DOWNLOADS = "$ID.$NAME.ACTION_RESUME_DOWNLOADS"

        // Called to pause downloads.
        private const val ACTION_PAUSE_DOWNLOADS = "$ID.$NAME.ACTION_PAUSE_DOWNLOADS"

        // Called to clear downloads.
        private const val ACTION_CLEAR_DOWNLOADS = "$ID.$NAME.ACTION_CLEAR_DOWNLOADS"

        // Called to dismiss notification.
        private const val ACTION_DISMISS_NOTIFICATION = "$ID.$NAME.ACTION_DISMISS_NOTIFICATION"

        // Value containing uri.
        private const val EXTRA_URI = "$ID.$NAME.URI"

        // Value containing file location (legacy compatibility for in-flight notifications).
        private const val EXTRA_FILE_LOCATION = "$ID.$NAME.FILE_LOCATION"

        // Value containing notification id.
        private const val EXTRA_NOTIFICATION_ID = "$ID.$NAME.NOTIFICATION_ID"

        // Value containing group id.
        private const val EXTRA_GROUP_ID = "$ID.$NAME.EXTRA_GROUP_ID"

        // Value containing manga id.
        private const val EXTRA_MANGA_ID = "$ID.$NAME.EXTRA_MANGA_ID"

        // Value containing chapter id.
        private const val EXTRA_CHAPTER_ID = "$ID.$NAME.EXTRA_CHAPTER_ID"

        // Value containing chapter url.
        private const val EXTRA_CHAPTER_URL = "$ID.$NAME.EXTRA_CHAPTER_URL"

        /**
         * Returns a [PendingIntent] that resumes the download of a chapter
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun resumeDownloadsPendingBroadcast(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_RESUME_DOWNLOADS
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that pauses the download queue
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun pauseDownloadsPendingBroadcast(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_PAUSE_DOWNLOADS
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns a [PendingIntent] that clears the download queue
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun clearDownloadsPendingBroadcast(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CLEAR_DOWNLOADS
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a service which dismissed the notification
         *
         * @param context context of application
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun dismissNotificationPendingBroadcast(
            context: Context,
            notificationId: Int,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_DISMISS_NOTIFICATION
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Dismisses the notification with [notificationId]. When it is the last one in its group,
         * dismisses the group summary [groupId] instead.
         *
         * @param context context of application
         * @param notificationId id of notification
         * @param groupId id of the group summary; null or 0 for a notification outside a group.
         *   With [Notifications.ID_NEW_CHAPTERS] the notification is a manga's, which is posted
         *   with [Notifications.TAG_NEW_CHAPTERS].
         */
        internal fun dismissNotification(
            context: Context,
            notificationId: Int,
            groupId: Int? = null,
        ) {
            val tag =
                Notifications.TAG_NEW_CHAPTERS.takeIf { groupId == Notifications.ID_NEW_CHAPTERS }
            val groupKey =
                context.notificationManager.activeNotifications
                    .find { it.id == notificationId && it.tag == tag }
                    ?.groupKey
            if (groupId != null && groupId != 0 && groupKey != null && groupKey.isNotEmpty()) {
                val notifications =
                    context.notificationManager.activeNotifications.filter {
                        it.groupKey == groupKey
                    }
                if (notifications.size == 2) {
                    context.notificationManager.cancel(groupId)
                    return
                }
            }
            context.notificationManager.cancel(tag, notificationId)
        }

        /**
         * Returns [PendingIntent] that starts a service which cancels the notification and starts a
         * share activity
         *
         * @param context context of application
         * @param uri uri of the saved image
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun shareImagePendingBroadcast(
            context: Context,
            uri: Uri,
            notificationId: Int,
        ): PendingIntent {
            val shareIntent =
                Intent(Intent.ACTION_SEND).apply {
                    val stream = uri.getUriWithAuthority(context)
                    putExtra(Intent.EXTRA_STREAM, stream)
                    flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    clipData = ClipData.newRawUri(null, stream)
                    type = "image/*"
                }
            val chooser =
                Intent.createChooser(shareIntent, context.getString(R.string.share)).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = shareIntent.clipData
                }
            return PendingIntent.getActivity(
                context,
                0,
                chooser,
                PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a service which removes an image from disk
         *
         * @param context context of application
         * @param uri uri of the saved image
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun deleteImagePendingBroadcast(
            context: Context,
            uri: Uri,
            notificationId: Int,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_DELETE_IMAGE
                    putExtra(EXTRA_URI, uri)
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a reader activity containing chapter.
         *
         * @param context context of application
         * @param manga manga of chapter
         * @param chapter chapter that needs to be opened
         */
        internal fun openChapterPendingActivity(
            context: Context,
            manga: Manga,
            chapter: Chapter,
        ): PendingIntent {
            val mangaIntent =
                MainActivity.openMangaIntent(context, manga.id).apply {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
            val readerIntent = ReaderActivity.newIntent(context, manga, chapter)
            return TaskStackBuilder.create(context).run {
                addNextIntent(mangaIntent)
                addNextIntent(readerIntent)
                checkNotNull(
                    getPendingIntent(
                        manga.id.hashCode(),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
        }

        /**
         * Returns [PendingIntent] that opens release notes for the next update.
         *
         * @param context context of application
         * @param notes notes of the release
         * @param downloadLink download link to the apk
         */
        internal fun openUpdatePendingActivity(
            context: Context,
            notes: String,
            downloadLink: String,
            releaseLink: String,
            version: String = "",
        ): PendingIntent {
            val newIntent =
                Intent(context, MainActivity::class.java)
                    .setAction(DeepLinks.Actions.UpdateNotes)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(DeepLinks.Extras.AppUpdateNotes, notes)
                    .putExtra(DeepLinks.Extras.AppUpdateUrl, downloadLink)
                    .putExtra(DeepLinks.Extras.AppUpdateReleaseUrl, releaseLink)
                    .putExtra(DeepLinks.Extras.AppUpdateVersion, version)

            return PendingIntent.getActivity(
                context,
                downloadLink.hashCode(),
                newIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that opens the manga details controller.
         *
         * @param context context of application
         * @param manga manga of chapter
         */
        internal fun openChapterPendingActivity(
            context: Context,
            manga: Manga,
            groupId: Int,
        ): PendingIntent {
            val newIntent =
                Intent(context, MainActivity::class.java)
                    .setAction(DeepLinks.Actions.Manga)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(DeepLinks.Extras.MangaId, manga.id)
                    .putExtra(DeepLinks.Extras.NotificationId, manga.id.hashCode())
                    .putExtra(DeepLinks.Extras.GroupId, groupId)
            return PendingIntent.getActivity(
                context,
                manga.id.hashCode(),
                newIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that downloads chapters
         *
         * @param context context of application
         * @param manga manga of chapter
         */
        internal fun downloadChaptersPendingBroadcast(
            context: Context,
            manga: Manga,
            chapters: Array<Chapter>,
            groupId: Int,
        ): PendingIntent {
            val newIntent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_DOWNLOAD_CHAPTER
                    putExtra(EXTRA_CHAPTER_URL, chapters.map { it.url }.toTypedArray())
                    putExtra(EXTRA_MANGA_ID, manga.id)
                    putExtra(EXTRA_NOTIFICATION_ID, manga.id.hashCode())
                    putExtra(EXTRA_GROUP_ID, groupId)
                }
            return PendingIntent.getBroadcast(
                context,
                manga.id.hashCode(),
                newIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that opens the error log file in an external viewer
         *
         * @param context context of application
         * @param uri uri of error log file
         * @return [PendingIntent]
         */
        internal fun openErrorOrSkippedLogPendingActivity(
            context: Context,
            uri: Uri?,
        ): PendingIntent {
            val intent =
                Intent().apply {
                    action = Intent.ACTION_VIEW
                    setDataAndType(uri, "text/plain")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }

        /** Returns the PendingIntent that will open the error log in an external text viewer */
        internal fun openFileExplorerPendingActivity(context: Context, uri: Uri): PendingIntent {
            val toLaunch =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "text/plain")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                }
            return PendingIntent.getActivity(
                context,
                0,
                toLaunch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that marks a chapter as read and deletes it if preferred
         *
         * @param context context of application
         * @param manga manga of chapter
         */
        internal fun markAsReadPendingBroadcast(
            context: Context,
            manga: Manga,
            chapters: Array<Chapter>,
            groupId: Int,
        ): PendingIntent {
            val newIntent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_MARK_AS_READ
                    putExtra(EXTRA_CHAPTER_URL, chapters.map { it.url }.toTypedArray())
                    putExtra(EXTRA_MANGA_ID, manga.id)
                    putExtra(EXTRA_NOTIFICATION_ID, manga.id.hashCode())
                    putExtra(EXTRA_GROUP_ID, groupId)
                }
            return PendingIntent.getBroadcast(
                context,
                manga.id.hashCode(),
                newIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a service which stops the library update
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun cancelLibraryUpdatePendingBroadcast(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CANCEL_LIBRARY_UPDATE
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a service which stops the tracking sync
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun cancelTrackingSyncPendingIntent(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CANCEL_TRACKING_SYNC
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a service which stops the follow sync
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun cancelFollowSyncPendingIntent(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CANCEL_FOLLOW_SYNC
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        internal fun startAppUpdatePendingJob(
            context: Context,
            url: String,
            version: String,
            notifyOnInstall: Boolean = false,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_START_APP_UPDATE
                    putExtra(AppDownloadInstallJob.EXTRA_DOWNLOAD_URL, url)
                    putExtra(AppDownloadInstallJob.EXTRA_NOTIFY_ON_INSTALL, notifyOnInstall)
                    putExtra(AppDownloadInstallJob.EXTRA_VERSION, version)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a share activity for a backup file.
         *
         * @param context context of application
         * @param uri uri of backup file
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun shareBackupPendingBroadcast(
            context: Context,
            uri: Uri,
            notificationId: Int,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_SHARE_BACKUP
                    putExtra(EXTRA_URI, uri)
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that cancels the download for a Tachiyomi update
         *
         * @param context context of application
         * @return [PendingIntent]
         */
        internal fun cancelUpdateDownloadPendingBroadcast(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CANCEL_UPDATE_DOWNLOAD
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a share activity for a backup file.
         *
         * @param context context of application
         * @param uri uri of backup file
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun shareBackupPendingBroadcast(
            context: Context,
            uri: Uri,
            isLegacyFormat: Boolean,
            notificationId: Int,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_SHARE_BACKUP
                    putExtra(EXTRA_URI, uri)
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that starts a share activity for a crash log dump file.
         *
         * @param context context of application
         * @param uri uri of file
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun shareCrashLogPendingBroadcast(
            context: Context,
            uri: Uri,
            notificationId: Int,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_SHARE_CRASH_LOG
                    putExtra(EXTRA_URI, uri)
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Returns [PendingIntent] that cancels a backup restore job.
         *
         * @param context context of application
         * @param notificationId id of notification
         * @return [PendingIntent]
         */
        internal fun cancelRestorePendingBroadcast(
            context: Context,
            notificationId: Int,
        ): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CANCEL_RESTORE
                    putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /** Returns [PendingIntent] that stops the library repair job. */
        internal fun cancelLibraryRepairPendingBroadcast(context: Context): PendingIntent {
            val intent =
                Intent(context, NotificationReceiver::class.java).apply {
                    action = ACTION_CANCEL_LIBRARY_REPAIR
                }
            return PendingIntent.getBroadcast(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
