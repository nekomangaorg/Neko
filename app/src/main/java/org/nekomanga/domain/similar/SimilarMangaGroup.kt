package org.nekomanga.domain.similar

import org.nekomanga.domain.manga.DisplayManga

enum class SimilarMangaGroupType {
    Related,
    Recommended,
    Similar,
    MangaUpdates,
    Anilist,
    MyAnimeList,
}

data class SimilarMangaGroup(
    val type: SimilarMangaGroupType,
    val manga: List<DisplayManga>,
)
