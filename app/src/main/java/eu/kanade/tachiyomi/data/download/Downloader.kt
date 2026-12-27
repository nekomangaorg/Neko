package eu.kanade.tachiyomi.data.download

import android.content.Context
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.network.httpErrorMessage
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.source.online.MangaDex
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.manga.toSimpleManga
import eu.kanade.tachiyomi.util.storage.saveTo
import eu.kanade.tachiyomi.util.system.ImageUtil
import eu.kanade.tachiyomi.util.system.withIOContext
import java.io.BufferedOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import okhttp3.Response
import org.nekomanga.R
import org.nekomanga.constants.Constants.TMP_DIR_SUFFIX
import org.nekomanga.constants.Constants.TMP_FILE_SUFFIX
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.reader.ReaderPreferences
import org.nekomanga.logging.TimberKt
import tachiyomi.core.util.storage.DiskUtil
import tachiyomi.core.util.storage.DiskUtil.NOMEDIA_FILE
import uy.kohesive.injekt.injectLazy

class Downloader(
    private val context: Context,
    private val provider: DownloadProvider,
    private val cache: DownloadCache,
    private val sourceManager: SourceManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val preferences: PreferencesHelper by injectLazy()
    private val readerPreferences: ReaderPreferences by injectLazy()
    private val chapterCache: ChapterCache by injectLazy()

    private val chapterRepository: ChapterRepository by injectLazy()

    private val mangaRepository: MangaRepository by injectLazy()

    private val libraryRepairGate: LibraryRepairGate by injectLazy()

    /** Store for persisting downloads across restarts. */
    private val store = DownloadStore(context, sourceManager)

    /** Queue where active downloads are kept. */
    private val _queueState = MutableStateFlow<List<Download>>(emptyList())
    val queueState = _queueState.asStateFlow()

    /** Notifier for the downloader state and progress. */
    private val notifier by lazy { DownloadNotifier(context) }

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    @Volatile private var downloaderJob: Job? = null

    /**
     * Held by the check that stops the downloader once nothing is left to download and by
     * [queueChapters] while it adds chapters, so a chapter queued as the last download finishes is
     * either seen by that check or starts the downloader again. [updateQueue] and
     * [removeFromQueueAndRestart] hold it from pause to start, and [isRunning] reads under it, so a
     * restart never reads as stopped. [start], [stop], [pause] and [clearQueue] run under it whole,
     * so a start on one thread never lands in the middle of a stop, pause or clear on another.
     */
    private val queueLock = Any()

    /** Whether the downloader is running. DownloadJob ends once this reads false. */
    val isRunning: Boolean
        get() = synchronized(queueLock) { downloaderJob?.isActive ?: false }

    private val _isRunningFlow = MutableStateFlow(false)

    /**
     * [isRunning] as a flow. A restart shows up here as false then true, so a reader that ends on
     * false has to check [isRunning] too, which waits for the restart to finish.
     */
    val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

    /** Whether the downloader is paused */
    @Volatile var isPaused: Boolean = false

    init {
        scope.launch {
            val chapters = store.restore()
            addAllToQueue(chapters)
        }
    }

    /**
     * Starts the downloader. It doesn't do anything if it's already running or there isn't anything
     * to download.
     *
     * @return true if the downloader is started, false otherwise.
     */
    fun start(): Boolean {
        synchronized(queueLock) {
            if (isRunning || queueState.value.isEmpty()) {
                return false
            }

            removeFromQueueIf { it.chapterItem.isUnavailable }
            val pending = queueState.value.filter { it.status != Download.State.DOWNLOADED }
            pending.forEach {
                if (it.status != Download.State.QUEUE) it.status = Download.State.QUEUE
            }

            isPaused = false

            launchDownloaderJob()
            publishRunning()

            return pending.isNotEmpty()
        }
    }

    /** Stops the downloader. */
    fun stop(reason: String? = null) {
        val notify = synchronized(queueLock) { stopInternal(reason) }
        notify()
    }

    /**
     * Pauses the downloader and stops DownloadJob. Both run in one hold of [queueLock], so a start
     * on another thread lands before the pause or after the stop, never in between.
     */
    fun pause() {
        val notify =
            synchronized(queueLock) {
                pauseInternal()
                stopInternal(null)
            }
        notify()
    }

    /**
     * Cancels the downloader job and puts running downloads back in the queue. Hold [queueLock].
     */
    private fun pauseInternal() {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach { it.status = Download.State.QUEUE }
        isPaused = true
    }

    /**
     * Hold [queueLock]. Returns the notification to post once the lock is released.
     *
     * DownloadJob stops under the lock. A [queueChapters] waiting on the lock starts DownloadJob
     * after it gets the lock, and WorkManager runs cancels and enqueues in call order, so this
     * cancel never hits the new job.
     */
    private fun stopInternal(reason: String?): () -> Unit {
        cancelDownloaderJob()
        queueState.value
            .filter { it.status == Download.State.DOWNLOADING }
            .forEach { it.status = Download.State.ERROR }

        if (reason != null) {
            return { notifier.onWarning(reason) }
        }

        val paused = isPaused && queueState.value.isNotEmpty()
        isPaused = false

        DownloadJob.stop(context)

        return if (paused) notifier::onPaused else notifier::onComplete
    }

    /** Removes everything from the queue. */
    fun clearQueue() {
        synchronized(queueLock) {
            cancelDownloaderJob()
            clearQueueState()
            notifier.dismissProgress()
        }
    }

    /**
     * Prepares to start downloader job for downloading. Runs under [queueLock], so [isRunning]
     * never reads the job between its launch and start, where a lazy job is not active yet.
     */
    private fun launchDownloaderJob() {
        synchronized(queueLock) {
            if (isRunning) return

            // Store the job before it runs. A download that ends at once calls stop(), which
            // cancels the job through downloaderJob; stored after launch returned, the job could
            // miss that cancel and keep isRunning true with nothing downloading.
            val job = createDownloaderJob()
            downloaderJob = job
            job.invokeOnCompletion { publishRunning() }
            job.start()
        }
    }

    private fun createDownloaderJob(): Job =
        scope.launch(start = CoroutineStart.LAZY) {
            val activeDownloadsFlow =
                queueState
                    .transformLatest { queue ->
                        while (true) {
                            val activeDownloads =
                                queue
                                    .asSequence()
                                    .apply { removeFromQueueIf { it.chapterItem.isUnavailable } }
                                    .filter {
                                        it.status.value <= Download.State.DOWNLOADING.value &&
                                            !it.chapterItem.isUnavailable
                                    } // Ignore completed downloads, leave them in the queue
                                    .groupBy { it.source }
                                    .toList()
                                    .map { (_, downloads) -> downloads.take(2) }
                                    .flatten()
                            emit(activeDownloads)

                            if (activeDownloads.isEmpty()) break
                            // Suspend until a download enters the ERROR state
                            val activeDownloadsErroredFlow =
                                combine(activeDownloads.map(Download::statusFlow)) { states ->
                                        states.contains(Download.State.ERROR)
                                    }
                                    .filter { it }
                            activeDownloadsErroredFlow.first()
                        }
                    }
                    .distinctUntilChanged()

            // Use supervisorScope to cancel child jobs when the downloader job is cancelled
            supervisorScope {
                val downloadJobs = mutableMapOf<Download, Job>()

                activeDownloadsFlow.collectLatest { activeDownloads ->
                    val downloadJobsToStop = downloadJobs.filter { it.key !in activeDownloads }
                    downloadJobsToStop.forEach { (download, job) ->
                        job.cancel()
                        downloadJobs.remove(download)
                    }

                    val downloadsToStart = activeDownloads.filter { it !in downloadJobs }
                    downloadsToStart.forEach { download ->
                        downloadJobs[download] = launchDownloadJob(download)
                    }
                }
            }
        }

    private fun CoroutineScope.launchDownloadJob(download: Download) = launch {
        try {
            downloadChapter(download)

            // Remove successful download from queue
            if (download.status == Download.State.DOWNLOADED) {
                removeFromQueue(download)
            }
            synchronized(queueLock) {
                if (areAllDownloadsFinished()) {
                    stop()
                }
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            // A cancelled download can still fail here. It must not stop the downloader, which can
            // already run again for the other downloads.
            ensureActive()
            TimberKt.e(e)
            notifier.onError(e.message)
            stop()
        }
    }

    /**
     * Destroys the downloader job. Hold [queueLock], so a start() on another thread cannot store a
     * new job between the cancel and the reset and have it dropped while it runs.
     */
    private fun cancelDownloaderJob() {
        downloaderJob?.cancel()
        downloaderJob = null
        publishRunning()
    }

    /**
     * Copies the job state to [isRunningFlow]. Every change to [downloaderJob] is followed by a
     * call here, and the calls run one at a time under [queueLock], so the last one to run reads
     * the final state. Reading outside the lock would let a stale value land last.
     */
    private fun publishRunning() {
        synchronized(queueLock) { _isRunningFlow.value = downloaderJob?.isActive ?: false }
    }

    /**
     * Creates a download object for every chapter and adds them to the downloads queue.
     *
     * @param manga the manga of the chapters to download.
     * @param chapters the list of chapters to download.
     * @param autoStart whether to start the downloader after enqueing the chapters.
     */
    fun queueChapters(manga: Manga, chapters: List<Chapter>, autoStart: Boolean) {
        if (libraryRepairGate.refuseStart()) return
        if (chapters.isEmpty()) return

        val chapterDirFiles = provider.findMangaDir(manga)?.listFiles()?.asList() ?: emptyList()

        val chaptersToQueue =
            chapters
                .asSequence()
                // Filter out those already downloaded.
                .filter { provider.chapterDirDoesNotExist(it, chapterDirFiles) }
                // filter out unavailbe chapters
                .filter { !it.isUnavailable }
                // filter out scanlators that aren't supported if they are official source
                .filter {
                    when (it.scanlator) {
                        null -> true
                        else -> !MdConstants.UnsupportedOfficialGroupList.contains(it.scanlator!!)
                    }
                }
                .map { it.toSimpleChapter()!!.toChapterItem() }
                .sortedWith(ChapterItemSort().sortComparator(manga, true))
                .map { it.chapter }

                // Add chapters to queue from the start.
                // Filter out those already enqueued and create a download for each one.
                .mapNotNull { chapter ->
                    if (queueState.value.none { it.chapterItem.id == chapter.id }) {
                        val source = chapter.getHttpSource(sourceManager)
                        Download(source, manga.toSimpleManga(), chapter)
                    } else {
                        null
                    }
                }
                .toList()

        if (chaptersToQueue.isNotEmpty()) {
            // Errored downloads stay in the queue after the downloader stops, so a queue with
            // entries can still have nothing left to download. A running downloader picks up new
            // chapters itself; starting the job again would replace its worker with one that exits
            // at once.
            val canStart: Boolean
            synchronized(queueLock) {
                canStart = !isRunning && areAllDownloadsFinished()
                addAllToQueue(chaptersToQueue)
            }

            // Start downloader if needed

            // Start downloader if needed
            if (autoStart && canStart) {
                DownloadJob.start(context)
            } else if (!isRunning && !LibraryUpdateJob.isRunning(context)) {
                notifier.onPaused()
            }
        }
    }

    /**
     * Downloads a chapter.
     *
     * @param download the chapter to be downloaded.
     */
    private suspend fun downloadChapter(download: Download) {
        val dbManga = mangaRepository.getMangaById(download.mangaItem.id) ?: return
        val dbChapter = chapterRepository.getChapterById(download.chapterItem.id) ?: return

        val mangaDir = provider.getMangaDir(dbManga)

        val availSpace = DiskUtil.getAvailableStorageSpace(mangaDir)
        if (availSpace != -1L && availSpace < MIN_DISK_SPACE) {
            val errorMessage = context.getString(R.string.couldnt_download_low_space)
            download.errorMessage = errorMessage
            download.status = Download.State.ERROR
            notifier.onError(errorMessage, download.chapterItem.name, download.mangaItem.title)
            return
        }

        val chapterDirname = provider.getChapterDirName(dbChapter)
        val tmpDir = mangaDir.createDirectory(chapterDirname + TMP_DIR_SUFFIX)
        // Deleting a manga cancels its downloads and removes their folder. A missing folder is not
        // an error then.
        currentCoroutineContext().ensureActive()
        if (tmpDir == null) {
            val errorMessage = context.getString(R.string.download_notifier_cannot_create_folder)
            download.errorMessage = errorMessage
            download.status = Download.State.ERROR
            notifier.onError(errorMessage, download.chapterItem.name, download.mangaItem.title)
            return
        }

        val pagesToDownload = if (download.source is MangaDex) 6 else 3

        try {
            // If the page list already exists, start from the file
            val pageList =
                download.pages
                    ?: run {
                        // Otherwise, pull page list from network and add them to download object
                        val pages = download.source.getPageList(dbChapter)

                        if (pages.isEmpty()) {
                            throw Exception(context.getString(R.string.no_pages_found))
                        }
                        val reIndexedPages = reIndexPages(pages)
                        download.pages = reIndexedPages
                        reIndexedPages
                    }

            // Delete all temporary (unfinished) files
            tmpDir
                .listFiles()
                ?.filter { it.name.orEmpty().endsWith(TMP_FILE_SUFFIX) }
                ?.forEach { it.delete() }

            download.status = Download.State.DOWNLOADING

            // Start downloading images, consider we can have downloaded images already
            // Concurrently do 2 pages at a time
            pageList
                .asFlow()
                .flatMapMerge(concurrency = pagesToDownload) { page ->
                    flow {
                            withIOContext { getOrDownloadImage(page, download, tmpDir) }
                            emit(page)
                        }
                        .flowOn(Dispatchers.IO)
                }
                .collect {
                    // Do when page is downloaded.
                    notifier.onProgressChange(download)
                }

            // Do after download completes

            if (!isDownloadSuccessful(download, tmpDir)) {
                download.status = Download.State.ERROR
                return
            }

            // Only rename the directory if it's downloaded
            if (preferences.saveChaptersAsCBZ().get()) {
                archiveChapter(context, mangaDir, chapterDirname, tmpDir)
            } else {
                tmpDir.renameTo(chapterDirname)
                DiskUtil.createNoMediaFile(tmpDir, context)
            }
            cache.addChapter(chapterDirname, dbManga)
            download.status = Download.State.DOWNLOADED
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            // Blocking work such as the zip keeps going after the download is cancelled, and fails
            // when the chapter was deleted meanwhile. ensureActive() then throws
            // CancellationException, so a cancelled download reports no error.
            currentCoroutineContext().ensureActive()
            // If the page list threw, it will resume here
            TimberKt.e(error)
            download.errorMessage = error.message
            download.status = Download.State.ERROR
            notifier.onError(error.message, download.chapterItem.name, download.mangaItem.title)
        }
    }

    /**
     * Gets the image from the filesystem if it exists or downloads it otherwise.
     *
     * @param page the page to download.
     * @param download the download of the page.
     * @param tmpDir the temporary directory of the download.
     */
    private suspend fun getOrDownloadImage(page: Page, download: Download, tmpDir: UniFile) {
        // If the image URL is empty, do nothing
        if (page.imageUrl == null) {
            return
        }

        val digitCount = (download.pages?.size ?: 0).toString().length.coerceAtLeast(3)
        val filename = "%0${digitCount}d".format(Locale.ENGLISH, page.number)
        val tmpFile = tmpDir.findFile("$filename$TMP_FILE_SUFFIX")

        // Delete temp file if it exists
        tmpFile?.delete()

        // Try to find the image file, or the parts that the image was split into
        val files = tmpDir.listFiles().orEmpty()
        val imageFile = files.firstOrNull { it.name.orEmpty().startsWith("$filename.") }
        val parts = files.filter { it.name.orEmpty().startsWith("${filename}__") }
        // The split deletes the image when all parts are saved. An image that is still there means
        // that the split did not finish, so the parts are not complete.
        if (imageFile != null) parts.forEach { it.delete() }

        try {
            // If the image is already downloaded, do nothing. Otherwise download from network
            val file =
                imageFile
                    ?: parts.firstOrNull()
                    ?: copyImageFromCache(context, chapterCache, page.imageUrl!!, tmpDir, filename)
                    ?: downloadImage(page, download.source, tmpDir, filename)

            // When the page is ready, set page path, progress (just in case) and status
            splitTallImageIfNeeded(file, tmpDir, filename)

            page.uri = file.uri
            page.progress = 100
            page.status = Page.State.READY
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            // Mark this page as error and allow to download the remaining
            page.progress = 0
            page.status = Page.State.ERROR
            notifier.onError(e.message, download.chapterItem.name, download.mangaItem.title)
        }
    }

    /**
     * Downloads the image from network to a file in tmpDir.
     *
     * @param page the page to download.
     * @param source the source of the page.
     * @param tmpDir the temporary directory of the download.
     * @param filename the filename of the image.
     */
    private suspend fun downloadImage(
        page: Page,
        source: HttpSource,
        tmpDir: UniFile,
        filename: String,
    ): UniFile {
        page.status = Page.State.DOWNLOAD_IMAGE
        page.progress = 0
        return flow {
            val response = source.getImage(page)
            emit(saveImage(context, response, tmpDir, filename))
        }
        // Retry 3 times, waiting 2, 4 and 8 seconds between attempts.
        .retryWhen { _, attempt ->
                if (attempt < 3) {
                    delay((2L shl attempt.toInt()) * 1000)
                    true
                } else {
                    false
                }
            }
            .first()
    }

    private fun splitTallImageIfNeeded(imageFile: UniFile, tmpDir: UniFile, filename: String) {
        if (!readerPreferences.splitTallImagesDownload().get()) return

        try {
            // Check if the original page was previously split before then skip.
            if (imageFile.name.orEmpty().startsWith("${filename}__")) return

            ImageUtil.splitTallImage(tmpDir, imageFile, filename)
        } catch (e: Exception) {
            TimberKt.e(e) { "Failed to split downloaded image" }
        }
    }

    /**
     * Checks if the download was successful.
     *
     * @param download the download to check.
     * @param tmpDir the directory where the download is currently stored.
     */
    private fun isDownloadSuccessful(download: Download, tmpDir: UniFile): Boolean {
        // Page list hasn't been initialized or all pages have not been downloaded
        if (download.pages?.size == null || download.pages!!.size != download.downloadedImages) {
            return false
        }

        val downloadPageCount = download.pages?.size

        // Ensure that the chapter folder has all the pages
        val downloadedImagesCount =
            tmpDir.listFiles().orEmpty().count {
                val fileName = it.name.orEmpty()
                when {
                    fileName in listOf(NOMEDIA_FILE) -> false
                    fileName.endsWith(TMP_FILE_SUFFIX) -> false
                    // Only count the first split page and not the others
                    fileName.contains("__") && !fileName.endsWith("__001.jpg") -> false
                    else -> true
                }
            }
        return downloadedImagesCount == downloadPageCount
    }

    /** Returns true if all the queued downloads are in DOWNLOADED or ERROR state. */
    private fun areAllDownloadsFinished(): Boolean {
        return queueState.value.none { it.status.value <= Download.State.DOWNLOADING.value }
    }

    private fun addAllToQueue(downloads: List<Download>) {
        downloads.forEach { download -> download.status = Download.State.QUEUE }
        store.addAll(downloads)
        _queueState.update { it + downloads }
    }

    private fun Download.resetStatus() {
        if (status == Download.State.DOWNLOADING || status == Download.State.QUEUE) {
            status = Download.State.NOT_DOWNLOADED
        }
    }

    private fun removeFromQueue(download: Download) {
        store.remove(download)
        download.resetStatus()
        _queueState.update { it - download }
    }

    private inline fun removeFromQueueIf(predicate: (Download) -> Boolean) {
        val previousQueue = _queueState.getAndUpdate { it.filterNot(predicate) }
        val removedDownloads = previousQueue.filter(predicate)
        store.removeAll(removedDownloads)
        removedDownloads.forEach { it.resetStatus() }
    }

    /**
     * Removes [chapters] from the queue. If any of them is queued, a running downloader is paused
     * and started again. The downloader is stopped when the queue is left empty.
     */
    fun removeFromQueueAndRestart(chapters: List<Chapter>) {
        if (chapters.isEmpty()) return
        val chapterIds = chapters.mapTo(HashSet(chapters.size)) { it.id }
        removeFromQueueAndRestartIf { it.chapterItem.id in chapterIds }
    }

    /**
     * Removes every download of [manga] from the queue. If it has any, a running downloader is
     * paused and started again. The downloader is stopped when the queue is left empty.
     */
    fun removeFromQueueAndRestart(manga: Manga) {
        removeFromQueueAndRestartIf { it.mangaItem.id == manga.id }
    }

    // Cancelled download jobs never reach the stop check in launchDownloadJob, so a downloader
    // left with nothing to download has to be stopped here. A paused one too, or its Paused
    // notification stays up with nothing left to resume.
    private inline fun removeFromQueueAndRestartIf(predicate: (Download) -> Boolean) {
        synchronized(queueLock) {
            // Nothing to remove, so the running downloads are left uninterrupted
            if (queueState.value.none(predicate)) return

            val wasRunning = isRunning
            if (wasRunning) {
                pauseInternal()
            }

            removeFromQueueIf(predicate)

            if (queueState.value.isEmpty()) {
                stop()
            } else if (wasRunning) {
                start()
            }
        }
    }

    private fun clearQueueState() {
        val oldQueue = _queueState.getAndUpdate { emptyList() }
        oldQueue.forEach { download -> download.resetStatus() }
        store.clear()
    }

    /**
     * Replaces the queue with the list [reorder] builds from the current queue, or leaves it alone
     * when [reorder] returns null. [reorder] runs under [queueLock], so changes made under the lock
     * while the reorder waits for it, such as chapters [queueChapters] adds, are in the queue it
     * gets. Keep it short and non-blocking.
     *
     * A download can still finish while [reorder] runs, since the download sets its state outside
     * the lock. It is left out, because adding it back would set it to QUEUE and download it again.
     */
    fun updateQueue(reorder: (List<Download>) -> List<Download>?) {
        synchronized(queueLock) {
            val downloads =
                reorder(queueState.value)?.filter { it.status != Download.State.DOWNLOADED }
                    ?: return
            val wasRunning = isRunning

            if (downloads.isEmpty()) {
                clearQueue()
                stop()
                return
            }

            pauseInternal()
            clearQueueState()
            addAllToQueue(downloads)

            if (wasRunning) {
                start()
            }
        }
    }

    companion object {
        const val MIN_DISK_SPACE = 200L * 1024 * 1024

        /**
         * Copies the source's pages with our own indexing, since the source's index can't be
         * trusted. [Page.mangaDexChapterId] has to carry over because ImageHandler asks the at-home
         * API for that chapter's server.
         */
        internal fun reIndexPages(pages: List<Page>): List<Page> = pages.mapIndexed { index, page ->
            Page(index, page.url, page.imageUrl, page.mangaDexChapterId, page.uri)
        }

        /**
         * Copies the image from cache to file in tmpDir.
         *
         * @param chapterCache the chapter cache of the reader.
         * @param imageUrl the url of the image.
         * @param tmpDir the temporary directory of the download.
         * @param filename the filename of the image.
         * @return the copied file, or null when the image is not in the cache or the cached file is
         *   not an image.
         */
        internal fun copyImageFromCache(
            context: Context,
            chapterCache: ChapterCache,
            imageUrl: String,
            tmpDir: UniFile,
            filename: String,
        ): UniFile? {
            if (!chapterCache.isImageInCache(imageUrl)) return null
            val cacheFile = chapterCache.getImageFile(imageUrl)
            // A cached file that is not an image would stay a .tmp file and fail the download on
            // every retry, so remove it and let the caller download the page instead.
            val extension = findImageExtension { cacheFile.inputStream() }
            if (extension == null) {
                chapterCache.removeFileFromCache(cacheFile.name)
                return null
            }
            val tmpFile =
                tmpDir.createFile("$filename$TMP_FILE_SUFFIX")
                    ?: throw Exception(
                        context.getString(R.string.download_notifier_cannot_create_file),
                    )
            cacheFile.inputStream().use { input ->
                tmpFile.openOutputStream().use { output -> input.copyTo(output) }
            }
            if (!tmpFile.renameTo("$filename.$extension")) {
                tmpFile.delete()
                throw Exception(context.getString(R.string.download_notifier_cannot_create_file))
            }
            cacheFile.delete()
            return tmpFile
        }

        /**
         * Archives the chapter pages in tmpDir as a CBZ in mangaDir, then deletes tmpDir.
         *
         * @param mangaDir the directory of the manga.
         * @param dirname the name of the chapter directory.
         * @param tmpDir the temporary directory of the download.
         */
        internal fun archiveChapter(
            context: Context,
            mangaDir: UniFile,
            dirname: String,
            tmpDir: UniFile,
        ) {
            val zipName = "$dirname.cbz$TMP_DIR_SUFFIX"
            // Delete a partial cbz left by an earlier try that was killed mid-zip. createFile would
            // return it, and on SAF openOutputStream() opens in "w" mode, which does not always
            // truncate, so a longer leftover would leave its tail in the new cbz.
            mangaDir.findFile(zipName)?.takeIf { it.isFile }?.delete()
            val zip =
                mangaDir.createFile(zipName)
                    ?: throw Exception(
                        context.getString(R.string.download_notifier_cannot_create_file),
                    )
            // On failure, remove the partial cbz and keep the pages in tmpDir for the next try.
            try {
                ZipOutputStream(BufferedOutputStream(zip.openOutputStream())).use { zipOut ->
                    zipOut.setMethod(ZipEntry.STORED)

                    tmpDir.listFiles()?.forEach { img ->
                        img.openInputStream().use { input ->
                            val data = input.readBytes()
                            val size = img.length()
                            val entry =
                                ZipEntry(img.name).apply {
                                    val crc = CRC32().apply { update(data) }
                                    setCrc(crc.value)

                                    compressedSize = size
                                    setSize(size)
                                }
                            zipOut.putNextEntry(entry)
                            zipOut.write(data)
                        }
                    }
                }
                if (!zip.renameTo("$dirname.cbz")) {
                    throw Exception(
                        context.getString(R.string.download_notifier_cannot_create_file),
                    )
                }
            } catch (e: Exception) {
                zip.delete()
                throw e
            }
            tmpDir.delete()
        }

        /**
         * Saves the image in the network response to a file in tmpDir.
         *
         * @param response the network response of the image.
         * @param tmpDir the temporary directory of the download.
         * @param filename the filename of the image.
         * @return the saved file, named with the image's extension.
         */
        internal fun saveImage(
            context: Context,
            response: Response,
            tmpDir: UniFile,
            filename: String,
        ): UniFile = response.use {
            if (!response.isSuccessful) {
                throw Exception(httpErrorMessage(response.code, response.request.url.host))
            }
            val file =
                tmpDir.createFile("$filename$TMP_FILE_SUFFIX")
                    ?: throw Exception(
                        context.getString(R.string.download_notifier_cannot_create_file),
                    )
            try {
                response.body.source().saveTo(file.openOutputStream())
                // Read the type from the bytes. Servers send WebP as image/jpeg, and send error
                // pages with status 200 and an image content type.
                val extension =
                    findImageExtension { file.openInputStream() }
                        ?: throw Exception(
                            context.getString(R.string.download_notifier_page_not_image),
                        )
                if (!file.renameTo("$filename.$extension")) {
                    throw Exception(
                        context.getString(R.string.download_notifier_cannot_create_file),
                    )
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            file
        }

        /**
         * The extension of the image in the stream, read from its bytes: the bundled decoder's
         * formats, then the platform's (BMP). Null when the reader can't decode the stream.
         */
        private fun findImageExtension(openStream: () -> InputStream): String? =
            ImageUtil.findImageType(openStream)?.extension
                ?: ImageUtil.findPlatformImageMime(openStream)?.let {
                    ImageUtil.getExtensionFromMimeType(it)
                }
    }
}
