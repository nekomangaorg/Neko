package eu.kanade.tachiyomi.data.library

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.github.michaelbull.result.getOrElse
import com.github.michaelbull.result.getOrThrow
import com.github.michaelbull.result.onErr
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.LibraryManga
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.download.DownloadJob
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.jobs.library.LibraryRepairGate
import eu.kanade.tachiyomi.source.MangaDetailChapterInformation
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import eu.kanade.tachiyomi.source.online.fetchMergedChapters
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import eu.kanade.tachiyomi.util.chapter.getChapterNum
import eu.kanade.tachiyomi.util.chapter.mergeSorted
import eu.kanade.tachiyomi.util.chapter.syncChaptersWithSource
import eu.kanade.tachiyomi.util.lang.toDisplayMessage
import eu.kanade.tachiyomi.util.manga.shouldDownloadNewChapters
import eu.kanade.tachiyomi.util.manga.toDisplayManga
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import eu.kanade.tachiyomi.util.system.jobIsRunning
import eu.kanade.tachiyomi.util.system.saveTimeTaken
import eu.kanade.tachiyomi.util.system.tryToSetForeground
import eu.kanade.tachiyomi.util.system.withIOContext
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.Date
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ArtworkRepository
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.MergeMangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.library.LibraryPreferences.Companion.DEVICE_CHARGING
import org.nekomanga.domain.library.LibraryPreferences.Companion.DEVICE_NETWORK_NOT_METERED
import org.nekomanga.domain.library.ScanlatorFilterOption
import org.nekomanga.domain.network.message
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.usecases.library.ShouldUpdateMangaUseCase
import org.nekomanga.usecases.manga.MangaUseCases
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

