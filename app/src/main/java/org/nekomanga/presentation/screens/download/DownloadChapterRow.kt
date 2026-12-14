package org.nekomanga.presentation.screens.download

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import me.saket.swipe.SwipeAction
import org.nekomanga.R
import org.nekomanga.presentation.components.ChapterSwipe
import org.nekomanga.presentation.components.NekoColors
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.dropdown.SimpleDropDownItem
import org.nekomanga.presentation.components.dropdown.SimpleDropdownMenu
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.screens.feed.MoveDownloadDirection
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

@Composable
fun DownloadChapterRow(
    model: DownloadRowUiModel,
    onAction: (DownloadRowAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val swipeAction =
        SwipeAction(
            icon = rememberVectorPainter(Icons.Filled.DeleteForever),
            background = MaterialTheme.colorScheme.secondary,
            onSwipe = { onAction(DownloadRowAction.DeleteDownload(model.chapterId)) },
        )

    ChapterSwipe(
        modifier = modifier.padding(vertical = Size.extraExtraTiny),
        startSwipeActions = listOf(swipeAction),
        endSwipeActions = listOf(swipeAction),
    ) {
        ChapterRow(model = model, onAction = onAction)
    }
}

@Composable
private fun ChapterRow(
    model: DownloadRowUiModel,
    onAction: (DownloadRowAction) -> Unit,
) {
    var dropdown by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(top = Size.small, bottom = Size.small),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier.align(Alignment.CenterVertically)
                    .padding(horizontal = Size.medium)
                    .fillMaxWidth(.9f),
            verticalArrangement = Arrangement.spacedBy(Size.tiny),
        ) {
            Text(
                text = model.mangaTitle,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
            Text(
                text = model.chapterName,
                style =
                    MaterialTheme.typography.bodyMedium.copy(
                        color =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = NekoColors.mediumAlphaLowContrast,
                            ),
                    ),
                maxLines = 1,
            )
            val strokeWidth = with(LocalDensity.current) { Size.tiny.toPx() }
            val stroke =
                remember(strokeWidth) { Stroke(width = strokeWidth, cap = StrokeCap.Round) }
            when (val displayState = model.displayState) {
                DownloadDisplayState.Queued -> {
                    LinearWavyProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondary,
                        progress = { 0f },
                        trackColor = MaterialTheme.colorScheme.surfaceColorAtElevation(Size.medium),
                        stroke = stroke,
                        trackStroke = stroke,
                    )
                }

                is DownloadDisplayState.Downloading -> {
                    val animatedProgress by
                        animateFloatAsState(
                            targetValue = displayState.progress,
                            animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
                            label = "downloadProgress",
                        )
                    LinearWavyProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondary,
                        progress = { animatedProgress },
                        trackColor = MaterialTheme.colorScheme.surfaceColorAtElevation(Size.medium),
                        stroke = stroke,
                        trackStroke = stroke,
                    )
                }

                is DownloadDisplayState.Error -> {
                    LinearWavyProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.error,
                        progress = { 0f },
                        trackColor = MaterialTheme.colorScheme.errorContainer,
                        stroke = stroke,
                        trackStroke = stroke,
                    )
                }
            }
        }
        IconButton(
            onClick = { dropdown = !dropdown },
            modifier = Modifier.padding(end = Size.medium),
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(id = R.string.options),
            )
            if (dropdown) {
                val dropDownItems =
                    remember(
                        model.chapterId,
                        model.mangaId,
                        model.isFirst,
                        model.isLast,
                        onAction,
                    ) {
                        buildDropDownItems(
                            chapterId = model.chapterId,
                            mangaId = model.mangaId,
                            isFirst = model.isFirst,
                            isLast = model.isLast,
                            onAction = onAction,
                        )
                    }
                SimpleDropdownMenu(
                    expanded = dropdown,
                    themeColorState = defaultThemeColorState(),
                    onDismiss = { dropdown = false },
                    dropDownItems = dropDownItems,
                )
            }
        }
    }
}

private fun buildDropDownItems(
    chapterId: Long,
    mangaId: Long,
    isFirst: Boolean,
    isLast: Boolean,
    onAction: (DownloadRowAction) -> Unit,
): List<SimpleDropDownItem> {
    return listOf(
        SimpleDropDownItem.Parent(
            text = UiText.StringResource(R.string.move_download),
            children =
                listOf(
                    SimpleDropDownItem.Action(
                        text = UiText.StringResource(R.string.to_top),
                        onClick = {
                            onAction(
                                DownloadRowAction.MoveDownload(
                                    chapterId = chapterId,
                                    direction = MoveDownloadDirection.Top,
                                ),
                            )
                        },
                        enabled = !isFirst,
                    ),
                    SimpleDropDownItem.Action(
                        text = UiText.StringResource(R.string.to_bottom),
                        onClick = {
                            onAction(
                                DownloadRowAction.MoveDownload(
                                    chapterId = chapterId,
                                    direction = MoveDownloadDirection.Bottom,
                                ),
                            )
                        },
                        enabled = !isLast,
                    ),
                ),
        ),
        SimpleDropDownItem.Parent(
            text = UiText.StringResource(R.string.move_series),
            children =
                listOf(
                    SimpleDropDownItem.Action(
                        text = UiText.StringResource(R.string.to_top),
                        onClick = {
                            onAction(
                                DownloadRowAction.MoveSeries(
                                    mangaId = mangaId,
                                    direction = MoveDownloadDirection.Top,
                                ),
                            )
                        },
                    ),
                    SimpleDropDownItem.Action(
                        text = UiText.StringResource(R.string.to_bottom),
                        onClick = {
                            onAction(
                                DownloadRowAction.MoveSeries(
                                    mangaId = mangaId,
                                    direction = MoveDownloadDirection.Bottom,
                                ),
                            )
                        },
                    ),
                ),
        ),
        SimpleDropDownItem.Action(
            text = UiText.StringResource(R.string.cancel_all_for_series),
            onClick = { onAction(DownloadRowAction.CancelSeries(mangaId = mangaId)) },
        ),
    )
}

@Preview
@Composable
private fun DownloadChapterRowQueuedPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        DownloadChapterRow(
            model =
                DownloadRowUiModel(
                    chapterId = 1L,
                    mangaId = 10L,
                    mangaTitle = "Frieren: Beyond Journey's End",
                    chapterName = "Ch. 120 - Queued Chapter",
                    displayState = DownloadDisplayState.Queued,
                    isFirst = true,
                    isLast = false,
                ),
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun DownloadChapterRowDownloadingPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        DownloadChapterRow(
            model =
                DownloadRowUiModel(
                    chapterId = 2L,
                    mangaId = 10L,
                    mangaTitle = "Frieren: Beyond Journey's End",
                    chapterName = "Ch. 121 - Downloading Chapter",
                    displayState = DownloadDisplayState.Downloading(progress = 0.65f),
                    isFirst = false,
                    isLast = false,
                ),
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun DownloadChapterRowErrorPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        DownloadChapterRow(
            model =
                DownloadRowUiModel(
                    chapterId = 3L,
                    mangaId = 10L,
                    mangaTitle = "Frieren: Beyond Journey's End",
                    chapterName = "Ch. 122 - Failed Chapter",
                    displayState = DownloadDisplayState.Error(),
                    isFirst = false,
                    isLast = true,
                ),
            onAction = {},
        )
    }
}
