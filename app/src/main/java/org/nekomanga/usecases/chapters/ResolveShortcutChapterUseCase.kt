package org.nekomanga.usecases.chapters

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.isAvailable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.toSimpleChapter
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Resolves the next unread available chapter for a manga shortcut. */
class ResolveShortcutChapterUseCase(
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val chapterItemSort: ChapterItemSort = ChapterItemSort(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    data class ShortcutChapter(val manga: Manga, val chapter: Chapter)

    suspend operator fun invoke(mangaId: Long): ShortcutChapter? =
        withContext(dispatcher) {
            if (mangaId <= 0L) {
                return@withContext null
            }

            val manga = mangaRepository.getMangaById(mangaId) ?: return@withContext null
            val chapters = chapterRepository.getChaptersForManga(mangaId)
            val availableChapters = chapters.filter { it.isAvailable(downloadManager, manga) }
            val nextUnreadChapter =
                chapterItemSort.getNextUnreadChapter(
                    manga,
                    availableChapters.mapNotNull { it.toSimpleChapter()?.toChapterItem() },
                    false,
                ) ?: return@withContext null

            ShortcutChapter(manga = manga, chapter = nextUnreadChapter.chapter.toDbChapter())
        }
}
