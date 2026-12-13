package org.nekomanga.presentation.screens.download

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.data.download.model.Download
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.download.DownloadItem
import org.nekomanga.presentation.screens.feed.MoveDownloadDirection

@Immutable
data class DownloadScreenUiModel(
    val sections: List<DownloadSectionUiModel> = emptyList(),
    val totalDownloadsCount: Int = 0,
)

@Immutable
data class DownloadSectionUiModel(
    val sourceName: String,
    val items: List<DownloadRowUiModel>,
)

@Immutable
data class DownloadRowUiModel(
    val chapterId: Long,
    val mangaId: Long,
    val mangaTitle: String,
    val chapterName: String,
    val displayState: DownloadDisplayState,
    val isFirst: Boolean,
    val isLast: Boolean,
)

@Immutable
sealed interface DownloadDisplayState {
    data object Queued : DownloadDisplayState

    data class Downloading(val progress: Float) : DownloadDisplayState

    data class Error(val message: String? = null) : DownloadDisplayState
}

sealed interface DownloadRowAction {
    data class MoveDownload(val chapterId: Long, val direction: MoveDownloadDirection) :
        DownloadRowAction

    data class MoveSeries(val mangaId: Long, val direction: MoveDownloadDirection) :
        DownloadRowAction

    data class CancelSeries(val mangaId: Long) : DownloadRowAction

    data class DeleteDownload(val chapterId: Long) : DownloadRowAction
}

/** Maps raw [DownloadItem] entries into pre-grouped immutable UI models. */
object DownloadUiModelMapper {

    fun map(downloads: List<DownloadItem>): DownloadScreenUiModel {
        if (downloads.isEmpty()) {
            return DownloadScreenUiModel()
        }

        val sections =
            downloads
                .groupBy { item ->
                    MergeType.getMergeTypeFromName(item.chapterItem.chapter.scanlator)
                        ?.scanlatorName ?: MdConstants.name
                }
                .map { (sourceName, groupItems) ->
                    DownloadSectionUiModel(
                        sourceName = sourceName,
                        items =
                            groupItems.mapIndexed { index, item ->
                                DownloadRowUiModel(
                                    chapterId = item.chapterItem.chapter.id,
                                    mangaId = item.mangaItem.id,
                                    mangaTitle = item.mangaItem.title,
                                    chapterName = item.chapterItem.chapter.name,
                                    displayState = item.toDisplayState(),
                                    isFirst = index == 0,
                                    isLast = index == groupItems.lastIndex,
                                )
                            },
                    )
                }

        return DownloadScreenUiModel(
            sections = sections,
            totalDownloadsCount = downloads.size,
        )
    }

    private fun DownloadItem.toDisplayState(): DownloadDisplayState {
        return when (chapterItem.downloadState) {
            Download.State.NOT_DOWNLOADED,
            Download.State.QUEUE -> DownloadDisplayState.Queued
            Download.State.ERROR -> DownloadDisplayState.Error()
            else ->
                DownloadDisplayState.Downloading(
                    progress = (chapterItem.downloadProgress.toFloat() / 100f).coerceIn(0f, 1f),
                )
        }
    }
}
