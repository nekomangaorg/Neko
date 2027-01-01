package org.nekomanga.presentation.screens.feed.controller

import com.github.michaelbull.result.onErr
import com.github.michaelbull.result.onOk
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.SummaryScreenPagingState
import org.nekomanga.presentation.screens.feed.hasChapter
import org.nekomanga.presentation.screens.feed.toFeedMangaList
import org.nekomanga.presentation.screens.feed.updateChapter
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [FeedSummaryController] scoped to the feed screen. */
class FeedSummaryControllerImpl(
    private val scope: CoroutineScope,
    private val feedRepository: FeedRepository = Injekt.get(),
) : FeedSummaryController {

    private val _state = MutableStateFlow(SummaryScreenPagingState())
    override val state: StateFlow<SummaryScreenPagingState> = _state.asStateFlow()

    private val summaryMutex = Mutex()

    override fun loadSummaryPage() {
        scope.launchIO { reloadSummary() }
    }

    override suspend fun reloadSummary() {
        summaryMutex.withLock {
            coroutineScope {
                launch {
                    feedRepository
                        .getSummaryUpdatesList()
                        .onOk { list ->
                            _state.update { state ->
                                state.copy(
                                    updatesFeedMangaList = list.toFeedMangaList(),
                                    updatingUpdates = false,
                                )
                            }
                        }
                        .onErr { error ->
                            TimberKt.e { "Failed to load summary updates: $error" }
                            _state.update { state -> state.copy(updatingUpdates = false) }
                        }
                }

                launch {
                    feedRepository
                        .getSummaryContinueReadingList()
                        .onOk { list ->
                            _state.update { state ->
                                state.copy(
                                    continueReadingList = list.toFeedMangaList(),
                                    updatingContinueReading = false,
                                )
                            }
                        }
                        .onErr { error ->
                            TimberKt.e { "Failed to load summary continue reading: $error" }
                            _state.update { state -> state.copy(updatingContinueReading = false) }
                        }
                }

                launch {
                    feedRepository
                        .getSummaryNewlyAddedList()
                        .onOk { list ->
                            _state.update { state ->
                                state.copy(
                                    newlyAddedFeedMangaList = list.toFeedMangaList(),
                                    updatingNewlyAdded = false,
                                )
                            }
                        }
                        .onErr { error ->
                            TimberKt.e { "Failed to load summary newly added: $error" }
                            _state.update { state -> state.copy(updatingNewlyAdded = false) }
                        }
                }
            }
        }
    }

    override fun removeContinueReadingManga(mangaId: Long) {
        _state.update { state ->
            state.copy(
                continueReadingList =
                    state.continueReadingList.filter { fm -> fm.mangaId != mangaId }.toList(),
            )
        }
    }

    override fun hasChapter(chapterId: Long): Boolean {
        val summary = _state.value
        return listOf(
                summary.updatesFeedMangaList,
                summary.newlyAddedFeedMangaList,
                summary.continueReadingList,
            )
            .any { list -> list.any { it.hasChapter(chapterId) } }
    }

    override fun updateChapter(chapterId: Long, change: (ChapterItem) -> ChapterItem) {
        _state.update {
            it.copy(
                updatesFeedMangaList = it.updatesFeedMangaList.updateChapter(chapterId, change),
                newlyAddedFeedMangaList =
                    it.newlyAddedFeedMangaList.updateChapter(chapterId, change),
                continueReadingList = it.continueReadingList.updateChapter(chapterId, change),
            )
        }
    }

    override fun saveCache() {
        lastSummaryUpdatesFeedMangaList = _state.value.updatesFeedMangaList
        lastContinueReadingList = _state.value.continueReadingList
        lastSummaryNewlyAddedFeedMangaList = _state.value.newlyAddedFeedMangaList
    }

    override fun restoreCache() {
        val cachedSummaryUpdates = lastSummaryUpdatesFeedMangaList
        val cachedContinueReading = lastContinueReadingList
        val cachedNewlyAdded = lastSummaryNewlyAddedFeedMangaList

        lastSummaryUpdatesFeedMangaList = null
        lastContinueReadingList = null
        lastSummaryNewlyAddedFeedMangaList = null

        if (
            cachedSummaryUpdates != null ||
                cachedContinueReading != null ||
                cachedNewlyAdded != null
        ) {
            _state.update {
                it.copy(
                    updatesFeedMangaList = cachedSummaryUpdates ?: it.updatesFeedMangaList,
                    continueReadingList = cachedContinueReading ?: it.continueReadingList,
                    newlyAddedFeedMangaList = cachedNewlyAdded ?: it.newlyAddedFeedMangaList,
                )
            }
        }
    }

    companion object {
        private var lastSummaryUpdatesFeedMangaList: List<FeedManga>? = null
        private var lastContinueReadingList: List<FeedManga>? = null
        private var lastSummaryNewlyAddedFeedMangaList: List<FeedManga>? = null

        /** Clears the in-memory summary cache under low-memory pressure. */
        fun clearCache() {
            lastSummaryUpdatesFeedMangaList = null
            lastContinueReadingList = null
            lastSummaryNewlyAddedFeedMangaList = null
        }
    }
}
