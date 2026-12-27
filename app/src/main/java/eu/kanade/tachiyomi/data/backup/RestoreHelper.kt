package eu.kanade.tachiyomi.data.backup

import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupReadingStat
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.History
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MangaCategory
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.util.lang.chop
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.notificationManager
import java.io.File
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max
import org.nekomanga.R
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.HistoryRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.ReadingHistoryStat
import org.nekomanga.data.database.repository.ReadingHistoryStatRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.logging.TimberKt
import uy.kohesive.injekt.injectLazy

class RestoreHelper(val context: Context) {

    val appDatabase: AppDatabase by injectLazy()
    val categoryRepository: CategoryRepository by injectLazy()
    val chapterRepository: ChapterRepository by injectLazy()
    val historyRepository: HistoryRepository by injectLazy()
    val mangaRepository: MangaRepository by injectLazy()
    val mergeMangaRepository: MergeMangaRepository by injectLazy()
    val readingHistoryStatRepository: ReadingHistoryStatRepository by injectLazy()
    val trackRepository: TrackRepository by injectLazy()
    val trackManager: TrackManager by injectLazy()

    /** Pending intent of action that cancels the library update */
    val cancelIntent by lazy {
        NotificationReceiver.cancelRestorePendingBroadcast(
            context,
            Notifications.ID_RESTORE_PROGRESS,
        )
    }

    /** keep a partially constructed progress notification for resuse */
    val progressNotification by lazy {
        NotificationCompat.Builder(context, Notifications.CHANNEL_BACKUP_RESTORE_PROGRESS)
            .setContentTitle(context.getString(R.string.app_name))
            .setSmallIcon(R.drawable.ic_neko_notification)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setColor(ContextCompat.getColor(context, R.color.iconOutline))
            .addAction(
                R.drawable.ic_close_24dp,
                context.getString(android.R.string.cancel),
                cancelIntent,
            )
    }

    /** Get the PendingIntent for the error log */
    fun getErrorLogIntent(path: String, file: String): PendingIntent {
        val destFile = File(path, file)
        val uri = destFile.getUriCompat(context.applicationContext)
        return NotificationReceiver.openFileExplorerPendingActivity(context, uri)
    }

    /**
     * Shows the notification containing the currently updating manga and the progress.
     *
     * @param manga the manga that's being updated.
     * @param current the current progress.
     * @param total the total progress.
     */
    fun showProgressNotification(current: Int, total: Int, title: String) {
        context.notificationManager.notify(
            Notifications.ID_RESTORE_PROGRESS,
            progressNotification
                .setContentTitle(title.chop(30))
                .setContentText(context.getString(R.string.restoring_progress, current, total))
                .setProgress(total, current, false)
                .build(),
        )
    }

    /**
     * Show an error notification if something happens that prevents the restore from
     * starting/working
     */
    fun showErrorNotification(errorMessage: String) {
        val resultNotification =
            NotificationCompat.Builder(context, Notifications.CHANNEL_BACKUP_RESTORE_ERROR)
                .setContentTitle(context.getString(R.string.restore_error))
                .setContentText(errorMessage)
                .setSmallIcon(R.drawable.ic_error_24dp)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setColor(ContextCompat.getColor(context, R.color.colorError))
        context.notificationManager.notify(
            Notifications.ID_BACKUP_RESTORE_ERROR,
            resultNotification.build(),
        )
    }

