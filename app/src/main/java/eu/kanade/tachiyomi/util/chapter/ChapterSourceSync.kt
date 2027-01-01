package eu.kanade.tachiyomi.util.chapter

import androidx.room.withTransaction
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.isLocalSource
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.source.online.handlers.StatusHandler
import eu.kanade.tachiyomi.source.online.utils.MdUtil
import eu.kanade.tachiyomi.util.lang.isUUID
import java.util.Date
import java.util.TreeSet
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.AppDatabase
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.library.LibraryPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.TimberKt
import tachiyomi.core.util.storage.DiskUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Helper method for syncing the list of chapters from the source with the ones from the database.
 *
 * @param db the database.
 * @param rawSourceChapters a list of chapters from the source.
 * @param manga the manga of the chapters.
 * @param preserveMissingMergedChapters whether merged chapters missing from [rawSourceChapters]
 *   stay in the db, for when a merged source failed or was not asked
 * @param readFromMerged a set of merged chapters that have a read status
 * @return a pair of new insertions and deletions.
 */
suspend fun syncChaptersWithSource(
    appDatabase: AppDatabase,
    chapterRepository: ChapterRepository,
    mangaRepository: MangaRepository,
    rawSourceChapters: List<SChapter>,
    manga: Manga,
    preserveMissingMergedChapters: Boolean = false,
    readFromMerged: Set<String> = emptySet(),
): Pair<List<Chapter>, List<Chapter>> {
    val downloadManager: DownloadManager = Injekt.get()
    val libraryPreferences: LibraryPreferences = Injekt.get()
    val mangaDexPreferences: MangaDexPreferences = Injekt.get()

    // Chapters from db.
    val mangaId = manga.id!!
    var dbChapters = chapterRepository.getChaptersForManga(mangaId)

    // Dedup unavailable with local prefix
    val chapterUUIDs =
        dbChapters
            .filterNot { it.isLocalSource() || it.isMergedChapter() }
            .map { MdUtil.getChapterUUID(it.url) }
            .toHashSet()
    val otherMangaLocalUuids =
        otherMangaChapterUuids(
            dbChapters
                .filter { it.isLocalSource() }
                .mapNotNull { chapterUuid(it.name) }
                .filterNot { it in chapterUUIDs },
            mangaId,
            chapterRepository,
        )
    dbChapters = dbChapters.mapNotNull { dbChapter ->
        val uuid = if (dbChapter.isLocalSource()) chapterUuid(dbChapter.name) else null
        if (uuid != null && (uuid in chapterUUIDs || uuid in otherMangaLocalUuids)) {
            chapterRepository.deleteChapter(dbChapter)
            return@mapNotNull null
        }
        dbChapter
    }

    // Read from the disk, because the download cache is empty until its first scan after the start
    // of the app ends.
    val downloads by lazy { downloadManager.getAllDownloads(manga).associateBy { it.name } }
    fun isDownloaded(chapter: Chapter) =
        downloadManager.downloadedChapterName(chapter).any { it in downloads }

    val localChapterLookupEnabled = libraryPreferences.enableLocalChapters().get()
    var finalRawSourceChapters = rawSourceChapters

    // Check for local chapter to add
    if (localChapterLookupEnabled) {

        TimberKt.d { "local chapter enabled, checking for orphans" }

        val allDownloadsMap = downloads.toMutableMap()

        if (allDownloadsMap.isNotEmpty()) {
            dbChapters.forEach { dbChapter ->
                if (allDownloadsMap.isNotEmpty()) {
                    if (
                        !dbChapter.isLocalSource() ||
                            downloadManager.isChapterDownloaded(dbChapter, manga, true)
                    ) { // Don't re-add the chapter if it's already in the db
                        val validName =
                            downloadManager.downloadedChapterName(dbChapter).firstOrNull {
                                it in allDownloadsMap
                            }
                        if (validName != null) {
                            allDownloadsMap.remove(validName)
                        }
                    } else { // means its not downloaded currently
                        chapterRepository.deleteChapter(dbChapter)
                    }
                }
            }
        }

        val allDownloads = allDownloadsMap.values.toList()

        finalRawSourceChapters =
            if (allDownloads.isNotEmpty()) {
                val otherMangaUuids =
                    otherMangaChapterUuids(
                        allDownloads
                            .mapNotNull { file -> file.name?.let { chapterUuid(it) } }
                            .filterNot { it in chapterUUIDs },
                        mangaId,
                        chapterRepository,
                    )
                val localSourceChapters =
                    allDownloads
                        .mapNotNull { file ->
                            val fileName = file.name ?: return@mapNotNull null
                            val uuid = chapterUuid(fileName)
                            if (uuid != null && (uuid in chapterUUIDs || uuid in otherMangaUuids)) {
                                if (fileName.startsWith("${Constants.LOCAL_SOURCE}_")) {
                                    file.renameTo(
                                        fileName.removePrefix("${Constants.LOCAL_SOURCE}_"),
                                    )
                                }
                                return@mapNotNull null
                            }
                            val chapterName =
                                fileName
                                    .substringBeforeLast('.')
                                    .substringAfter("${Constants.LOCAL_SOURCE}_")
                            val dateUploaded = file.lastModified()
                            val fileNameSuffix =
                                fileName.substringAfter("${Constants.LOCAL_SOURCE}_")
                            val expectedFileName =
                                DiskUtil.buildValidFilename(
                                    "${Constants.LOCAL_SOURCE}_${fileNameSuffix}",
                                )
                            if (fileName != expectedFileName) {
                                file.renameTo(expectedFileName)
                            }

                            SChapter.create().apply {
                                url = "${Constants.LOCAL_SOURCE}/$file"
                                name = chapterName
                                chapter_txt = chapterName
                                vol =
                                    if (chapterName[0].isDigit()) ""
                                    else chapterName.removePrefix("Vol.").takeWhile { it.isDigit() }
                                scanlator = Constants.LOCAL_SOURCE
                                date_upload = dateUploaded
                                isUnavailable = true
                            }
                        }
                        .sortedWith(
                            compareByDescending<SChapter> { getChapterNum(it) == null }
                                .thenByDescending { getChapterNum(it) },
                        )
                downloadManager.refreshCache()
                listOf(rawSourceChapters, localSourceChapters)
                    .mergeSorted(
                        compareBy<SChapter> { getChapterNum(it) != null }
                            .thenBy { getChapterNum(it) },
                    )
            } else {
                val localSourceChapters =
                    dbChapters
                        .filter { it.isLocalSource() && isDownloaded(it) }
                        .sortedWith(
                            compareByDescending<Chapter> { getChapterNum(it) == null }
                                .thenByDescending { getChapterNum(it) },
                        )
                        .map { dbChapter -> SChapter.create().apply { copyFrom(dbChapter) } }
                listOf(rawSourceChapters, localSourceChapters)
                    .mergeSorted(
                        compareBy<SChapter> { getChapterNum(it) != null }
                            .thenBy { getChapterNum(it) },
                    )
            }
    }

    val sourceChapters = finalRawSourceChapters.map { sChapter ->
        Chapter.create().apply {
            copyFrom(sChapter)
            manga_id = manga.id
        }
    }

    dbChapters = chapterRepository.getChaptersForManga(manga.id!!)
    val dbChaptersByUrl = dbChapters.associateBy { it.url }
    val sourceChaptersByUrl = sourceChapters.associateBy { it.url }

    // If merged source had an error, we need to get them from the db so both orders are kept
    val allChapters = sourceChapters.toMutableList()
    if (preserveMissingMergedChapters)
        allChapters +=
            dbChapters
                .filter { it.isMergedChapter() && it.url !in sourceChaptersByUrl }
                .sortedBy { it.smart_order }
    // A library update passes the newest chapter first, the manga page the oldest one. The chapter
    // list and the reader expect the oldest chapter at 0, and MangaDex first for the same number.
    // Chapters without a number, such as Komga's, are newest first in both lists. Their groups do
    // not count, so that they keep the order of their source.
    val chapterNum = comparableChapterNum(allChapters)
    val newestFirst =
        allChapters.sortedWith(
            compareByDescending<Chapter> { chapterNum(it) }
                .thenByDescending {
                    when {
                        !it.isMergedChapter() && !it.isLocalSource() -> null
                        chapterNum(it) == null ->
                            it.scanlator?.substringBefore(Constants.SCANLATOR_SEPARATOR)
                        else -> it.scanlator
                    }
                },
        )
    newestFirst.asReversed().forEachIndexed { i, chapter -> chapter.source_order = i }
    // The smart order keeps the order of this list for the same number and volume.
    val sortedChapters = reorderChapters(newestFirst)
    val (mergeErrorDbChapters, finalChapters) =
        sortedChapters
            .mapIndexed { i, chapter ->
                Chapter.create().apply {
                    copyFrom(chapter)
                    TimberKt.d {
                        "ChapterSourceSync ${this.scanlator} ${this.chapter_txt} sourceOrder=${this.source_order} smartOrder=${i}"
                    }
                    smart_order = i
                }
            }
            .partition {
                preserveMissingMergedChapters &&
                    it.isMergedChapter() &&
                    it.url !in sourceChaptersByUrl
            }

    // Chapters from the source not in db.
    val toAdd = mutableListOf<Chapter>()

    // Chapters whose metadata have changed.
    // This includes the changes of both orders when there is a merged source error.
    val toChange =
        mergeErrorDbChapters
            .map { chapter ->
                val dbChapter = dbChaptersByUrl[chapter.url]!!
                dbChapter.source_order = chapter.source_order
                dbChapter.smart_order = chapter.smart_order
                dbChapter
            }
            .toMutableList()

    // Read chapters to push to  remote hosted source.
    val toSync = mutableListOf<Chapter>()

    for (sourceChapter in finalChapters) {
        val dbChapter = dbChaptersByUrl[sourceChapter.url]

        // Add the chapter if not in db already, or update if the metadata changed.

        if (dbChapter == null) {
            val chapter = sourceChapter.apply { if (this.url in readFromMerged) this.read = true }
            toAdd.add(chapter)
        } else {
            ChapterRecognition.parseChapterNumber(sourceChapter, manga)
            val isMergedRead = sourceChapter.url in readFromMerged
            if (
                shouldUpdateDbChapter(dbChapter, sourceChapter) || (!dbChapter.read && isMergedRead)
            ) {
                // The file name of a merged chapter has the scanlator too.
                val isRenamed =
                    dbChapter.name != sourceChapter.name ||
                        (dbChapter.isMergedChapter() &&
                            dbChapter.scanlator != sourceChapter.scanlator)
                if (isRenamed && isDownloaded(dbChapter)) {
                    downloadManager.renameChapter(manga, dbChapter, sourceChapter)
                }
                dbChapter.scanlator = sourceChapter.scanlator
                dbChapter.uploader = sourceChapter.uploader
                dbChapter.name = sourceChapter.name
                dbChapter.vol = sourceChapter.vol
                dbChapter.chapter_txt = sourceChapter.chapter_txt
                dbChapter.chapter_title = sourceChapter.chapter_title
                if (sourceChapter.date_upload != 0L) {
                    dbChapter.date_upload = sourceChapter.date_upload
                }
                dbChapter.chapter_number = sourceChapter.chapter_number
                dbChapter.mangadex_chapter_id = sourceChapter.mangadex_chapter_id
                dbChapter.language = sourceChapter.language
                dbChapter.isUnavailable = sourceChapter.isUnavailable
                dbChapter.source_order = sourceChapter.source_order
                dbChapter.smart_order = sourceChapter.smart_order
                if (isMergedRead) dbChapter.read = true
                toChange.add(dbChapter)
            }
            if (!isMergedRead && dbChapter.read) {
                toSync.add(dbChapter)
            }
        }
    }
    if (mangaDexPreferences.readingSync().get()) {
        Injekt.get<StatusHandler>().markMergedChaptersStatus(toSync, true)
    }

    // Recognize number for new chapters.
    toAdd.forEach { ChapterRecognition.parseChapterNumber(it, manga) }

    // Chapters from the db not in the source.
    var toDelete = dbChapters.filterNot { dbChapter ->
        // ignore to delete when there is a site error
        if (dbChapter.isMergedChapter() && preserveMissingMergedChapters) {
            true
        } else if (dbChapter.isLocalSource()) {
            downloadManager.isChapterDownloaded(dbChapter, manga, true)
        } else {
            sourceChaptersByUrl[dbChapter.url] != null
        }
    }

    val dupes =
        dbChapters
            .groupBy { it.url }
            .mapNotNull { entry ->
                if (entry.value.size > 1) {
                    entry.value.firstOrNull { !it.read } ?: entry.value.first()
                } else {
                    null
                }
            }
            .toMutableList()
    if (dupes.isNotEmpty()) {
        dupes.addAll(toDelete)
        toDelete = dupes.toList()
    }

    // Return if there's nothing to add, delete or change, avoiding unnecessary db transactions.
    if (toAdd.isEmpty() && toDelete.isEmpty() && toChange.isEmpty()) {
        val topChapters = dbChapters.sortedByDescending { it.date_upload }.take(4)
        val newestDate = topChapters.getOrNull(0)?.date_upload ?: 0L

        // Recalculate update rate if unset and enough chapters are present
        if (manga.next_update == 0L && topChapters.size > 1) {
            var delta = 0L
            for (i in 0 until topChapters.size - 1) {
                delta += (topChapters[i].date_upload - topChapters[i + 1].date_upload)
            }
            delta /= topChapters.size - 1
            manga.next_update = newestDate + delta
            mangaRepository.updateNextUpdated(manga.id!!, newestDate + delta)
        }

        if (newestDate != 0L && newestDate != manga.last_update) {
            manga.last_update = newestDate
            mangaRepository.updateLastUpdated(manga.id!!, newestDate)
        }
        return Pair(emptyList(), emptyList())
    }

    val readded = mutableListOf<Chapter>()

    appDatabase.withTransaction {
        val deletedChapterNumbers = TreeSet<Float>()
        val deletedReadChapterNumbers = TreeSet<Float>()
        if (toDelete.isNotEmpty()) {
            for (c in toDelete) {
                if (c.read) {
                    deletedReadChapterNumbers.add(c.chapter_number)
                }
                deletedChapterNumbers.add(c.chapter_number)
            }
            chapterRepository.deleteChapters(toDelete)
        }

        if (toAdd.isNotEmpty()) {
            // Set the date fetch for new items in reverse order to allow another sorting method.
            // Sources MUST return the chapters from most to less recent, which is common.
            var now = Date().time

            for (i in toAdd.indices.reversed()) {
                val chapter = toAdd[i]
                chapter.date_fetch = now++
                if (chapter.isRecognizedNumber && chapter.chapter_number in deletedChapterNumbers) {
                    // Try to mark already read chapters as read when the source deletes them
                    if (chapter.chapter_number in deletedReadChapterNumbers) {
                        chapter.read = true
                    }
                    // Try to to use the fetch date it originally had to not pollute 'Updates' tab
                    toDelete
                        .filter { it.chapter_number == chapter.chapter_number }
                        .minByOrNull { it.date_fetch }
                        ?.let { chapter.date_fetch = it.date_fetch }

                    readded.add(chapter)
                }
            }
            val chapterIds = chapterRepository.insertChapters(toAdd)
            toAdd.forEachIndexed { index, chapter -> chapter.id = chapterIds[index] }
        }

        if (toChange.isNotEmpty()) {
            chapterRepository.updateChapters(toChange)
        }
        val topChapters =
            chapterRepository
                .getChaptersForManga(manga.id!!)
                .sortedByDescending { it.date_upload }
                .take(4)
        // Recalculate next update since chapters were changed
        if (topChapters.size > 1) {
            var delta = 0L
            for (i in 0 until topChapters.size - 1) {
                delta += (topChapters[i].date_upload - topChapters[i + 1].date_upload)
            }
            delta /= topChapters.size - 1
            manga.next_update = topChapters[0].date_upload + delta
            mangaRepository.updateNextUpdated(manga.id!!, topChapters[0].date_upload + delta)
        }

        // Set this manga as updated since chapters were changed
        val newestChapter = topChapters.getOrNull(0)
        val dateFetch = newestChapter?.date_upload ?: manga.last_update
        if (dateFetch == 0L) {
            if (toAdd.isNotEmpty()) {
                manga.last_update = Date().time
            }
        } else {
            manga.last_update = dateFetch
        }
        mangaRepository.updateLastUpdated(manga.id!!, manga.last_update)
    }
    val newChapters = toAdd.subtract(readded.toSet()).toList().filter { !it.isUnavailable }

    return Pair(newChapters, toDelete - readded.toSet())
}

