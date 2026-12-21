package org.nekomanga.usecases.manga

import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.SourceMergeManga
import eu.kanade.tachiyomi.source.SourceManager
import eu.kanade.tachiyomi.source.online.MergedServerSource
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSourceUiModel
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Resolves merge source availability, home URLs, and manga web URLs for the merge sheet. */
class GetAvailableMergeSourcesUseCase(
    private val sourceManager: SourceManager = Injekt.get(),
) {

    /** Returns valid [MergeType] entries that are currently configured. */
    fun getConfiguredMergeTypes(): List<MergeType> {
        return MergeType.entries.filter { mergeType ->
            when (mergeType) {
                MergeType.Invalid -> false
                MergeType.Komga -> sourceManager.komga.isConfigured()
                MergeType.Suwayomi -> sourceManager.suwayomi.isConfigured()
                else -> true
            }
        }
    }

    /**
     * Maps [validMergeTypes] to [MergeSourceUiModel] items with resolved home URLs and availability
     * based on [currentlyMergedTypes] and [MergeType.multiMerge].
     */
    operator fun invoke(
        validMergeTypes: List<MergeType>,
        currentlyMergedTypes: Set<Int>,
    ): List<MergeSourceUiModel> {
        return validMergeTypes.map { mergeType ->
            val homeUrl = resolveHomeUrl(mergeType)
            MergeSourceUiModel(
                mergeType = mergeType,
                name = mergeType.name,
                scanlatorName = mergeType.scanlatorName,
                homeUrl = homeUrl,
                isAvailable = mergeType.multiMerge || !currentlyMergedTypes.contains(mergeType.id),
            )
        }
    }

    /** Maps [mergedMangaList] to [MergedItemUiModel] items with pre-resolved web URLs. */
    fun mapMergedItems(mergedMangaList: List<MergeMangaImpl>): List<MergedItemUiModel> {
        return mergedMangaList.map { mergedManga ->
            MergedItemUiModel(
                id = mergedManga.id,
                mangaId = mergedManga.mangaId,
                title = mergedManga.title,
                sourceName = mergedManga.mergeType.name,
                coverUrl = mergedManga.coverUrl,
                url = mergedManga.url,
                webUrl = resolveWebUrl(mergedManga.mergeType, mergedManga.url),
                mergeType = mergedManga.mergeType,
            )
        }
    }

    /** Maps [searchResults] to [MergeSearchItemUiModel] items with pre-resolved web URLs. */
    fun mapSearchResults(searchResults: List<SourceMergeManga>): List<MergeSearchItemUiModel> {
        return searchResults.map { item ->
            MergeSearchItemUiModel(
                title = item.title,
                coverUrl = item.coverUrl,
                url = item.url,
                webUrl = resolveWebUrl(item.mergeType, item.url),
                mergeType = item.mergeType,
                language = item.language,
            )
        }
    }

    private fun resolveHomeUrl(mergeType: MergeType): String {
        if (mergeType == MergeType.Invalid) {
            return ""
        }
        if (mergeType.baseUrl.isNotBlank()) {
            return mergeType.baseUrl
        }
        val source = MergeType.getSource(mergeType, sourceManager)
        return if (source is MergedServerSource) {
            source.hostUrl().takeIf { it.isNotBlank() } ?: ""
        } else {
            ""
        }
    }

    private fun resolveWebUrl(mergeType: MergeType, url: String): String {
        if (mergeType == MergeType.Invalid || url.isBlank()) {
            return ""
        }
        val source = MergeType.getSource(mergeType, sourceManager)
        if (source is MergedServerSource && source.hostUrl().isBlank()) {
            return ""
        }
        return source.getMangaUrl(url)
    }
}
