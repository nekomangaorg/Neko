package org.nekomanga.presentation.components

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.details.DownloadAction

/** UI-facing download state for a chapter row. */
enum class ChapterDownloadState {
    None,
    Queued,
    Downloading,
    Downloaded,
    Error,
}

/** Represents a scanlator or uploader entry that the user can block from the chapter menu. */
@Immutable
data class BlockableScanlator(
    val name: String,
    val type: MangaConstants.BlockType,
)

/**
 * Immutable presentation model for [ChapterRow].
 *
 * Pre-computes relative dates, formatted chapter numbers, scanlator segments, blockable groups, and
 * availability flags off the Compose UI thread to avoid per-frame allocations during list
 * scrolling.
 */
@Immutable
data class ChapterRowUiModel(
    val id: Long,
    val name: String,
    val chapterNumber: Double,
    val formattedChapterNumber: String = formatChapterNumber(chapterNumber),
    val relativeDate: String? = null,
    val pagesLeftText: UiText? = null,
    val scanlatorSegments: List<String> = emptyList(),
    val blockableScanlators: List<BlockableScanlator> = emptyList(),
    val language: String = "",
    val isRead: Boolean = false,
    val isBookmarked: Boolean = false,
    val isLocal: Boolean = false,
    val isMerged: Boolean = false,
    val isUnsupportedGroup: Boolean = false,
    val isUnavailable: Boolean = false,
    val downloadProgress: Int = 0,
    val downloadState: ChapterDownloadState = ChapterDownloadState.None,
) {
    val isDownloaded: Boolean
        get() = downloadState == ChapterDownloadState.Downloaded

    val isLocked: Boolean
        get() = (isUnavailable && !isLocal) || isUnsupportedGroup
}

/** User interactions emitted by [ChapterRow]. */
sealed interface ChapterUiAction {
    data class Open(val chapterId: Long) : ChapterUiAction

    data class Bookmark(val chapterId: Long, val bookmarked: Boolean) : ChapterUiAction

    data class MarkRead(val chapterId: Long, val read: Boolean) : ChapterUiAction

    data class Download(val chapterId: Long, val action: DownloadAction) : ChapterUiAction

    data class OpenInBrowser(val chapterId: Long) : ChapterUiAction

    data class OpenComment(val chapterId: Long) : ChapterUiAction

    data class BlockScanlator(val type: MangaConstants.BlockType, val scanlator: String) :
        ChapterUiAction

    data class MarkPrevious(val chapterId: Long, val read: Boolean) : ChapterUiAction
}

/** Maps domain [ChapterItem] instances into immutable [ChapterRowUiModel] instances. */
object ChapterRowUiModelMapper {
    fun map(item: ChapterItem): ChapterRowUiModel = item.toChapterRowUiModel()

    fun mapList(items: List<ChapterItem>): List<ChapterRowUiModel> = items.map {
        it.toChapterRowUiModel()
    }
}

/** Converts a [ChapterItem] to an immutable [ChapterRowUiModel]. */
fun ChapterItem.toChapterRowUiModel(): ChapterRowUiModel {
    val chapter = this.chapter
    val isLocal = chapter.isLocalSource()
    val isMerged = chapter.isMergedChapter()
    val chapterNumber = chapter.chapterNumber.toDouble()

    val pagesLeftText =
        if (!chapter.read && chapter.lastPageRead > 0) {
            if (chapter.pagesLeft > 0) {
                UiText.PluralsResource(
                    resourceId = R.plurals.pages_left,
                    count = chapter.pagesLeft,
                    chapter.pagesLeft,
                )
            } else {
                UiText.StringResource(
                    resourceId = R.string.page_,
                    chapter.lastPageRead + 1,
                )
            }
        } else {
            null
        }

    val scanlatorSegments = buildList {
        if (chapter.scanlator.isNotBlank()) {
            if (chapter.scanlator == Constants.NO_GROUP && chapter.uploader.isNotBlank()) {
                add(chapter.uploader)
            }
            add(chapter.scanlator)
            if (isMerged && chapter.uploader.isNotBlank()) {
                add(chapter.uploader)
            }
        }
    }

    val scanlators = ChapterUtil.getScanlators(chapter.scanlator)
    // The unsupported official groups list only applies to MangaDex chapters.
    val isUnsupportedGroup =
        !isMerged && scanlators.any { MdConstants.UnsupportedOfficialGroupList.contains(it) }

    val blockableScanlators = scanlators.mapNotNull { rawName ->
        if (rawName == Constants.NO_GROUP) {
            chapter.uploader
                .takeIf { it.isNotBlank() }
                ?.let {
                    BlockableScanlator(name = it, type = MangaConstants.BlockType.Uploader)
                }
        } else {
            val type =
                if (chapter.uploader.isNotBlank() && rawName == chapter.uploader) {
                    MangaConstants.BlockType.Uploader
                } else {
                    MangaConstants.BlockType.Group
                }
            BlockableScanlator(name = rawName, type = type)
        }
    }

    return ChapterRowUiModel(
        id = chapter.id,
        name = chapter.name,
        chapterNumber = chapterNumber,
        formattedChapterNumber = formatChapterNumber(chapterNumber),
        relativeDate = ChapterUtil.relativeDate(chapter.dateUpload),
        pagesLeftText = pagesLeftText,
        scanlatorSegments = scanlatorSegments,
        blockableScanlators = blockableScanlators,
        language = chapter.language,
        isRead = chapter.read,
        isBookmarked = chapter.bookmark,
        isLocal = isLocal,
        isMerged = isMerged,
        isUnsupportedGroup = isUnsupportedGroup,
        isUnavailable = chapter.isUnavailable,
        downloadProgress = downloadProgress,
        downloadState = downloadState.toChapterDownloadState(),
    )
}

private val chapterNumberFormat = ThreadLocal.withInitial {
    DecimalFormat("#.###", DecimalFormatSymbols().apply { decimalSeparator = '.' })
}

internal fun formatChapterNumber(chapterNumber: Double): String {
    return chapterNumberFormat.get()!!.format(chapterNumber)
}

internal fun Download.State.toChapterDownloadState(): ChapterDownloadState =
    when (this) {
        Download.State.NOT_DOWNLOADED -> ChapterDownloadState.None
        Download.State.QUEUE -> ChapterDownloadState.Queued
        Download.State.DOWNLOADING -> ChapterDownloadState.Downloading
        Download.State.DOWNLOADED -> ChapterDownloadState.Downloaded
        Download.State.ERROR -> ChapterDownloadState.Error
    }

internal fun ChapterDownloadState.toLegacyDownloadState(): Download.State =
    when (this) {
        ChapterDownloadState.None -> Download.State.NOT_DOWNLOADED
        ChapterDownloadState.Queued -> Download.State.QUEUE
        ChapterDownloadState.Downloading -> Download.State.DOWNLOADING
        ChapterDownloadState.Downloaded -> Download.State.DOWNLOADED
        ChapterDownloadState.Error -> Download.State.ERROR
    }