class LibraryUpdateJob(private val context: Context, workerParameters: WorkerParameters) :
    CoroutineWorker(context, workerParameters) {

    private val appDatabase by injectLazy<AppDatabase>()

    private val artworkRepository by injectLazy<ArtworkRepository>()

    private val categoryRepository by injectLazy<CategoryRepository>()

    private val chapterRepository by injectLazy<ChapterRepository>()

    private val mangaRepository by injectLazy<MangaRepository>()

    private val mergeMangaRepository by injectLazy<MergeMangaRepository>()

    private val trackRepository by injectLazy<TrackRepository>()

    private val coverCache by injectLazy<CoverCache>()
    private val sourceManager by injectLazy<SourceManager>()
    private val preferences by injectLazy<PreferencesHelper>()

    private val mangaDexPreferences by injectLazy<MangaDexPreferences>()
    private val libraryPreferences by injectLazy<LibraryPreferences>()
    private val downloadManager by injectLazy<DownloadManager>()
    private val trackManager by injectLazy<TrackManager>()
    private val mangaDexLoginHelper by injectLazy<MangaDexLoginHelper>()
    private val statusHandler by injectLazy<StatusHandler>()

    private val mangaUseCases by injectLazy<MangaUseCases>()
    private val shouldUpdateMangaUseCase by injectLazy<ShouldUpdateMangaUseCase>()

    private var extraDeferredJobs = Collections.synchronizedList(mutableListOf<Deferred<Any>>())
    private val extraScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val emitScope = MainScope()

    private val mangaToUpdate = java.util.concurrent.CopyOnWriteArrayList<LibraryManga>()
    // List containing new updates
    private val newUpdates =
        Collections.synchronizedMap(mutableMapOf<LibraryManga, Array<Chapter>>())

    // List containing failed updates
    private val failedUpdates = Collections.synchronizedMap(mutableMapOf<Manga, String?>())

    // List containing skipped updates
    private val skippedUpdates = Collections.synchronizedMap(mutableMapOf<LibraryManga, String?>())

    val count = AtomicInteger(0)

    private val notificationMutex = Mutex()

    // Boolean to determine if user wants to automatically download new chapters.
    private val downloadNew: Boolean = preferences.downloadNewChapters().get()

    // Boolean to determine if DownloadManager has downloads
    private var hasDownloads = false

    // For updates delete removed chapters if not preference is set as well
    private val deleteRemoved by lazy { preferences.deleteRemovedChapters().get() != 1 }

    private val notifier = LibraryUpdateNotifier(context)

    override suspend fun doWork(): Result {
        if (Injekt.get<LibraryRepairGate>().isRunning) return Result.retry()

        libraryPreferences.lastUpdateAttemptTimestamp().set(Date().time)

        if (tags.contains(WORK_NAME_AUTO)) {
            // Find a running manual worker. If exists, try again later
            if (WorkManager.getInstance(context).jobIsRunning(WORK_NAME_MANUAL)) {
                return Result.retry()
            }
        }
        tryToSetForeground()

        instance = WeakReference(this)

        val allLibraryManga = mangaRepository.getLibraryList()
        val allTracks = trackRepository.getAllTracks()
        val tracksByMangaId = allTracks.groupBy { it.manga_id }

        val savedMangaList =
            when (inputData.getBoolean(KEY_MANGA_LIST, false)) {
                true -> {
                    val set =
                        libraryPreferences
                            .libraryUpdateIds()
                            .get()
                            .splitToSequence("||")
                            .mapNotNull { it.toLongOrNull() }
                            .toSet()
                    libraryPreferences.libraryUpdateIds().delete()
                    set
                }
                false -> null
            }

        val mangaListToFilter =
            (if (savedMangaList != null) {
                allLibraryManga.filter { it.id in savedMangaList }
            } else {
                allLibraryManga
            })

        val categoryId = inputData.getInt(KEY_CATEGORY, -1)

        val mangaList = getAndFilterMangaToUpdate(mangaListToFilter, tracksByMangaId, categoryId)

        return withIOContext {
            try {
                libraryPreferences.lastUpdateTimestamp().set(Date().time)
                updateMangaJob(mangaList)
                Result.success()
            } catch (e: Exception) {
                if (e is CancellationException) {
                    // Assume success although cancelled
                    extraScope.cancel()
                    withContext(NonCancellable) { finishUpdates(true) }
                    Result.success()
                } else {
                    TimberKt.e(e)
                    Result.failure()
                }
            } finally {
                instance = null
                sendUpdate(null)
                notifier.cancelProgressNotification()
                extraScope.cancel()
            }
        }
    }

    private fun sendUpdate(mangaId: Long?) {
        if (isStopped) {
            updateMutableFlow.tryEmit(mangaId)
        } else {
            emitScope.launch { updateMutableFlow.emit(mangaId) }
        }
    }

    fun getAndFilterMangaToUpdate(
        libraryMangaList: List<LibraryManga>,
        tracksByMangaId: Map<Long, List<Track>>,
        categoryId: Int,
    ): List<LibraryManga> {

        val categoriesToUpdate =
            libraryPreferences.whichCategoriesToUpdate().get().map(String::toInt)
        val categoriesToExclude =
            libraryPreferences.whichCategoriesToExclude().get().map(String::toInt)
        val restrictions = libraryPreferences.autoUpdateMangaRestrictions().get()

        return libraryMangaList
            .asSequence()
            .distinctBy { it.id }
            .filter { libraryManga ->
                if (categoryId != -1) {
                    // Specific category
                    libraryManga.category == categoryId
                } else {
                    // General categories
                    val included =
                        if (categoriesToUpdate.isNotEmpty()) {
                            libraryManga.category in categoriesToUpdate
                        } else {
                            true // Included by default
                        }
                    val excluded =
                        if (categoriesToExclude.isNotEmpty()) {
                            libraryManga.category in categoriesToExclude
                        } else {
                            false // Not excluded by default
                        }
                    included && !excluded
                }
            }
            .filter { libraryManga ->
                val tracks = tracksByMangaId[libraryManga.id] ?: emptyList()
                val skipReason = shouldUpdateMangaUseCase(libraryManga, restrictions, tracks)
                if (skipReason != null) {
                    skippedUpdates[libraryManga] =
                        when (skipReason) {
                            LibraryPreferences.MANGA_HAS_UNREAD ->
                                context.getString(R.string.skipped_reason_has_unread)
                            LibraryPreferences.MANGA_NOT_STARTED ->
                                context.getString(R.string.skipped_reason_not_started)
                            LibraryPreferences.MANGA_NOT_COMPLETED ->
                                context.getString(R.string.skipped_reason_completed)
                            LibraryPreferences.MANGA_TRACKING_PLAN_TO_READ ->
                                context.getString(R.string.skipped_reason_tracking_plan_to_read)
                            LibraryPreferences.MANGA_TRACKING_DROPPED ->
                                context.getString(R.string.skipped_reason_tracking_dropped)
                            LibraryPreferences.MANGA_TRACKING_ON_HOLD ->
                                context.getString(R.string.skipped_reason_tracking_on_hold)
                            LibraryPreferences.MANGA_TRACKING_COMPLETED ->
                                context.getString(R.string.skipped_reason_tracking_completed)
                            else -> null
                        }
                    false
                } else {
                    true
                }
            }
            .toList()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        return ForegroundInfo(
            Notifications.Id.Library.Progress,
            notifier.progressNotificationBuilder.build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    private suspend fun updateMangaJob(mangaToAdd: List<LibraryManga>) {
        // Initialize the variables holding the progress of the updates.
        saveTimeTaken(libraryPreferences) {
            emitScope.launch { mangaToAdd.forEach { mangaToUpdateMutableFlow.emit(it.id!!) } }

            mangaToUpdate.addAll(mangaToAdd)

            coroutineScope {
                val semaphoreAmount =
                    when (libraryPreferences.prioritizeLibraryUpdates().get()) {
                        true -> 20
                        false -> 5
                    }

                val requestSemaphore = Semaphore(semaphoreAmount)
                val downloadResults =
                    mangaToAdd
                        .map { manga ->
                            async {
                                requestSemaphore.withPermit {
                                    val shouldDownload =
                                        manga.shouldDownloadNewChapters(
                                            categoryRepository,
                                            preferences,
                                        )
                                    updateMangaChapters(manga, shouldDownload)
                                }
                            }
                        }
                        .awaitAll()

                if (!hasDownloads) {
                    hasDownloads = downloadResults.any { it }
                }

                updateReadingStatus(mangaToAdd)

                finishUpdates()
            }
        }
    }

    private suspend fun updateMangaChapters(manga: LibraryManga, shouldDownload: Boolean): Boolean =
        coroutineScope {
            return@coroutineScope runCatching {
                try {
                    var hasDownloads = false
                    ensureActive()

                    var errorFromMerged = false

                    val source = sourceManager.mangaDex

                    val holder = withIOContext {
                        val info =
                            if (libraryPreferences.skipMangaMetadataDuringUpdate().get()) {
                                MangaDetailChapterInformation(
                                    null,
                                    emptyList(),
                                    source.fetchChapterList(manga).getOrThrow {
                                        Exception(it.message())
                                    },
                                )
                            } else {
                                source.fetchMangaAndChapterDetails(manga, true).getOrThrow {
                                    Exception(it.message())
                                }
                            }

                        mangaUseCases.updateMangaAggregate(manga.id!!, manga.url, true)
                        info
                    }
                    val mergeMangaList = mergeMangaRepository.getMergeMangaList(manga.id!!)
                    val mergedList =
                        when (mergeMangaList.isNotEmpty()) {
                            true -> {
                                withIOContext {
                                    mergeMangaList.map { mergeManga ->
                                        // in the future check the merge type
                                        val source =
                                            MergeType.getSource(mergeManga.mergeType, sourceManager)
                                        source
                                            .fetchMergedChapters(mergeManga, chapterRepository)
                                            .onErr {
                                                errorFromMerged = true
                                                failedUpdates[manga] =
                                                    "Merged Chapter --${mergeManga.mergeType}-- ${it.message(context)}"
                                            }
                                            .getOrElse { emptyList() }
                                            .map { (sChapter, status) ->
                                                val sameVolume =
                                                    sChapter.vol == "" ||
                                                        manga.last_volume_number == null ||
                                                        sChapter.vol ==
                                                            manga.last_volume_number.toString()
                                                if (
                                                    manga.last_chapter_number != null &&
                                                        sChapter.chapter_number ==
                                                            manga.last_chapter_number?.toFloat() &&
                                                        sameVolume
                                                ) {
                                                    sChapter.name += " [END]"
                                                }
                                                sChapter to status
                                            }
                                    }
                                }
                            }

                            false -> emptyList()
                        }

                    val blockedGroups = mangaDexPreferences.blockedGroups().get()
                    val blockedUploaders = mangaDexPreferences.blockedUploaders().get()

                    val fetchedChapters = buildList {
                        add(holder.sChapters)
                        addAll(mergedList.map { it.map { pair -> pair.first } })
                    }
                        .mergeSorted(
                            compareBy<SChapter> { getChapterNum(it) != null }
                                .thenBy { getChapterNum(it) },
                        )
                        .filter {
                            val scanlators = ChapterUtil.getScanlators(it.scanlator)
                            scanlators.none { scanlator -> scanlator in blockedGroups } &&
                                (Constants.NO_GROUP !in scanlators ||
                                    it.uploader !in blockedUploaders)
                        }

                    // delete cover cache image if the thumbnail from network is not empty
                    // note: we preload the covers here so we can view everything offline if
                    // they
                    // change

                    holder.sManga?.let {
                        val thumbnailUrl = manga.thumbnail_url
                        manga.copyFrom(it)
                        manga.initialized = true

                        withIOContext {
                            // dont refresh covers while using cached source
                            if (
                                manga.thumbnail_url != null &&
                                    libraryPreferences.updateCovers().get()
                            ) {
                                coverCache.deleteFromCache(thumbnailUrl, manga.favorite)
                                val artwork = manga.toDisplayManga().currentArtwork
                                // load new covers in background
                                val request =
                                    ImageRequest.Builder(applicationContext)
                                        .data(artwork)
                                        .memoryCachePolicy(CachePolicy.DISABLED)
                                        .build()
                                context.imageLoader.execute(request)
                            }
                        }
                        mangaRepository.updateManga(manga)

                        if (holder.sourceArtwork.isNotEmpty()) {
                            holder.sourceArtwork
                                .map { sourceArt -> sourceArt.toArtworkImpl(manga.id!!) }
                                .let { art ->
                                    runCatching {
                                        artworkRepository.deleteArtworkByMangaId(manga.id!!)
                                        artworkRepository.insertArtworks(art)
                                    }
                                }
                        }

                        // add mdlist tracker if manga in library has it missing
                        withIOContext {
                            val tracks =
                                trackRepository.getTracksForManga(manga.id!!).toMutableList()

                            if (
                                tracks.isEmpty() ||
                                    !tracks.any { it.sync_id == trackManager.mdList.id }
                            ) {
                                val track = trackManager.mdList.createInitialTracker(manga)
                                trackRepository.insertTrack(track)
                                if (mangaDexLoginHelper.isLoggedIn()) {
                                    trackManager.mdList.bind(track)
                                }
                            }
                        }
                    }

                    if (fetchedChapters.isNotEmpty()) {
                        val newChapters =
                            syncChaptersWithSource(
                                appDatabase,
                                chapterRepository,
                                mangaRepository,
                                fetchedChapters,
                                manga,
                                errorFromMerged,
                            )

                        if (newChapters.first.isNotEmpty()) {
                            if (shouldDownload) {
                                var chaptersToDl = newChapters.first.sortedBy { it.chapter_number }

                                if (manga.filtered_scanlators != null) {
                                    //  Ignored sources, groups and uploaders
                                    val toIgnore =
                                        ChapterUtil.getScanlators(manga.filtered_scanlators)
                                            .toMutableSet()

                                    // only download scanlators not filtered out
                                    chaptersToDl = chaptersToDl.filterNot {
                                        val scanlators = ChapterUtil.getScanlators(it.scanlator)

                                        val scanlatorMatchAll =
                                            libraryPreferences
                                                .chapterScanlatorFilterOption()
                                                .get() == ScanlatorFilterOption.ALL
                                        ChapterUtil.filterByScanlator(
                                            scanlators,
                                            it.uploader ?: "",
                                            scanlatorMatchAll,
                                            toIgnore,
                                        )
                                    }
                                }

                                downloadChapters(manga, chaptersToDl)
                                hasDownloads = true
                            }
                            newUpdates[manga] =
                                newChapters.first.sortedBy { it.chapter_number }.toTypedArray()
                        }
                        if (deleteRemoved && newChapters.second.isNotEmpty()) {
                            val removedChapters =
                                newChapters.second.filter {
                                    downloadManager.isChapterDownloaded(it, manga) &&
                                        newChapters.first.none { newChapter ->
                                            newChapter.chapter_number == it.chapter_number &&
                                                it.scanlator.isNullOrBlank()
                                        }
                                }
                            if (removedChapters.isNotEmpty()) {
                                downloadManager.deleteChapters(manga, removedChapters)
                            }
                        }
                        if (newChapters.first.size + newChapters.second.size > 0) {
                            sendUpdate(manga.id)
                        }
                    }

                    coroutineScope {
                        launch {
                            if (mangaDexPreferences.readingSync().get()) {
                                val dbChapters = chapterRepository.getChaptersForManga(manga.id!!)
                                val (mergedChapters, nonMergedChapters) =
                                    dbChapters.partition { it.isMergedChapter() }
                                if (mangaDexLoginHelper.isLoggedIn()) {
                                    statusHandler
                                        .getReadChapterIds(MdUtil.getMangaUUID(manga.url))
                                        .collect { chapterIds ->
                                            val markRead =
                                                nonMergedChapters
                                                    // Optimized by replacing chained filters
                                                    // and map with mapNotNull to avoid
                                                    // intermediate list allocations.
                                                    .mapNotNull {
                                                        if (
                                                            chapterIds.contains(
                                                                it.mangadex_chapter_id,
                                                            ) && !it.read
                                                        ) {
                                                            it.read = true
                                                            it.last_page_read = 0
                                                            it.pages_left = 0
                                                            it
                                                        } else {
                                                            null
                                                        }
                                                    }
                                                    .toList()
                                            chapterRepository.updateChaptersProgress(markRead)
                                        }
                                }
                                if (mergedChapters.isNotEmpty()) {

                                    // with .mapNotNull {}
                                    val readChapters =
                                        mergedList.flatten().mapNotNull {
                                            if (it.second) {
                                                Pair(it.first.scanlator, it.first.url)
                                            } else {
                                                null
                                            }
                                        }
                                    val markRead =
                                        mergedChapters
                                            // Optimized by replacing chained filters and map
                                            // with mapNotNull to avoid intermediate list
                                            // allocations.
                                            .mapNotNull {
                                                if (
                                                    readChapters.contains(
                                                        Pair(it.scanlator, it.url),
                                                    ) && !it.read
                                                ) {
                                                    it.read = true
                                                    it.last_page_read = 0
                                                    it.pages_left = 0
                                                    it
                                                } else {
                                                    null
                                                }
                                            }
                                            .toList()
                                    chapterRepository.updateChaptersProgress(markRead)
                                }
                            }
                        }
                        launch { updateMissingChapterCount(manga) }
                    }

                    hasDownloads
                } finally {
                    if (!isStopped) {
                        notificationMutex.withLock {
                            notifier.showProgressNotification(
                                manga = manga,
                                current = this@LibraryUpdateJob.count.andIncrement,
                                total = mangaToUpdate.size,
                            )
                        }
                    }
                }
            }
                .getOrElse { e ->
                    if (e is CancellationException) {
                        throw e
                    } else {
                        failedUpdates[manga] = e.toDisplayMessage()
                        TimberKt.e(e) { "Failed updating: ${manga.title}" }
                    }
                    return@coroutineScope false
                }
        }

    private suspend fun updateMissingChapterCount(manga: LibraryManga) {
        mangaUseCases.updateMangaStatusAndMissingCount(manga)
    }

    suspend fun updateReadingStatus(mangaList: List<LibraryManga>?) = coroutineScope {
        TimberKt.d { "Attempting to update reading statuses" }
        if (mangaList.isNullOrEmpty()) return@coroutineScope
        ensureActive()
        if (mangaDexLoginHelper.isLoggedIn()) {
            runCatching {
                val readingStatus =
                    statusHandler.fetchReadingStatusForAllManga().getOrElse { emptyMap() }
                if (readingStatus.isNotEmpty()) {
                    TimberKt.d { "Updating follow statuses" }
                    val mangaIds = mangaList.mapNotNull { it.id }
                    val tracksByMangaId =
                        mangaIds
                            .chunked(900)
                            .map { chunk ->
                                async { trackRepository.getTracksForMangaByIds(chunk) }
                            }
                            .awaitAll()
                            .flatten()
                            .groupBy { it.manga_id }

                    val tracksToUpdate = mutableListOf<Track>()
                    mangaList.forEach { libraryManga ->
                        val mangaId = libraryManga.id ?: return@forEach
                        val track =
                            tracksByMangaId[mangaId]?.firstOrNull {
                                it.sync_id == trackManager.mdList.id
                            } ?: return@forEach
                        val result = readingStatus[MdUtil.getMangaUUID(libraryManga.url)]
                        val newStatus = FollowStatus.fromDex(result).int
                        if (track.status != newStatus) {
                            track.status = newStatus
                            tracksToUpdate.add(track)
                        }
                    }

                    if (tracksToUpdate.isNotEmpty()) {
                        trackRepository.insertTracks(tracksToUpdate)
                    }
                }
            }
                .onFailure { TimberKt.e(it) { "error getting reading status" } }
        }
    }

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

    private fun downloadChapters(manga: Manga, chapters: List<Chapter>) {
        // We don't want to start downloading while the library is updating, because websites
        // may don't like it and they could ban the user.
        downloadManager.downloadChapters(manga, chapters, false)
    }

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
                errors.entries.groupBy({ it.value }, { titleSelector(it.key) }).forEach {
                    (error, titles) ->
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

    private fun addMangaToQueue(mangaIds: List<Long>) {
        extraScope.launch {
            val ids = mangaIds.toSet()
            val libraryManga = mangaRepository.getLibraryList().filter { it.id in ids }
            val tracksByMangaId = trackRepository.getAllTracks().groupBy { it.manga_id }
            val mangaToAdd =
                getAndFilterMangaToUpdate(
                    libraryManga,
                    tracksByMangaId = tracksByMangaId,
                    categoryId = -1,
                )

            addManga(mangaToAdd)
        }
    }

    private fun addCategory(categoryId: Int) {
        extraScope.launch {
            val allLibraryManga = mangaRepository.getLibraryList()
            val tracksByMangaId = trackRepository.getAllTracks().groupBy { it.manga_id }
            val mangaToAdd =
                getAndFilterMangaToUpdate(
                    allLibraryManga,
                    tracksByMangaId = tracksByMangaId,
                    categoryId = categoryId,
                )
            addManga(mangaToAdd)
        }
    }

    private fun addManga(mangaToAdd: List<LibraryManga>) {
        val distinctManga = mangaToAdd.filter { it !in mangaToUpdate }
        if (distinctManga.isEmpty()) return

        emitScope.launch { mangaToAdd.forEach { mangaToUpdateMutableFlow.emit(it.id!!) } }

        mangaToUpdate.addAll(distinctManga)
        extraScope.launch {
            val jobs = distinctManga.map { manga ->
                async(Dispatchers.IO) {
                    val shouldDownload =
                        manga.shouldDownloadNewChapters(categoryRepository, preferences)
                    val hasDLs = updateMangaChapters(manga, shouldDownload)

                    if (hasDLs && !hasDownloads) {
                        hasDownloads = true
                    }
                    return@async hasDLs
                }
            }

            extraDeferredJobs.addAll(jobs)
        }
    }

    companion object {
        const val TAG = "LibraryUpdate"
        private const val WORK_NAME_AUTO = "LibraryUpdate-auto"
        private const val WORK_NAME_MANUAL = "LibraryUpdate-manual"

        /** Key for category to update. */
        const val KEY_CATEGORY = "category"
        const val STARTING_UPDATE_SOURCE = -5L
        /** Key for list of manga to be updated. (For dynamic categories) */
        const val KEY_MANGA_LIST = "mangaList"

        private var instance: WeakReference<LibraryUpdateJob>? = null

        val updateMutableFlow =
            MutableSharedFlow<Long?>(
                extraBufferCapacity = 10,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val updateFlow = updateMutableFlow.asSharedFlow()

        private val mangaToUpdateMutableFlow =
            MutableSharedFlow<Long>(
                extraBufferCapacity = 10,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val mangaToUpdateFlow = mangaToUpdateMutableFlow.asSharedFlow()

        fun setupTask(context: Context, prefInterval: Int? = null) {
            val libraryPreferences = Injekt.get<LibraryPreferences>()
            var interval = prefInterval ?: libraryPreferences.updateInterval().get()

            if (interval == 6) {
                libraryPreferences.updateInterval().set(12)
                interval = 12
            }
            if (interval > 0) {
                val restrictions = libraryPreferences.autoUpdateDeviceRestrictions().get()

                val networkType =
                    if (DEVICE_NETWORK_NOT_METERED in restrictions) {
                        NetworkType.UNMETERED
                    } else {
                        NetworkType.CONNECTED
                    }

                val constraints =
                    Constraints.Builder()
                        .setRequiredNetworkType(networkType)
                        .setRequiresCharging(DEVICE_CHARGING in restrictions)
                        .setRequiresBatteryNotLow(true)
                        .build()

                val request =
                    PeriodicWorkRequestBuilder<LibraryUpdateJob>(
                            interval.toLong(),
                            TimeUnit.HOURS,
                            10L,
                            TimeUnit.MINUTES,
                        )
                        .addTag(TAG)
                        .addTag(WORK_NAME_AUTO)
                        .setConstraints(constraints)
                        .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                        .build()

                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(
                        WORK_NAME_AUTO,
                        ExistingPeriodicWorkPolicy.UPDATE,
                        request,
                    )
            } else {
                WorkManager.getInstance(context).cancelAllWorkByTag(WORK_NAME_AUTO)
            }
        }

        /** Blocks until WorkManager answers, so call it off the main thread. */
        fun isRunning(context: Context): Boolean {
            val list = WorkManager.getInstance(context).getWorkInfosByTag(TAG).get()
            return list.any { it.state == WorkInfo.State.RUNNING }
        }

        suspend fun startNow(
            context: Context,
            category: Category? = null,
            mangaIdsToUse: List<Long>? = null,
        ): Boolean {
            if (Injekt.get<LibraryRepairGate>().refuseStart()) return false
            if (mangaIdsToUse?.isEmpty() == true) return false

            if (withIOContext { isRunning(context) }) {
                val job = instance?.get()
                val categoryId = category?.id
                when {
                    mangaIdsToUse == null && categoryId == null -> Unit
                    job == null ->
                        TimberKt.w {
                            "Library update is running with no job, dropping this request"
                        }
                    mangaIdsToUse != null -> job.addMangaToQueue(mangaIdsToUse)
                    categoryId != null -> job.addCategory(categoryId)
                }

                // Already running either as a scheduled or manual job
                return false
            }
            val builder = Data.Builder()

            val libraryPreferences = Injekt.injectLazy<LibraryPreferences>()
            if (mangaIdsToUse != null) {
                builder.putBoolean(KEY_MANGA_LIST, true)
                libraryPreferences.value
                    .libraryUpdateIds()
                    .set(mangaIdsToUse.toLongArray().joinToString("||"))
            } else {
                category?.id?.let { id -> builder.putInt(KEY_CATEGORY, id) }
            }
            val inputData = builder.build()
            val request =
                OneTimeWorkRequestBuilder<LibraryUpdateJob>()
                    .addTag(TAG)
                    .addTag(WORK_NAME_MANUAL)
                    .setInputData(inputData)
                    .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME_MANUAL, ExistingWorkPolicy.KEEP, request)

            return true
        }

        suspend fun stop(context: Context) {
            val wm = WorkManager.getInstance(context)
            val workQuery =
                WorkQuery.Builder.fromTags(listOf(TAG))
                    .addStates(listOf(WorkInfo.State.RUNNING))
                    .build()
            withIOContext { wm.getWorkInfos(workQuery).get() }
                // Should only return one work but just in case
                .forEach {
                    wm.cancelWorkById(it.id)

                    // Re-enqueue cancelled scheduled work
                    if (it.tags.contains(WORK_NAME_AUTO)) {
                        setupTask(context)
                    }
                }
        }
    }
}
