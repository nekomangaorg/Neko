package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.util.system.NetworkState
import eu.kanade.tachiyomi.util.system.launchNonCancellable
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.logging.TimberKt
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/**
 * This class is used to manage chapter downloads in the application. It must be instantiated once
 * and retrieved through dependency injection. You can use this class to queue new chapters or query
 * downloaded chapters.
 *
 * @param context the application context.
 */
class DownloadManager(
    val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    val isRunning: Boolean
        get() = downloader.isRunning

    val isRunningFlow: StateFlow<Boolean>
        get() = downloader.isRunningFlow

    val isPaused: Boolean
        get() = downloader.isPaused

    /** The sources manager. */
    private val sourceManager by injectLazy<SourceManager>()

    private val mangaRepository: MangaRepository = Injekt.get()

    private val libraryRepairGate: LibraryRepairGate by injectLazy()

    /**
     * Downloads provider, used to retrieve the folders where the chapters are or should be stored.
     */
    private val provider = DownloadProvider(context)

    /** Cache of downloaded chapters. */
    private val cache = DownloadCache(provider, sourceManager)

    /** Downloader whose only task is to download chapters. */
    private val downloader = Downloader(context, provider, cache, sourceManager, ioDispatcher)

    private val notifier by lazy { DownloadNotifier(context) { System.currentTimeMillis() } }

    val isReindexing: Boolean
        get() = cache.isReindexing.get()

    /** Queue to delay the deletion of a list of chapters until triggered. */
    private val pendingDeleter = DownloadPendingDeleter(context)

    val queueState
        get() = downloader.queueState

    // For use by DownloadJob only
    fun downloaderStart() = downloader.start()

    fun downloaderStop(reason: String? = null) = downloader.stop(reason)

    val isDownloaderRunning
        get() = DownloadJob.isRunningFlow(context)

    private val _removedChaptersFlow = MutableSharedFlow<Long>()
    val removedChaptersFlow = _removedChaptersFlow.asSharedFlow()

    /**
     * Starts the downloader through DownloadJob unless the downloader is running. A worker that
     * still reads as running may be about to finish, so the REPLACE enqueue swaps it for one that
     * starts the downloader. DownloadJob.start only enqueues and does not wait on WorkManager, so
     * this is safe on the main thread.
     */
    fun startDownloads() {
        if (downloader.isRunning) return
        DownloadJob.start(context)
    }

    /**
     * Tells the downloader to stop downloads.
     *
     * @param reason an optional reason for being stopped, used to notify the user.
     */
    fun stopDownloads(reason: String? = null) {
        downloader.stop(reason)
    }

    /** Tells the downloader to pause downloads. */
    fun pauseDownloads() {
        downloader.pause()
    }

    /**
     * Empties the download queue.
     *
     * @param isNotification value that determines if status is set (needed for view updates)
     */
    fun clearQueue() {
        scope.launchNonCancellable {
            deletePendingDownloads(queueState.value)
            downloader.clearQueue()
            downloader.stop()
        }
    }

    /**
     * Returns the download from queue if the chapter is queued for download else it will return
     * null which means that the chapter is not queued for download
     *
     * @param chapterId the chapter to check.
     */
    fun getQueuedDownloadOrNull(chapterId: Long): Download? {
        return queueState.value.find { it.chapterItem.id == chapterId }
    }

    suspend fun startDownloadNow(chapter: Chapter) {
        chapter.id ?: return
        if (chapter.isUnavailable) return
        val chapterId = chapter.id!!
        // If not in queue try to start a new download
        val toAdd =
            getQueuedDownloadOrNull(chapterId) ?: Download.fromChapterId(chapterId) ?: return
        reorderQueue { queue -> queue.withDownloadsFirst(listOf(toAdd)) }
        startDownloads()
    }

    /**
     * Reorders the download queue.
     *
     * @param reorder builds the new queue from the current one, or returns null to leave it alone.
     *   It runs under the downloader's queue lock, so it must not block.
     */
    fun reorderQueue(reorder: (List<Download>) -> List<Download>?) {
        downloader.updateQueue(reorder)
    }

    /**
     * Tells the downloader to enqueue the given list of chapters.
     *
     * @param manga the manga of the chapters.
     * @param chapters the list of chapters to enqueue.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    fun downloadChapters(manga: Manga, chapters: List<Chapter>, autoStart: Boolean = true) {
        downloader.queueChapters(manga, chapters.filterNot { it.isUnavailable }, autoStart)
    }

    /**
     * Tells the downloader to enqueue the given list of downloads at the start of the queue.
     *
     * @param downloads the list of downloads to enqueue.
     */
    fun addDownloadsToStartOfQueue(downloads: List<Download>) {
        if (libraryRepairGate.refuseStart()) return
        if (downloads.isEmpty()) return
        reorderQueue { queue -> queue.withDownloadsFirst(downloads) }
        startDownloads()
    }

    /**
     * Builds the page list of a downloaded chapter.
     *
     * @param manga the manga of the chapter.
     * @param chapter the downloaded chapter.
     * @return the list of pages from the chapter.
     */
    fun buildPageList(manga: Manga, chapter: Chapter): List<Page> {
        val chapterDir = provider.findChapterDir(chapter, manga)
        val files = chapterDir?.listFiles().orEmpty().filter { "image" in it.type.orEmpty() }

        if (files.isEmpty()) {
            throw Exception(context.getString(R.string.no_pages_found))
        }

        return files
            .sortedBy { it.name }
            .mapIndexed { i, file -> Page(i, uri = file.uri).apply { status = Page.State.READY } }
    }

    /**
     * Returns true if the chapter is downloaded.
     *
     * @param chapter the chapter to check.
     * @param manga the manga of the chapter.
     * @param skipCache whether to skip the directory cache and check in the filesystem.
     */
    fun isChapterDownloaded(chapter: Chapter, manga: Manga, skipCache: Boolean = false): Boolean {
        return cache.isChapterDownloaded(chapter, manga, skipCache)
    }

    fun downloadedChapterName(chapter: Chapter): Set<String> {
        return provider.getValidChapterDirOrFileNames(chapter).toHashSet()
    }

    /**
     * Returns the amount of downloaded chapters for a manga.
     *
     * @param manga the manga to check.
     */
    fun getDownloadCount(manga: Manga): Int {
        return cache.getDownloadCount(manga)
    }

    /**
     * Returns the amount of downloaded chapters for a manga.
     *
     * @param manga the manga to check.
     */
    fun getDownloadCounts(manga: List<Manga>): Map<Long, Int> {
        return cache.getDownloadCounts(manga.mapNotNull { it.id })
    }

    /**
     * Returns the amount of downloaded chapters for a list of manga IDs.
     *
     * @param mangaIds the list of manga IDs to check.
     */
    fun getDownloadCountsById(mangaIds: List<Long>): Map<Long, Int> {
        return cache.getDownloadCounts(mangaIds)
    }

    /** Returns the list of downloaded file names */
    fun getAllDownloads(manga: Manga): List<UniFile> {
        return cache.getAllDownloadFiles(manga)
    }

    /**
     * Calls delete chapter, which deletes temp downloads
     *
     * @param downloads list of downloads to cancel
     */
    suspend fun deletePendingDownloads(downloads: List<Download>) {
        val downloadsByManga = downloads.groupBy { it.chapterItem.mangaId }
        downloadsByManga.forEach { entry ->
            val manga = entry.value.first().mangaItem
            val dbManga = mangaRepository.getMangaById(manga.id) ?: return
            deleteChapters(dbManga, entry.value.map { it.chapterItem.toDbChapter() })
        }
    }

    /**
     * Calls delete chapter, which deletes temp downloads
     *
     * @param downloads list of downloads to cancel
     */
    suspend fun deletePendingDownloadsItems(downloads: List<DownloadItem>) {
        val downloadsByManga = downloads.groupBy { it.mangaItem.id }
        downloadsByManga.forEach { entry ->
            val manga = entry.value.first().mangaItem
            val dbManga = mangaRepository.getMangaById(manga.id) ?: return
            deleteChapters(dbManga, entry.value.map { it.chapterItem.chapter.toDbChapter() })
        }
    }

    /**
     * Deletes the directories of a list of partially downloaded chapters.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     * @param source the source of the chapters.
     */
    fun deleteChapters(manga: Manga, chapters: List<Chapter>) {
        scope.launchNonCancellable {
            launchNonCancellable { cache.removeChapters(chapters, manga) }
            launchNonCancellable { removeFromDownloadQueue(chapters) }

            try {

                val mangaDir = provider.findMangaDir(manga)

                val chapterDirs =
                    provider.findChapterDirs(chapters, manga) +
                        provider.findTempChapterDirs(chapters, manga)

                if (chapterDirs.isEmpty()) {
                    launchNonCancellable { pendingDeleter.deletePendingChapter(manga, chapters) }
                } else {

                    launchNonCancellable {
                        chapterDirs.forEach { it.delete() }
                        pendingDeleter.deletePendingChapter(manga, chapters)

                        // Delete manga directory if empty
                        if (mangaDir?.listFiles()?.isEmpty() == true) {
                            deleteManga(manga, removeQueued = false)
                        }
                        if (manga.id != null) {
                            _removedChaptersFlow.emit(manga.id!!)
                        }
                    }
                }
            } catch (e: Exception) {
                TimberKt.e(e) { "error deleting chapters" }
            }
        }
    }

    private fun removeFromDownloadQueue(chapters: List<Chapter>) {
        downloader.removeFromQueueAndRestart(chapters)
    }

    /** return the list of all manga folders */
    fun getMangaFolders(): List<UniFile> {
        return provider.findSourceDir()?.listFiles()?.toList() ?: emptyList()
    }

    /** return the list of all manga folders */
    fun getMangaDirName(manga: Manga): String {
        return provider.getMangaDirName(manga)
    }

    fun createMangaFolder(manga: Manga) {
        provider.getMangaDir(manga)
    }

    fun updateDownloadCacheForManga(manga: Manga) {
        cache.updateManga(manga)
    }

    /**
     * Deletes the directories of chapters that were read or have no match
     *
     * @param allChapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     */
    fun cleanupChapters(
        allChapters: List<Chapter>,
        manga: Manga,
        removeRead: Boolean,
        removeNonFavorite: Boolean,
    ): Int {
        var cleaned = 0

        // Deleting the folder of a manga with queued chapters would delete their downloads, so
        // such a manga gets the same cleanup as a library manga.
        if (removeNonFavorite && !manga.favorite && queuedChapterIds(manga).isEmpty()) {
            val mangaFolder = provider.getMangaDir(manga)
            cleaned += 1 + (mangaFolder.listFiles()?.size ?: 0)
            mangaFolder.delete()
            cache.removeManga(manga)
            return cleaned
        }

        val filesWithNoChapter =
            provider.findUnmatchedChapterDirs(allChapters, manga) {
                // allChapters misses a chapter added after it was read, and the queue keeps the
                // name a chapter had when it was queued. A download names its temp folder from
                // the database row when it starts, so either list can hold the matching name.
                val queued =
                    queueState.value
                        .filter { it.mangaItem.id == manga.id }
                        .map { it.chapterItem.toDbChapter() }
                val queuedIds = queued.map { it.id }.toSet()
                queued + allChapters.filter { it.id in queuedIds }
            }
        cleaned += filesWithNoChapter.size
        cache.removeFolders(filesWithNoChapter.mapNotNull { it.name }, manga)
        filesWithNoChapter.forEach { it.delete() }

        if (removeRead) {
            val readChapters = allChapters.filter { it.read }
            val readChapterDirs = provider.findChapterDirs(readChapters, manga)
            readChapterDirs.forEach { it.delete() }
            cleaned += readChapterDirs.size
            cache.removeChapters(readChapters, manga)
        }

        // The temp files of queued chapters stay in the folder until their downloads finish.
        if (cache.getDownloadCount(manga) == 0 && queuedChapterIds(manga).isEmpty()) {
            val mangaFolder = provider.getMangaDir(manga)
            val size = mangaFolder.listFiles()?.size ?: 0
            if (size == 0) {
                mangaFolder.delete()
                cache.removeManga(manga)
            } else {
                TimberKt.e { "Cache and download folder doesn't match for ${manga.displayTitle()}" }
            }
        }
        return cleaned
    }

    private fun queuedChapterIds(manga: Manga): Set<Long> =
        queueState.value.filter { it.mangaItem.id == manga.id }.map { it.chapterItem.id }.toSet()

    /**
     * Deletes the directory of a downloaded manga.
     *
     * @param manga the manga to delete.
     * @param source the source of the manga.
     */
    suspend fun deleteManga(manga: Manga, removeQueued: Boolean = true) {
        withContext(Dispatchers.IO) {
            if (removeQueued) {
                downloader.removeFromQueueAndRestart(manga)
            }
            provider.findMangaDir(manga)?.delete()
            cache.removeManga(manga)
        }
    }

    /**
     * Adds a list of chapters to be deleted later.
     *
     * @param chapters the list of chapters to delete.
     * @param manga the manga of the chapters.
     */
    fun enqueueDeleteChapters(chapters: List<Chapter>, manga: Manga) {
        pendingDeleter.addChapters(chapters, manga)
    }

    /** Triggers the execution of the deletion of pending chapters. */
    fun deletePendingChapters() {
        val pendingChapters = pendingDeleter.getPendingChapters()
        for ((manga, chapters) in pendingChapters) {
            deleteChapters(manga, chapters)
        }
    }

    /**
     * Renames an already downloaded chapter
     *
     * @param manga the manga of the chapter.
     * @param oldChapter the existing chapter with the old name.
     * @param newChapter the target chapter with the new name.
     */
    fun renameChapter(manga: Manga, oldChapter: Chapter, newChapter: Chapter) {
        var newName = provider.getChapterDirName(newChapter)
        val mangaDir = provider.getMangaDir(manga)

        val oldDownload =
            provider.getValidChapterDirOrFileNames(oldChapter).firstNotNullOfOrNull {
                mangaDir.findFile(it)
            } ?: return
        val oldName = oldDownload.name

        if (oldDownload.isFile && oldName?.endsWith(".cbz") == true) {
            newName += ".cbz"
        }

        if (oldName == newName) return

        // A rename can replace the download of another chapter that has the new name. Storage that
        // ignores the letter case also finds the old file for a new name that differs in case only.
        val isNameTaken =
            !newName.equals(oldName, ignoreCase = true) && mangaDir.findFile(newName) != null

        if (!isNameTaken && oldDownload.renameTo(newName)) {
            cache.removeChapters(listOf(oldChapter), manga)
            cache.addChapter(newName, manga)
        } else {
            TimberKt.e { "Could not rename downloaded chapter: $oldName" }
        }
    }

    // forceRefresh the cache
    fun refreshCache() {
        cache.forceRenewCache()
    }

    suspend fun reindexDownloads(): Boolean =
        withContext(ioDispatcher) {
            if (!cache.isReindexing.compareAndSet(false, true)) {
                return@withContext false
            }
            try {
                notifier.showReindexProgress(0, 0, null)
                cache.renewCache { progress, total, title ->
                    notifier.showReindexProgress(progress, total, title)
                }
                notifier.showReindexComplete()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Error reindexing downloads" }
                false
            } finally {
                withContext(NonCancellable) {
                    cache.cancelRenewJob()
                    notifier.dismissReindexProgress()
                    cache.isReindexing.set(false)
                }
            }
        }

    val downloadCacheUpdatedFlow: Flow<Unit>
        get() = cache.changes

    fun statusFlow(): Flow<Download> =
        queueState
            .flatMapLatest { downloads ->
                downloads.map { download -> download.statusFlow.map { download } }.merge()
            }
            .onStart {
                emitAll(
                    queueState.value
                        .filter { download -> download.status == Download.State.DOWNLOADING }
                        .asFlow(),
                )
            }

    fun progressFlow(): Flow<Download> =
        queueState
            .flatMapLatest { downloads ->
                downloads.map { download -> download.progressFlow.drop(1).map { download } }.merge()
            }
            .onStart {
                emitAll(
                    queueState.value
                        .filter { download -> download.status == Download.State.DOWNLOADING }
                        .asFlow(),
                )
            }

    fun networkStateFlow(): Flow<NetworkState> {
        return context.networkStateFlow()
    }
}

/**
 * The queue with [downloads] at the top, in their order, followed by the rest of the queue. A
 * chapter that is already queued moves to the top once and keeps its queued download. The passed
 * one can be older: startDownloadNow builds a new download before it takes the queue lock, and the
 * reader puts back a download it removed when the chapter was opened.
 */
internal fun List<Download>.withDownloadsFirst(downloads: List<Download>): List<Download> {
    val queued = associateBy { it.chapterItem.id }
    val first = downloads.map { queued[it.chapterItem.id] ?: it }.distinctBy { it.chapterItem.id }
    val firstIds = first.mapTo(HashSet()) { it.chapterItem.id }
    return first + filterNot { it.chapterItem.id in firstIds }
}
