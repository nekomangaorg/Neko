package org.nekomanga.data.repository

import org.nekomanga.domain.similar.SimilarMangaGroup

interface SimilarMangaRepository {
    suspend fun fetchSimilar(
        dexId: String,
        forceRefresh: Boolean = false,
    ): List<SimilarMangaGroup>
}
