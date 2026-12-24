package eu.kanade.tachiyomi.ui.manga.controller

import com.github.michaelbull.result.fold
import eu.kanade.tachiyomi.data.database.models.MergeMangaImpl
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.database.models.SourceMergeManga
import eu.kanade.tachiyomi.ui.manga.MergeConstants
import eu.kanade.tachiyomi.ui.manga.MergeConstants.IsMergedManga.No
import eu.kanade.tachiyomi.ui.manga.MergeConstants.IsMergedManga.Yes
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.presentation.components.sheets.MergeSearchItemUiModel
import org.nekomanga.presentation.components.sheets.MergeSheetSearchResult
import org.nekomanga.presentation.components.sheets.MergeSheetUiState
import org.nekomanga.presentation.components.sheets.MergedItemUiModel
import org.nekomanga.usecases.manga.MergeMangaUseCases

/** Default implementation of [MangaMergeController] scoped to a manga detail screen. */
class MangaMergeControllerImpl(
    private val mangaId: Long,
    private val scope: CoroutineScope,
    mangaFlow: Flow<MangaItem>,
    mergedFlow: Flow<MergeConstants.IsMergedManga>,
    initialManga: MangaItem?,
    private val onRefresh: (isMerging: Boolean, isUnmerging: Boolean) -> Unit,
    private val mergeMangaUseCases: MergeMangaUseCases = MergeMangaUseCases(),
) : MangaMergeController {

    private var mergeSearchJob: Job? = null

    private val _validMergeTypes = MutableStateFlow<List<MergeType>>(emptyList())
    private val _mergeSheetSearchResult =
        MutableStateFlow<MergeSheetSearchResult>(MergeSheetSearchResult.Initial)

    private val _state = MutableStateFlow(MangaMergeState())
    override val state: StateFlow<MangaMergeState> = _state.asStateFlow()

    init {
        scope.launchIO {
            _validMergeTypes.value =
                mergeMangaUseCases.getAvailableMergeSources.getConfiguredMergeTypes()
        }

        val initialTitles =
            MergeMangaTitles(
                currentTitle = initialManga?.let { it.userTitle.ifEmpty { it.title } } ?: "",
                originalTitle = initialManga?.title ?: "",
                alternativeTitles = initialManga?.altTitles ?: emptyList(),
            )

        val titlesFlow =
            mangaFlow
                .map { mangaItem ->
                    if (!mangaItem.initialized) {
                        MergeMangaTitles(
                            currentTitle = mangaItem.title,
                            originalTitle = mangaItem.title,
                            alternativeTitles = emptyList(),
                        )
                    } else {
                        MergeMangaTitles(
                            currentTitle = mangaItem.userTitle.ifEmpty { mangaItem.title },
                            originalTitle = mangaItem.title,
                            alternativeTitles = mangaItem.altTitles,
                        )
                    }
                }
                .onStart { emit(initialTitles) }
                .distinctUntilChanged()

        combine(
                mergedFlow.onStart { emit(No) },
                titlesFlow,
                _validMergeTypes,
                _mergeSheetSearchResult,
            ) { isMerged, titles, validMergeTypes, searchResults ->
                withContext(Dispatchers.Default) {
                    val sheetState =
                        buildMergeSheetUiState(
                            isMerged = isMerged,
                            currentTitle = titles.currentTitle,
                            originalTitle = titles.originalTitle,
                            alternativeTitles = titles.alternativeTitles,
                            validMergeTypes = validMergeTypes,
                            searchResults = searchResults,
                        )
                    MangaMergeState(
                        isMerged = isMerged,
                        validMergeTypes = validMergeTypes,
                        mergeSheetUiState = sheetState,
                    )
                }
            }
            .distinctUntilChanged()
            .onEach { nextState -> _state.value = nextState }
            .launchIn(scope)
    }

    override fun removeMergedManga(mergedItem: MergedItemUiModel) {
        scope.launchIO {
            val mergeManga =
                (_state.value.isMerged as? Yes)?.mergedMangaList?.firstOrNull {
                    (mergedItem.id != null && it.id == mergedItem.id) ||
                        (it.mergeType == mergedItem.mergeType && it.url == mergedItem.url)
                }
                    ?: MergeMangaImpl(
                        id = mergedItem.id,
                        mangaId = mangaId,
                        coverUrl = mergedItem.coverUrl,
                        url = mergedItem.url,
                        title = mergedItem.title,
                        mergeType = mergedItem.mergeType,
                    )
            val removed = mergeMangaUseCases.removeMergedManga.execute(mangaId, mergeManga)
            if (!removed) onRefresh(false, true)
        }
    }

    override fun clearMergeSearch() {
        mergeSearchJob?.cancel()
        mergeSearchJob = null
        _mergeSheetSearchResult.value = MergeSheetSearchResult.Initial
    }

    override fun searchMergedManga(query: String, mergeType: MergeType) {
        mergeSearchJob?.cancel()
        _mergeSheetSearchResult.value = MergeSheetSearchResult.Loading
        mergeSearchJob = scope.launchIO {
            val existingUrls =
                when (val isMerged = _state.value.isMerged) {
                    is Yes ->
                        isMerged.mergedMangaList
                            .filter { it.mergeType.id == mergeType.id }
                            .map { it.url }
                    is No -> emptyList()
                }

            val result =
                mergeMangaUseCases.searchMergedManga.execute(query, mergeType, existingUrls)

            ensureActive()
            result.fold(
                { mergedMangaResults ->
                    val searchItems =
                        mergeMangaUseCases.getAvailableMergeSources.mapSearchResults(
                            mergedMangaResults,
                        )
                    ensureActive()
                    _mergeSheetSearchResult.value =
                        if (searchItems.isEmpty()) {
                            MergeSheetSearchResult.NoResult
                        } else {
                            MergeSheetSearchResult.Success(searchItems)
                        }
                },
                { errorMessage ->
                    _mergeSheetSearchResult.value = MergeSheetSearchResult.Error(errorMessage)
                },
            )
        }
    }

    override fun addMergedManga(searchItem: MergeSearchItemUiModel) {
        clearMergeSearch()
        scope.launchIO {
            val mergeManga =
                SourceMergeManga(
                    coverUrl = searchItem.coverUrl,
                    url = searchItem.url,
                    title = searchItem.title,
                    mergeType = searchItem.mergeType,
                    language = searchItem.language,
                )
            mergeMangaUseCases.addMergedManga.execute(mangaId, mergeManga)
            onRefresh(true, false)
        }
    }

    private fun buildMergeSheetUiState(
        isMerged: MergeConstants.IsMergedManga,
        currentTitle: String,
        originalTitle: String,
        alternativeTitles: List<String>,
        validMergeTypes: List<MergeType>,
        searchResults: MergeSheetSearchResult,
    ): MergeSheetUiState {
        val mergedMangaList =
            when (isMerged) {
                is Yes -> isMerged.mergedMangaList
                is No -> emptyList()
            }
        val currentlyMergedTypes = mergedMangaList.map { it.mergeType.id }.toSet()
        val availableSources =
            mergeMangaUseCases.getAvailableMergeSources(
                validMergeTypes = validMergeTypes,
                currentlyMergedTypes = currentlyMergedTypes,
            )
        val mergedItems =
            mergeMangaUseCases.getAvailableMergeSources.mapMergedItems(mergedMangaList)
        val altTitles = buildList {
            if (originalTitle.isNotBlank()) {
                add(originalTitle)
            }
            addAll(alternativeTitles.filter { it.isNotBlank() })
        }
        return MergeSheetUiState(
            isMerged = isMerged is Yes,
            title = currentTitle,
            altTitles = altTitles,
            mergedItems = mergedItems,
            availableSources = availableSources,
            searchResults = searchResults,
        )
    }

    private data class MergeMangaTitles(
        val currentTitle: String = "",
        val originalTitle: String = "",
        val alternativeTitles: List<String> = emptyList(),
    )
}
