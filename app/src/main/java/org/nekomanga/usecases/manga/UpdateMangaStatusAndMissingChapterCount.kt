package org.nekomanga.usecases.manga

import eu.kanade.tachiyomi.data.database.models.Chapter as DbChapter
import eu.kanade.tachiyomi.data.database.models.Manga
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.chapter.getChapterNum
import eu.kanade.tachiyomi.util.chapter.getMissingChapters
import eu.kanade.tachiyomi.util.chapter.getVolumeNum
import eu.kanade.tachiyomi.util.chapter.isAvailable
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.logging.TimberKt

class UpdateMangaStatusAndMissingChapterCount(
    private val mangaRepository: MangaRepository,
    private val chapterRepository: ChapterRepository,
    private val downloadManager: DownloadManager,
) {
    /**
     * Saves the two values alone, because [manga] can be older than the stored row by the time its
     * chapters are counted.
     */
    suspend operator fun invoke(manga: Manga) {
        val mangaId = manga.id ?: return
        // This can fail due to a race condition
        val allChaps =
            try {
                chapterRepository.getChaptersForManga(mangaId)
            } catch (e: Exception) {
                TimberKt.d { "Failed to get chapters: $e" }
                listOf()
            }
        val missingChapters =
            allChaps.map { it.toSimpleChapter()!!.toChapterItem() }.getMissingChapters().count

        // Only check/update status if no chapters are marked as missing (equivalent to
        // missingChapters == null in your context)
        if (missingChapters.isEmpty()) {
            val shouldBeCompleted = isMangaStatusCompleted(allChaps, manga)

            if (shouldBeCompleted && manga.status != SManga.COMPLETED) {
                manga.status = SManga.COMPLETED
                mangaRepository.updateStatus(mangaId, manga.status)
            }
        }

        // Update missing chapter count if it has changed. Null and empty both mean none are
        // missing.
        if (missingChapters != manga.missing_chapters.orEmpty()) {
            manga.missing_chapters = missingChapters
            mangaRepository.updateMissingChapters(mangaId, missingChapters)
        }
    }

    private fun isMangaStatusCompleted(chapters: List<DbChapter>, manga: Manga): Boolean {
        val cancelledOrCompleted =
            manga.status == SManga.PUBLICATION_COMPLETE || manga.status == SManga.CANCELLED

        return cancelledOrCompleted &&
            manga.last_chapter_number != null &&
            chapters.any { chapter ->
                val volumeNum = getVolumeNum(chapter)
                chapter.isAvailable(downloadManager, manga) &&
                    getChapterNum(chapter)?.toInt() == manga.last_chapter_number &&
                    (volumeNum == manga.last_volume_number ||
                        volumeNum == null ||
                        manga.last_volume_number == null)
            }
    }
}
