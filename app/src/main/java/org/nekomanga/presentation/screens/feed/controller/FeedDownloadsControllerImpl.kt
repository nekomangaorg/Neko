package org.nekomanga.presentation.screens.feed.controller

import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.launchIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import org.nekomanga.R
import org.nekomanga.core.preferences.observeAndUpdate
import org.nekomanga.core.preferences.toggle
import org.nekomanga.data.repository.FeedRepository
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.details.DownloadAction
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.screens.download.DownloadRowAction
import org.nekomanga.presentation.screens.download.DownloadUiModelMapper
import org.nekomanga.presentation.screens.feed.DownloaderStatus
import org.nekomanga.presentation.screens.feed.FeedManga
import org.nekomanga.presentation.screens.feed.toFeedItem
import org.nekomanga.presentation.screens.feed.withChapterMoved
import org.nekomanga.presentation.screens.feed.withSeriesMoved
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase
import org.nekomanga.usecases.chapters.ValidateChapterDownloadUseCase.DownloadEligibility
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Default implementation of [FeedDownloadsController] scoped to the feed screen. */
@Suppress("LongParameterList")
class FeedDownloadsControllerImpl(
    private val scope: CoroutineScope,
    private val onDownloadChanged: (chapterId: Long, download: Download?) -> Unit,
    private val emitUiEvent: suspend (UiText) -> Unit,
    private val preferences: PreferencesHelper = Injekt.get(),
    private val feedRepository: FeedRepository = Injekt.get(),
    private val downloadManager: DownloadManager = Injekt.get(),
    private val validateChapterDownloadUseCase: ValidateChapterDownloadUseCase = Injekt.get(),
) : FeedDownloadsController {

    private val _rawDownloads = MutableStateFlow<List<DownloadItem>>(emptyList())

    private val _state =
        MutableStateFlow(
            FeedDownloadsState(
                downloadOnlyOnUnmetered = preferences.downloadOnlyOverUnmetered().get(),
            ),
        )
    override val state: StateFlow<FeedDownloadsState> = _state.asStateFlow()

    init {
        observeDownloads()

        scope.launchIO {
            val downloads =
                downloadManager.queueState.value
                    .map { download ->
                        DownloadItem(
                            mangaItem = download.mangaItem,
                            chapterItem =
                                download.chapterItem.toChapterItem(
                                    download.status,
                                    download.progress,
                                ),
                        )
                    }
                    .toList()

            _rawDownloads.value = downloads
        }

        preferences.downloadOnlyOverUnmetered().changes().observeAndUpdate(scope) { enabled ->
            _state.update { state -> state.copy(downloadOnlyOnUnmetered = enabled) }
        }
    }

    override fun downloadChapter(
        chapterItem: ChapterItem,
        feedManga: FeedManga,
        downloadAction: DownloadAction,
    ) {
        scope.launchIO {
            val isRemovalOrCancel =
                downloadAction == DownloadAction.Remove || downloadAction == DownloadAction.Cancel
            if (!isRemovalOrCancel) {
                when (
                    val eligibility =
                        validateChapterDownloadUseCase(
                            chapterItem.chapter.scanlator,
                            chapterItem.chapter.isUnavailable,
                        )
                ) {
                    is DownloadEligibility.UnsupportedGroup -> {
                        emitUiEvent(
                            UiText.StringResource(
                                R.string.scanlator_not_supported_try_webview,
                                eligibility.groupName,
                            ),
                        )
                        return@launchIO
                    }
                    DownloadEligibility.Unavailable -> {
                        emitUiEvent(UiText.StringResource(R.string.chapter_not_available))
                        return@launchIO
                    }
                    DownloadEligibility.Eligible -> Unit
                }
            }

            feedRepository.downloadChapter(feedManga.toFeedItem(), chapterItem, downloadAction)
            if (isRemovalOrCancel) {
                onDownloadChanged(chapterItem.chapter.id, null)
            }
        }
    }

    override fun onDownloadRowAction(action: DownloadRowAction) {
        scope.launchIO {
            when (action) {
                is DownloadRowAction.DeleteDownload -> {
                    val downloadItem =
                        _rawDownloads.value.firstOrNull {
                            it.chapterItem.chapter.id == action.chapterId
                        }
                    if (downloadItem != null) {
                        downloadManager.deletePendingDownloadsItems(listOf(downloadItem))
                    } else {
                        val downloadsToDelete =
                            downloadManager.queueState.value.filter { download ->
                                download.chapterItem.id == action.chapterId
                            }
                        if (downloadsToDelete.isNotEmpty()) {
                            downloadManager.deletePendingDownloads(downloadsToDelete)
                        }
                    }
                }
                is DownloadRowAction.MoveDownload -> {
                    downloadManager.reorderQueue { queue ->
                        queue.withChapterMoved(action.chapterId, action.direction)
                    }
                }
                is DownloadRowAction.MoveSeries -> {
                    downloadManager.reorderQueue { queue ->
                        queue.withSeriesMoved(action.mangaId, action.direction)
                    }
                }
                is DownloadRowAction.CancelSeries -> {
                    val downloadsToDelete =
                        downloadManager.queueState.value.filter { download ->
                            download.mangaItem.id == action.mangaId
                        }
                    downloadManager.deletePendingDownloads(downloadsToDelete)
                }
            }
        }
    }

    override fun cancelDownloadSource(sourceName: String) {
        scope.launchIO {
            val downloadsToDelete =
                downloadManager.queueState.value.filter { download ->
                    download.source.name == sourceName
                }
            downloadManager.deletePendingDownloads(downloadsToDelete)
        }
    }

    override fun clearDownloadQueue() {
        scope.launchIO { downloadManager.clearQueue() }
    }

    override fun toggleDownloader() {
        scope.launchIO {
            when (downloadManager.isRunning) {
                true -> downloadManager.pauseDownloads()
                false -> downloadManager.startDownloads()
            }
        }
    }

    override fun toggleShowingDownloads() {
        scope.launchIO { _state.update { it.copy(showingDownloads = !it.showingDownloads) } }
    }

    override fun toggleDownloadOnUnmetered() {
        scope.launchIO { preferences.downloadOnlyOverUnmetered().toggle() }
    }

    private fun updateDownloadQueue(download: Download) {
        _rawDownloads.update { current ->
            val indexOfDownload = current.indexOfFirst {
                it.chapterItem.chapter.id == download.chapterItem.id
            }
            if (indexOfDownload < 0) {
                current
            } else {
                current.toMutableList().apply {
                    if (download.status == Download.State.DOWNLOADED) {
                        removeAt(indexOfDownload)
                    } else {
                        this[indexOfDownload] =
                            this[indexOfDownload].copy(
                                chapterItem =
                                    download.chapterItem.toChapterItem(
                                        download.status,
                                        download.progress,
                                    ),
                            )
                    }
                }
            }
        }
    }

    private fun observeDownloads() {
        _rawDownloads
            .map(DownloadUiModelMapper::map)
            .flowOn(Dispatchers.Default)
            .onEach { uiModel -> _state.update { it.copy(downloadScreenUiModel = uiModel) } }
            .launchIn(scope)

        scope.launchIO {
            downloadManager.queueState.debounce(100).collectLatest { queueDownloads ->
                val downloads =
                    queueDownloads
                        .map { download ->
                            DownloadItem(
                                mangaItem = download.mangaItem,
                                chapterItem =
                                    download.chapterItem.toChapterItem(
                                        download.status,
                                        download.progress,
                                    ),
                            )
                        }
                        .toList()

                _rawDownloads.value = downloads
            }
        }

        observeDownloaderStatus()

        scope.launchIO {
            downloadManager
                .statusFlow()
                .catch { error -> TimberKt.e(error) }
                .collect { download ->
                    onDownloadChanged(download.chapterItem.id, download)
                    updateDownloadQueue(download)
                }
        }

        scope.launchIO {
            downloadManager
                .progressFlow()
                .catch { error -> TimberKt.e(error) }
                .collect { download ->
                    onDownloadChanged(download.chapterItem.id, download)
                    updateDownloadQueue(download)
                }
        }
    }

    private fun observeDownloaderStatus() {
        scope.launchIO {
            combine(
                    preferences.downloadOnlyOverUnmetered().changes().distinctUntilChanged(),
                    downloadManager.isDownloaderRunning,
                    downloadManager.networkStateFlow(),
                ) { downloadOnlyOverWifi, downloadRunning, networkStateFlow ->
                    Triple(downloadOnlyOverWifi, downloadRunning, networkStateFlow)
                }
                .collectLatest { results ->
                    val result =
                        if (!results.third.isUnmetered && results.first) {
                            DownloaderStatus.NetworkPaused
                        } else if (results.second) {
                            DownloaderStatus.Running
                        } else {
                            DownloaderStatus.Paused
                        }
                    _state.update { it.copy(downloaderStatus = result) }
                }
        }
    }
}
