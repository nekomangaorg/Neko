package org.nekomanga.usecases.chapters

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.isMergedChapter
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import eu.kanade.tachiyomi.util.chapter.isAvailable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.nekomanga.constants.MdConstants
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Validates chapter availability and official scanlator support before opening the reader. */
class OpenChapterUseCase(
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    sealed interface OpenResult {
        data class Success(val manga: Manga, val chapter: Chapter) : OpenResult

        data class UnsupportedScanlator(val scanlator: String) : OpenResult

        data object ChapterUnavailable : OpenResult
    }

    suspend operator fun invoke(mangaId: Long, chapterId: Long): OpenResult =
        withContext(dispatcher) {
            val manga =
                mangaRepository.getMangaById(mangaId)
                    ?: return@withContext OpenResult.ChapterUnavailable
            val chapter =
                chapterRepository.getChapterById(chapterId)
                    ?: return@withContext OpenResult.ChapterUnavailable

            if (chapter.manga_id != mangaId) {
                return@withContext OpenResult.ChapterUnavailable
            }

            val unsupportedScanlator =
                if (chapter.isMergedChapter()) {
                    null
                } else {
                    ChapterUtil.getScanlators(chapter.scanlator).firstOrNull { scanlator ->
                        MdConstants.UnsupportedOfficialGroupList.contains(scanlator)
                    }
                }
            if (unsupportedScanlator != null) {
                return@withContext OpenResult.UnsupportedScanlator(unsupportedScanlator)
            }

            if (!chapter.isAvailable(downloadManager, manga)) {
                return@withContext OpenResult.ChapterUnavailable
            }

            OpenResult.Success(manga = manga, chapter = chapter)
        }
}