    /** Show the result notification with option to show the error log */
    fun showResultNotification(
        path: String?,
        file: String?,
        categoriesAmount: Int,
        restoreProgress: Int,
        restoreAmount: Int,
        skippedAmount: Int,
        totalAmount: Int,
        cancelled: Int,
        errors: List<String>,
        trackingErrorsInitial: List<String>,
    ) {
        val content = mutableListOf<String>()
        if (categoriesAmount > 0) {
            content.add(
                context.resources.getQuantityString(
                    R.plurals.restore_categories,
                    categoriesAmount,
                    categoriesAmount,
                ),
            )
        }

        content.add(
            context.getString(
                R.string.restore_completed_successful,
                restoreProgress.toString(),
                restoreAmount.toString(),
            ),
        )

        content.add(context.getString(R.string.restore_completed_errors, errors.size.toString()))

        if (skippedAmount > 0) {
            content.add(
                context.getString(
                    R.string.restore_skipped,
                    skippedAmount.toString(),
                    totalAmount.toString(),
                ),
            )
        }

        val trackingErrors = trackingErrorsInitial.distinct()
        if (trackingErrors.isNotEmpty()) {
            val trackingErrorsString = trackingErrors.distinct().joinToString("\n")
            content.add(trackingErrorsString)
        }
        if (cancelled > 0) {
            content.add(context.getString(R.string.restore_content_skipped, cancelled))
        }

        val restoreString = content.joinToString("\n")

        val resultNotification =
            NotificationCompat.Builder(context, Notifications.CHANNEL_BACKUP_RESTORE_COMPLETE)
                .setContentTitle(context.getString(R.string.restore_completed))
                .setContentText(restoreString)
                .setStyle(NotificationCompat.BigTextStyle().bigText(restoreString))
                .setSmallIcon(R.drawable.ic_neko_notification)
                .setColor(ContextCompat.getColor(context, R.color.iconOutline))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
        if (!path.isNullOrEmpty() && !file.isNullOrEmpty()) {
            resultNotification.addAction(
                R.drawable.ic_close_24dp,
                context.getString(R.string.view_log),
                getErrorLogIntent(path, file),
            )
        }
        context.notificationManager.notify(
            Notifications.ID_RESTORE_COMPLETE,
            resultNotification.build(),
        )
    }

    /** Write errors to error log */
    fun writeErrorLog(
        errors: List<String>,
        skippedAmount: Int,
        skippedTitles: List<String>,
    ): File? {
        try {
            if (errors.isNotEmpty() || skippedTitles.isNotEmpty()) {
                val destFile = File(context.externalCacheDir, "neko_restore.log")

                destFile.bufferedWriter().use { out ->
                    if (skippedAmount > 0) {
                        out.write("skipped titles: \n")
                        skippedTitles.forEach { message -> out.write("$message\n") }
                    }
                    if (errors.isNotEmpty()) {
                        out.write("\n\nErrors: \n")
                        errors.forEach { message -> out.write("$message\n") }
                    }
                }
                return destFile
            }
        } catch (e: Exception) {
            TimberKt.e(e) { "Error writing error file" }
        }
        return null
    }

    suspend fun restoreMangaNoFetch(manga: Manga, dbManga: Manga) {
        val backupFavorite = manga.favorite
        manga.id = dbManga.id
        manga.copyFrom(dbManga)
        manga.initialized = false
        manga.favorite = dbManga.favorite || backupFavorite
        mangaRepository.updateManga(manga)
    }

    /**
     * Restore the categories from proto backup
     *
     * @param backupCategories list containing categories
     */
    internal suspend fun restoreCategories(backupCategories: List<BackupCategory>) {
        // Get categories from file and from db
        val dbCategories = categoryRepository.getCategories()
        appDatabase.withTransaction {
            // Iterate over them
            backupCategories
                .map { it.getCategoryImpl() }
                .forEach { category ->
                    // Used to know if the category is already in the db
                    var found = false
                    for (dbCategory in dbCategories) {
                        // If the category is already in the db, assign the id to the file's
                        // category
                        // and do nothing
                        if (category.name == dbCategory.name) {
                            category.id = dbCategory.id
                            found = true
                            break
                        }
                    }
                    // If the category isn't in the db, remove the id and insert a new category
                    // Store the inserted id in the category
                    if (!found) {
                        // Let the db assign the id
                        category.id = categoryRepository.insertCategory(category)
                    }
                }
        }
    }

    /**
     * Restores the categories a manga is in.
     *
     * @param manga the manga whose categories have to be restored.
     * @param categories the categories to restore.
     */
    internal suspend fun restoreCategoriesForManga(
        manga: Manga,
        categories: List<Int>,
        backupCategories: List<BackupCategory>,
        dbCategories: List<Category>,
    ) {
        val mangaCategoriesToUpdate = ArrayList<MangaCategory>(categories.size)
        categories.forEach { backupCategoryOrder ->
            backupCategories
                .firstOrNull { it.order == backupCategoryOrder }
                ?.let { backupCategory ->
                    dbCategories
                        .firstOrNull { dbCategory -> dbCategory.name == backupCategory.name }
                        ?.let { dbCategory ->
                            mangaCategoriesToUpdate += MangaCategory.create(manga, dbCategory)
                        }
                }
        }

        // Update database
        if (mangaCategoriesToUpdate.isNotEmpty() && manga.id != null) {
            categoryRepository.setMangaCategories(
                mangaCategories = mangaCategoriesToUpdate,
                mangaIds = listOf(manga.id!!),
            )
        }
    }

