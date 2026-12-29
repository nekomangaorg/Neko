package org.nekomanga.presentation.screens.manga

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.nekomanga.domain.details.ChapterSwipeAction
import org.nekomanga.presentation.components.ChapterRow
import org.nekomanga.presentation.components.ChapterRowUiModel
import org.nekomanga.presentation.components.ChapterUiAction
import org.nekomanga.presentation.components.listcard.ExpressiveListCard
import org.nekomanga.presentation.components.listcard.ListCardType
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.theme.Size

@Composable
fun MangaChapterListItem(
    index: Int,
    chapter: ChapterRowUiModel,
    count: Int,
    themeColorState: ThemeColorState,
    shouldHideChapterTitles: Boolean,
    onAction: (ChapterUiAction) -> Unit,
    swipeRightAction: ChapterSwipeAction,
    swipeLeftAction: ChapterSwipeAction,
) {
    val listCardType =
        when {
            index == 0 && count > 1 -> ListCardType.Top
            index == count - 1 && count > 1 -> ListCardType.Bottom
            count == 1 -> ListCardType.Single
            else -> ListCardType.Center
        }

    ExpressiveListCard(
        modifier = Modifier.padding(horizontal = Size.small),
        listCardType = listCardType,
        themeColorState = themeColorState,
    ) {
        ChapterRow(
            model = chapter,
            themeColor = themeColorState,
            shouldHideChapterTitles = shouldHideChapterTitles,
            onAction = onAction,
            swipeRightAction = swipeRightAction,
            swipeLeftAction = swipeLeftAction,
        )
    }
    if (listCardType != ListCardType.Bottom) {
        Spacer(modifier = Modifier.size(Size.tiny))
    }
}
