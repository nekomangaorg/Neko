package org.nekomanga.presentation.screens.reader.viewer

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp
import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.ui.reader.model.ChapterNavTarget
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.viewer.ViewerNavigation
import org.nekomanga.presentation.theme.Size

/** Immutable UI configuration state for [ComposeWebtoonViewer]. */
@Immutable
data class WebtoonViewerConfigUiModel(
    val initialIndex: Int = 0,
    val activeChapterId: Long? = null,
    val backgroundColor: Color = Color.Transparent,
    val colorFilter: ColorFilter? = null,
    val contentPadding: PaddingValues = PaddingValues(bottom = Size.none),
    val sidePadding: Dp = Size.none,
    val sidePaddingPercent: Float = 0f,
    val hasGaps: Boolean = true,
    val enableZoomOut: Boolean = false,
    val animatedTransitions: Boolean = true,
    val doubleTapAnimDuration: Int = 300,
    val longTapEnabled: Boolean = true,
    val menuVisible: Boolean = false,
    val cropBorders: Boolean = false,
    val splitDoublePages: Boolean = false,
    val invertDoublePages: Boolean = false,
    val navigator: ViewerNavigation,
    val onToggleMenu: () -> Unit = {},
    val onRetryTransition: (ReaderChapter) -> Unit = {},
    val preloadPageAmount: Int = 4,
    val onNavigateToChapter: ((Chapter, ChapterNavTarget) -> Unit)? = null,
    val onRequestPreloadChapter: ((ReaderChapter) -> Unit)? = null,
    val onNavigateAdjacentChapter: ((forward: Boolean) -> Unit)? = null,
) {

    /**
     * How a double page is split, or null if it stays whole. The gap between the halves is the same
     * as the gap between the pages.
     */
    val doublePageSplit: DoublePageSplit?
        get() =
            if (splitDoublePages) {
                DoublePageSplit(
                    rightHalfOnTop = invertDoublePages,
                    gap = if (hasGaps) Size.medium else Size.none,
                )
            } else {
                null
            }
}