    /** Restores durable reading stats directly without requiring live manga or chapter rows. */
    internal suspend fun restoreReadingStats(backupReadingStats: List<BackupReadingStat>) {
        if (backupReadingStats.isEmpty()) return
        readingHistoryStatRepository.upsertRestoredStats(
            backupReadingStats.map { it.toReadingHistoryStat() },
        )
    }

    /**
     * Restore history from backup and optionally seed durable reading stats for legacy backups.
     *
     * @param history list containing history to be restored
     * @param seedReadingStats true when the backup has no top-level reading stats
     */
    internal suspend fun restoreHistoryForManga(
        history: List<BackupHistory>,
        manga: Manga,
        updatedChapters: List<Chapter>,
        preFetchedDbHistories: List<History>? = null,
        seedReadingStats: Boolean = false,
        preFetchedDbChapters: List<Chapter>? = null,
    ) {
        val mangaId = manga.id ?: return

        // List containing history to be updated
        val historyToBeUpdated = ArrayList<History>(history.size)
        val statsToSeed =
            if (seedReadingStats) ArrayList<ReadingHistoryStat>(history.size) else null

        val dbHistories =
            (preFetchedDbHistories ?: historyRepository.getHistoryByMangaId(mangaId)).associateBy {
                it.chapter_id
            }
        val dbChaptersMap = buildMap {
            preFetchedDbChapters?.forEach { put(it.url, it) }
            updatedChapters.forEach { put(it.url, it) }
        }
        val resolvedMangaTitle = manga.displayTitle().ifBlank { manga.title }

        for ((url, lastRead, readDuration) in history) {
            val chapter = dbChaptersMap[url]
            if (chapter != null) {
                val dbHistory = dbHistories[chapter.id]
                // Check if history already in database and update
                if (dbHistory != null) {
                    dbHistory.apply {
                        last_read = max(lastRead, dbHistory.last_read)
                        time_read = max(readDuration, dbHistory.time_read)
                    }
                    historyToBeUpdated.add(dbHistory)
                } else {
                    // If not in database create
                    val historyToAdd =
                        History.create(chapter).apply {
                            last_read = lastRead
                            time_read = readDuration
                        }
                    historyToBeUpdated.add(historyToAdd)
                }
            }

            if (statsToSeed != null && lastRead > 0L && url.isNotBlank()) {
                val readDate =
                    Instant.ofEpochMilli(lastRead)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .toString()
                statsToSeed.add(
                    ReadingHistoryStat(
                        id = 0L,
                        mangaUrl = manga.url,
                        mangaId = mangaId,
                        mangaTitle = resolvedMangaTitle,
                        chapterUrl = url,
                        chapterId = chapter?.id,
                        chapterNumber = chapter?.chapter_number ?: -1f,
                        chapterName = chapter?.name ?: "",
                        scanlator = chapter?.scanlator,
                        readDate = readDate,
                        firstReadAt = lastRead,
                        lastReadAt = lastRead,
                        timeRead = readDuration.coerceAtLeast(0L),
                        completed = chapter?.read ?: false,
                        hiddenFromFeed = false,
                    ),
                )
            }
        }

        if (historyToBeUpdated.isNotEmpty()) {
            historyRepository.upsertHistoryList(historyToBeUpdated)
        }

        if (!statsToSeed.isNullOrEmpty()) {
            readingHistoryStatRepository.upsertRestoredStats(statsToSeed)
        }
    }

