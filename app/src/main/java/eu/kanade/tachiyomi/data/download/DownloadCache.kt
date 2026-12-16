package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.util.lang.isUUID
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.nekomanga.constants.Constants.TMP_DIR_SUFFIX
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.storage.StorageManager
import org.nekomanga.logging.TimberKt
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Cache where we dump the downloads directory from the filesystem. This class is needed because
 * directory checking is expensive and it slows down the app.
 */
class DownloadCache(
    private val provider: DownloadProvider,
    private val sourceManager: SourceManager,
    private val storageManager: StorageManager = Injekt.get(),
) {

    private val renewInterval = TimeUnit.HOURS.toMillis(1)
    private var lastRenew = 0L

    // Optimization: Use ConcurrentHashMap for thread safety between UI reads and IO writes
    private val mangaFiles: ConcurrentHashMap<Long, MangaFiles> = ConcurrentHashMap()

    // Optimization: Data class is lighter than Pair<MutableSet, MutableSet>
    private data class MangaFiles(
        val files: MutableSet<String>,
        val mangadexIds: MutableSet<String>,
    )

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var renewJob: Job? = null
    val isReindexing = AtomicBoolean(false)

    /**
     * Set when [forceRenewCache] is called during a renew or a reindex. That scan can have read the
     * manga rows before the change that asked for the renew, so the cache renews again after it.
     */
    private var renewPending = false

    private val _changes: MutableSharedFlow<Unit> =
        MutableSharedFlow(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    init {
        storageManager.baseDirChanges.onEach { forceRenewCache() }.launchIn(scope)
        renew()
    }

    fun isChapterDownloaded(chapter: Chapter, manga: Manga, skipCache: Boolean): Boolean {
        if (skipCache) {
            return provider.findChapterDir(chapter, manga) != null
        }

        checkRenew()

        val cache = mangaFiles[manga.id] ?: return false
        val fileNames = cache.files
        val mangadexIds = cache.mangadexIds

        // Fast path: Check UUIDs/Mangadex IDs from memory
        if (!chapter.isMergedChapter()) {
            if (
                chapter.mangadex_chapter_id.isNotEmpty() &&
                    chapter.mangadex_chapter_id in mangadexIds
            ) {
                return true
            }
            if (chapter.old_mangadex_id != null && chapter.old_mangadex_id in mangadexIds) {
                return true
            }
        }

        // Slow path: Check directory names (requires provider generation)
        val validChapterDirNames = provider.getValidChapterDirNames(chapter)
        return validChapterDirNames.any { it in fileNames }
    }

    @Synchronized
    fun updateManga(manga: Manga) {
        val id = manga.id ?: return
        val mangaDir = provider.findMangaDir(manga)

        if (mangaDir == null) {
            mangaFiles.remove(id)
            return
        }

        mangaFiles[id] = readMangaFiles(mangaDir)
        _changes.tryEmit(Unit)
    }

    /**
     * Reads the downloaded chapters in a manga folder. A name ending in [TMP_DIR_SUFFIX] belongs to
     * a download that has not finished (its page folder or the cbz being written) and is skipped.
     */
    private fun readMangaFiles(mangaDir: UniFile): MangaFiles {
        val fileNames =
            mangaDir.listFiles().orEmpty().mapNotNullTo(mutableSetOf()) { file ->
                file.name?.takeUnless { it.endsWith(TMP_DIR_SUFFIX) }?.substringBeforeLast(".cbz")
            }

        val mangadexIds =
            fileNames.mapNotNullTo(mutableSetOf()) {
                it.takeLast(36).takeIf { uuid -> uuid.isUUID() }
            }

        return MangaFiles(fileNames, mangadexIds)
    }

    fun getDownloadCount(manga: Manga): Int {
        checkRenew()
        val cache = mangaFiles[manga.id] ?: return 0
        return cache.files.count { !it.endsWith(TMP_DIR_SUFFIX) }
    }

    fun getDownloadCounts(mangaIds: List<Long>): Map<Long, Int> {
        checkRenew()
        return mangaIds.associateWith { mangaId ->
            mangaFiles[mangaId]?.files?.count { !it.endsWith(TMP_DIR_SUFFIX) } ?: 0
        }
    }

    fun getAllDownloadFiles(manga: Manga): List<UniFile> {
        val mangaDir = provider.findMangaDir(manga) ?: return emptyList()
        return mangaDir
            .listFiles { _, filename -> !filename.endsWith(TMP_DIR_SUFFIX) }
            .orEmpty()
            .toList()
    }

    @Synchronized
    private fun checkRenew() {
        if (isReindexing.get()) return
        // After a reindex or a cancelled renew, a pending forced renew starts at the first lookup
        if (renewPending || lastRenew + renewInterval < System.currentTimeMillis()) {
            renew()
        }
    }

    /**
     * Renews the cache. When a renew runs, the cache renews again after it.
     *
     * When a reindex runs, or the running renew is cancelled, the cache renews at the next lookup.
     * Until that lookup, the cache keeps its old data.
     */
    @Synchronized
    fun forceRenewCache() {
        renewPending = true
        renew()
    }

    suspend fun cancelRenewJob() {
        val currentJob = synchronized(this) { renewJob }
        withContext(NonCancellable) { currentJob?.cancelAndJoin() }
    }

    /** Renews the downloads cache. */
    @Synchronized
    private fun renew() {
        if (isReindexing.get() || renewJob?.isActive == true) return

        renewPending = false
        val job = scope.launch {
            try {
                renewCache()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TimberKt.e(e) { "Failed to renew cache" }
            }
        }
        renewJob = job
        // Start the forced renew that came while this renew ran. After a cancel, the next lookup
        // starts it.
        job.invokeOnCompletion { cause -> if (cause !is CancellationException) renewIfPending() }
    }

    @Synchronized
    private fun renewIfPending() {
        if (renewPending) renew()
    }

    suspend fun renewCache(
        onProgress: ((progress: Int, total: Int, currentTitle: String?) -> Unit)? = null,
    ) {
        TimberKt.d { "Renewing cache" }

        // Map Source ID to the directory on disk
        val sourceDir =
            storageManager.getDownloadsDirectory()?.listFiles()?.find {
                it.name == provider.getSourceDirName()
            }
        if (sourceDir == null) {
            onProgress?.invoke(0, 0, null)
            return
        }

        val mangaRepository: MangaRepository = Injekt.get()
        // Optimization: Fetch once
        val allManga = mangaRepository.getMangaList()

        // 3. Create lookup map for O(1) access. Manga with the same title share one folder, so
        // every one of them gets the folder's files.
        val mangaLookup = allManga.groupBy {
            DiskUtil.buildValidFilename(it.displayTitle()).lowercase(Locale.getDefault())
        }

        // 4. Iterate over the folders on disk
        val mangaDirs = sourceDir.listFiles().orEmpty().filter { it.isDirectory }
        val total = mangaDirs.size
        onProgress?.invoke(0, total, null)

        val newMangaFiles = ConcurrentHashMap<Long, MangaFiles>()
        val progressCounter = AtomicInteger(0)
        val scanDispatcher = Dispatchers.IO.limitedParallelism(8)

        coroutineScope {
            mangaDirs
                .map { mangaDir ->
                    async(scanDispatcher) {
                        val dirName = mangaDir.name
                        var title: String? = null
                        try {
                            if (dirName == null) return@async
                            title = dirName
                            val mangaList =
                                mangaLookup[dirName.lowercase(Locale.getDefault())] ?: return@async
                            title = mangaList.first().displayTitle()

                            val dirFiles = readMangaFiles(mangaDir)
                            mangaList.forEach { manga ->
                                val id = manga.id ?: return@forEach
                                newMangaFiles[id] =
                                    MangaFiles(
                                        dirFiles.files.toMutableSet(),
                                        dirFiles.mangadexIds.toMutableSet(),
                                    )
                            }
                        } finally {
                            val current = progressCounter.incrementAndGet()
                            onProgress?.invoke(current, total, title)
                        }
                    }
                }
                .awaitAll()
        }
        mangaFiles.clear()
        mangaFiles.putAll(newMangaFiles)

        lastRenew = System.currentTimeMillis()
        _changes.tryEmit(Unit)
    }

    @Synchronized
    fun addChapter(chapterDirName: String, manga: Manga) {
        val id = manga.id ?: return
        val cleanName = chapterDirName.substringBeforeLast(".cbz")
        val mangadexId = cleanName.substringAfterLast("- ")

        // Utilize computeIfAbsent for atomic initialization if needed,
        // though we are in a Synchronized block so standard get/put is fine.
        val entry = mangaFiles.getOrPut(id) { MangaFiles(mutableSetOf(), mutableSetOf()) }
        entry.files.add(cleanName)
        if (!MergeType.containsMergeSourceName(chapterDirName)) {
            entry.mangadexIds.add(mangadexId)
        }
    }

    @Synchronized
    fun removeChapters(chapters: List<Chapter>, manga: Manga) {
        val id = manga.id ?: return
        val cache = mangaFiles[id] ?: return

        for (chapter in chapters) {
            if (!chapter.isMergedChapter()) {
                cache.mangadexIds.remove(chapter.mangadex_chapter_id)
            }

            val validNames = provider.getValidChapterDirNames(chapter)
            validNames.forEach { cache.files.remove(it) }
        }
    }

    @Synchronized
    fun removeFolders(folders: List<String>, manga: Manga) {
        val id = manga.id ?: return
        val cache = mangaFiles[id] ?: return

        for (folder in folders) {
            cache.files.remove(folder)
            if (!MergeType.containsMergeSourceName(folder)) {
                val mangadexId = folder.substringAfterLast("- ")
                cache.mangadexIds.remove(mangadexId)
            }
        }
    }

    @Synchronized
    fun removeManga(manga: Manga) {
        manga.id?.let { mangaFiles.remove(it) }
    }
}