/** The MangaDex chapter uuid a download or local chapter name ends with, or null if it has none. */
internal fun chapterUuid(name: String): String? =
    name.removeSuffix(".cbz").substringAfterLast(" - ", "").trim().takeIf { it.isUUID() }

/**
 * Manga with the same title share one download folder, so a file in it can belong to a different
 * manga. Returns the uuids in [uuids] whose chapter the database stores under another manga.
 */
internal suspend fun otherMangaChapterUuids(
    uuids: Collection<String>,
    mangaId: Long,
    chapterRepository: ChapterRepository,
): Set<String> {
    if (uuids.isEmpty()) return emptySet()
    return chapterRepository
        .getChaptersByUrls(uuids.map { MdConstants.chapterSuffix + it })
        .filter { it.manga_id != mangaId }
        .mapTo(HashSet()) { MdUtil.getChapterUUID(it.url) }
}

private fun bothMerged(dbChapter: Chapter, sourceChapter: Chapter): Boolean {
    return dbChapter.isMergedChapter() && sourceChapter.isMergedChapter()
}

private fun bothLocal(dbChapter: Chapter, sourceChapter: Chapter): Boolean {
    return dbChapter.isLocalSource() && sourceChapter.isLocalSource()
}

// checks if the chapter in db needs updated
private fun shouldUpdateDbChapter(dbChapter: Chapter, sourceChapter: Chapter): Boolean {
    return dbChapter.scanlator != sourceChapter.scanlator ||
        dbChapter.uploader != sourceChapter.uploader ||
        dbChapter.name != sourceChapter.name ||
        (dbChapter.date_upload != sourceChapter.date_upload && sourceChapter.date_upload != 0L) ||
        dbChapter.chapter_number != sourceChapter.chapter_number ||
        dbChapter.vol != sourceChapter.vol ||
        dbChapter.chapter_title != sourceChapter.chapter_title ||
        dbChapter.chapter_txt != sourceChapter.chapter_txt ||
        dbChapter.mangadex_chapter_id != sourceChapter.mangadex_chapter_id ||
        dbChapter.language != sourceChapter.language ||
        dbChapter.isUnavailable != sourceChapter.isUnavailable ||
        dbChapter.source_order != sourceChapter.source_order ||
        dbChapter.smart_order != sourceChapter.smart_order
}
