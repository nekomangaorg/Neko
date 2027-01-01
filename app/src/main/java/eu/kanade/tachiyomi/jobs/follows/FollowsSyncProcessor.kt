package eu.kanade.tachiyomi.jobs.follows

import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.database.models.MangaCategory
import eu.kanade.tachiyomi.data.database.models.uuid
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.mdlist.MdListStatusUpdateFailed
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.source.online.handlers.FollowsHandler
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.util.system.withIOContext
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.nekomanga.data.database.repository.CategoryRepository
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.network.message
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.usecases.chapters.ChapterUseCases
import uy.kohesive.injekt.injectLazy

class FollowsSyncProcessor {

    val preferences: PreferencesHelper by injectLazy()
    val mangaDexPreferences: MangaDexPreferences by injectLazy()
    val libraryPreference: LibraryPreferences by injectLazy()
    val mangaRepository: MangaRepository by injectLazy()
    val categoryRepository: CategoryRepository by injectLazy()
    val chapterRepository: ChapterRepository by injectLazy()
    val trackRepository: TrackRepository by injectLazy()
    val sourceManager: SourceManager by injectLazy()
    val trackManager: TrackManager by injectLazy()
    private val chapterUseCases: ChapterUseCases by injectLazy()
    private val followsHandler: FollowsHandler by injectLazy()

    /**
     * Syncs follows list manga into library based off the preference. Returns the number of added
     * titles. Returns null if the follows cannot be fetched.
     */
    suspend fun fromMangaDex(
        errorNotification: (String) -> Unit,
        updateNotification: (title: String, progress: Int, total: Int) -> Unit,
        completeNotification: suspend () -> Unit,
        updateManga: suspend (List<Long>) -> Unit,
    ): Int? {
        return withContext(Dispatchers.IO) {
            TimberKt.d { "Starting from MangaDex sync" }
            val count = AtomicInteger(0)
            val countOfAdded = AtomicInteger(0)

            val syncFollowStatusInts =
                mangaDexPreferences.mangaDexPullToLibraryIndices().get().map { it.toInt() }

            sourceManager.mangaDex
                .fetchAllFollows()
                .onErr {
                    errorNotification(it.message())
                    return@withContext null
                }
                .onOk { unfilteredManga ->
                    val listManga =
                        unfilteredManga
                            .groupBy { FollowStatus.fromStringRes(it.displayTextRes).int }
                            .filter { it.key in syncFollowStatusInts }
                            .values
                            .flatten()
                            // The rows are read once below, so a repeated title would insert twice
                            .distinctBy { it.url }

                    TimberKt.d { "total number from mangadex is ${listManga.size}" }

                    val categories = categoryRepository.getCategories()
                    val defaultCategoryId = libraryPreference.defaultCategory().get()
                    val defaultCategory = categories.find { it.id == defaultCategoryId }

                    // A title can have several rows, and a row wiped by a section refresh has
                    // source -1, so read every row of these urls.
                    val rowsByUuid =
                        mangaRepository.getMangaByUrls(listManga.map { it.url }).groupBy {
                            it.uuid()
                        }

                    val mangaIdsToUpdate = listManga.mapNotNull { networkManga ->
                        updateNotification(networkManga.title, count.andIncrement, listManga.size)

                        // A row in the library wins, then the oldest, because a copy from an
                        // earlier Pull has nothing merged.
                        val rows = rowsByUuid[MdUtil.getMangaUUID(networkManga.url)].orEmpty()
                        var dbManga =
                            rows.find { it.favorite } ?: rows.sortedBy { it.id }.firstOrNull()
                        if (dbManga == null) {
                            dbManga =
                                Manga.create(
                                    networkManga.url,
                                    networkManga.title,
                                    sourceManager.mangaDex.id,
                                )
                            dbManga.date_added = Date().time
                            dbManga.favorite = true

                            countOfAdded.incrementAndGet()
                            val id = mangaRepository.insertManga(dbManga)
                            dbManga.id = id

                            if (defaultCategory != null) {
                                val mc = MangaCategory.create(dbManga, defaultCategory)
                                categoryRepository.setMangaCategories(listOf(mc), listOf(id))
                            }
                            return@mapNotNull id
                        }

                        // Increment and update if it is not already favorited
                        if (!dbManga.favorite) {
                            countOfAdded.incrementAndGet()
                            dbManga.favorite = true
                            // Lookups by url and source miss a row that lost its source
                            if (!sourceManager.isMangadex(dbManga.source)) {
                                dbManga.source = sourceManager.mangaDex.id
                            }

                            mangaRepository.updateManga(dbManga)

                            val mangaId = dbManga.id ?: return@mapNotNull null

                            if (defaultCategory != null) {
                                val mc = MangaCategory.create(dbManga, defaultCategory)
                                categoryRepository.setMangaCategories(listOf(mc), listOf(mangaId))
                            }

                            return@mapNotNull mangaId
                        }
                        return@mapNotNull null
                    }
                    updateManga(mangaIdsToUpdate)
                }

            completeNotification()
            countOfAdded.get()
        }
    }