    /**
     * Restores the sync of a manga.
     *
     * @param manga the manga whose sync have to be restored.
     * @param tracks the track list to restore.
     */
    internal suspend fun restoreTrackForManga(
        manga: Manga,
        tracks: List<Track>,
        preFetchedDbTracks: List<Track>? = null,
    ) {
        // Fix foreign keys with the current manga id
        val needToUpdate = tracks.any { it.manga_id != manga.id!! }

        tracks.map { it.manga_id = manga.id!! }

        val validTracks = tracks.filter { TrackManager.isValidTracker(it.sync_id) }

        // Get tracks from database
        val dbTracks = preFetchedDbTracks ?: trackRepository.getTracksForManga(manga.id!!)
        val trackToUpdate = mutableListOf<Track>()

        validTracks.forEach { track ->
            val service = trackManager.getService(track.sync_id)
            if (service != null) {
                var isInDatabase = false
                for (dbTrack in dbTracks) {
                    if (track.sync_id == dbTrack.sync_id) {
                        // The sync is already in the db, only update its fields
                        if (track.media_id != dbTrack.media_id) {
                            dbTrack.media_id = track.media_id
                        }
                        // -1L was nullsafe replacement
                        if (track.library_id != -1L && track.library_id != dbTrack.library_id) {
                            dbTrack.library_id = track.library_id
                        }
                        dbTrack.last_chapter_read =
                            max(dbTrack.last_chapter_read, track.last_chapter_read)
                        isInDatabase = true
                        trackToUpdate.add(dbTrack)
                        break
                    }
                }
                if (!isInDatabase) {
                    // Insert new sync. Let the db assign the id
                    track.id = null
                    trackToUpdate.add(track)
                }
            }
        }
        // Update database
        if (trackToUpdate.isNotEmpty() || needToUpdate) {
            trackRepository.insertTracks(trackToUpdate)
        }
    }

    suspend fun restoreMergeMangaForManga(
        manga: Manga,
        mergeMangaList: List<MergeMangaImpl>,
        preFetchedDbMergeMangaList: List<MergeMangaImpl>? = null,
    ) {
        val dbMergeMangaList =
            preFetchedDbMergeMangaList ?: mergeMangaRepository.getMergeMangaList(manga.id!!)
        // Holds the backup's merges too, so a merge the backup lists twice goes in once
        val seenMergeKeys = dbMergeMangaList.map { it.mergeType.mergeKey(it.url) }.toMutableSet()
        mergeMangaList.forEach { mergeManga ->
            if (seenMergeKeys.add(mergeManga.mergeType.mergeKey(mergeManga.url))) {
                val newMergeManga = mergeManga.copy(mangaId = manga.id!!)
                mergeMangaRepository.insertMergeManga(newMergeManga)
            }
        }
    }

    internal suspend fun restoreChaptersForMangaOffline(
        manga: Manga,
        chapters: List<Chapter>,
        preFetchedDbChapters: List<Chapter>? = null,
    ): List<Chapter> {
        val dbChapters = preFetchedDbChapters ?: chapterRepository.getChaptersForManga(manga.id!!)
        val dbChaptersMap = dbChapters.associateBy { it.url }

        chapters.forEach { chapter ->
            val dbChapter = dbChaptersMap[chapter.url]

            if (dbChapter != null) {
                chapter.id = dbChapter.id

                chapter.copyFrom(dbChapter as SChapter)
                if (dbChapter.read && !chapter.read) {
                    chapter.read = dbChapter.read
                    chapter.last_page_read = dbChapter.last_page_read
                } else if (chapter.last_page_read == 0 && dbChapter.last_page_read != 0) {
                    chapter.last_page_read = dbChapter.last_page_read
                }
                if (!chapter.bookmark && dbChapter.bookmark) {
                    chapter.bookmark = dbChapter.bookmark
                }
            } else {
                chapter.mangadex_chapter_id = MdUtil.getChapterUUID(chapter.url)
            }
            chapter.manga_id = manga.id
        }

        val newChapters = chapters.groupBy { it.id != null }
        newChapters[true]?.let { chapterRepository.updateKnownChaptersBackup(it) }

        // Populate chapter.id from the put results to correctly process History later
        newChapters[false]?.let { newChaps ->
            // Room returns a List<Long> of the new IDs in the exact order they were inserted
            val insertedIds = chapterRepository.insertChapters(newChaps)

            // Map the new IDs back to the chapter objects so History can use them
            newChaps.forEachIndexed { index, insertedChap -> insertedChap.id = insertedIds[index] }
        }

        return chapters
    }
}