    /** Syncs Library manga to MangaDex as Reading and puts them on the follows list */
    suspend fun toMangaDex(
        updateNotification: (title: String, progress: Int, total: Int) -> Unit,
        completeNotification: suspend (total: Int) -> Unit,
        ids: String? = null,
    ) {
        withContext(Dispatchers.IO) {
            TimberKt.d { "Starting to MangaDex sync" }
            val count = AtomicInteger(0)
            val countNew = AtomicInteger(0)

            val listManga =
                ids?.split(",")
                    ?.mapNotNull { it.trim().toLongOrNull() }
                    ?.chunked(900)
                    ?.flatMap { chunk -> mangaRepository.getMangaByIds(chunk) }
                    ?.toList() ?: mangaRepository.getLibraryList()

            val mangaIds = listManga.mapNotNull { it.id }
            val mdListTracksByMangaId =
                mangaIds
                    .chunked(900)
                    .map { chunk -> async { trackRepository.getTracksForMangaByIds(chunk) } }
                    .awaitAll()
                    .flatten()
                    .filter { it.sync_id == TrackManager.MDLIST }
                    .associateBy { it.manga_id }
                    .toMutableMap()

            // only add if the current tracker is not set to reading

            listManga
                .distinctBy { it.uuid() }
                .forEach { manga ->
                    updateNotification(manga.title, count.andIncrement, listManga.size)

                    // Get this manga's trackers from the database
                    var mdListTrack = mdListTracksByMangaId[manga.id]

                    // create mdList if missing
                    if (mdListTrack == null) {
                        mdListTrack = trackManager.mdList.createInitialTracker(manga)
                        val insertedId = trackRepository.insertTrack(mdListTrack)
                        mdListTrack.id = insertedId
                        mdListTracksByMangaId[manga.id!!] = mdListTrack
                    }

                    if (mdListTrack.status == FollowStatus.UNFOLLOWED.int) {
                        withIOContext {
                            val followed =
                                followsHandler.updateFollowStatus(
                                    MdUtil.getMangaUUID(manga.url),
                                    FollowStatus.READING,
                                )
                            // Refused titles stay unfollowed, so the next push sends them again
                            if (!followed) return@withIOContext

                            mdListTrack.status = FollowStatus.READING.int
                            val returnedTracker =
                                try {
                                    trackManager.mdList.update(mdListTrack)
                                } catch (_: MdListStatusUpdateFailed) {
                                    // updateFollowStatus above already set Reading on MangaDex
                                    mdListTrack.apply { status = FollowStatus.READING.int }
                                }
                            trackRepository.insertTrack(returnedTracker)
                            countNew.incrementAndGet()
                        }
                    }

                    if (mangaDexPreferences.readingSync().get()) {
                        val mangaId = manga.id ?: return@forEach
                        try {
                            val readMdChapters =
                                chapterRepository.getChaptersForManga(mangaId).mapNotNull {
                                    if (!it.read || it.isMergedChapter()) return@mapNotNull null
                                    it.toSimpleChapter()?.toChapterItem()
                                }

                            if (readMdChapters.isNotEmpty()) {
                                chapterUseCases.markChaptersRemote(
                                    markAction = ChapterMarkActions.Read(),
                                    mangaUuid = manga.uuid(),
                                    chapterItems = readMdChapters,
                                )
                            }
                        } catch (e: Exception) {
                            // A stopped push ends here, or it tries every title that is left
                            ensureActive()
                            TimberKt.e(e) { "Failed to sync read chapters for '${manga.title}'" }
                        }
                    }
                }
            completeNotification(countNew.get())
        }
    }
}
