package org.nekomanga.presentation.components.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import org.nekomanga.R
import org.nekomanga.presentation.components.Divider
import org.nekomanga.presentation.components.NekoColors
import org.nekomanga.presentation.components.VerticalDivider
import org.nekomanga.presentation.components.dialog.RemoveTrackingDialog
import org.nekomanga.presentation.components.dialog.TrackingChapterDialog
import org.nekomanga.presentation.components.dialog.TrackingScoreDialog
import org.nekomanga.presentation.components.dialog.TrackingStatusDialog
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.extensions.conditional
import org.nekomanga.presentation.theme.Shapes
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

@Composable
fun TrackingSheet(
    themeColor: ThemeColorState,
    uiState: TrackingSheetUiState,
    onAction: (TrackingUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    BaseSheet(themeColor = themeColor) {
        uiState.activeDialog?.let { dialog ->
            when (dialog) {
                is TrackingDialogUiState.Status -> {
                    TrackingStatusDialog(
                        themeColorState = themeColor,
                        currentStatusIndex = dialog.currentStatusIndex,
                        statusOptions = dialog.statusOptions,
                        onDismiss = { onAction(TrackingUiAction.DismissDialog) },
                        trackStatusChange = { statusIndex ->
                            onAction(
                                TrackingUiAction.UpdateStatus(
                                    serviceId = dialog.serviceId,
                                    statusIndex = statusIndex,
                                ),
                            )
                        },
                    )
                }

                is TrackingDialogUiState.Score -> {
                    TrackingScoreDialog(
                        themeColorState = themeColor,
                        currentScore = dialog.currentScore,
                        scoreList = dialog.scoreList,
                        onDismiss = { onAction(TrackingUiAction.DismissDialog) },
                        trackScoreChange = { scoreIndex ->
                            onAction(
                                TrackingUiAction.UpdateScore(
                                    serviceId = dialog.serviceId,
                                    scoreIndex = scoreIndex,
                                ),
                            )
                        },
                    )
                }

                is TrackingDialogUiState.Chapter -> {
                    TrackingChapterDialog(
                        themeColorState = themeColor,
                        currentChapter = dialog.currentChapter,
                        totalChapters = dialog.totalChapters,
                        onDismiss = { onAction(TrackingUiAction.DismissDialog) },
                        trackChapterChanged = { newChapter ->
                            onAction(
                                TrackingUiAction.UpdateChapter(
                                    serviceId = dialog.serviceId,
                                    newChapter = newChapter,
                                ),
                            )
                        },
                    )
                }

                is TrackingDialogUiState.Remove -> {
                    RemoveTrackingDialog(
                        themeColorState = themeColor,
                        name = stringResource(id = dialog.nameRes),
                        canRemoveFromTracker = dialog.canRemoveFromService,
                        onConfirm = { alsoRemoveFromTracker ->
                            onAction(
                                TrackingUiAction.RemoveTracking(
                                    serviceId = dialog.serviceId,
                                    alsoRemoveFromTracker = alsoRemoveFromTracker,
                                ),
                            )
                        },
                        onDismiss = { onAction(TrackingUiAction.DismissDialog) },
                    )
                }
            }
        }

        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(Size.small),
        ) {
            uiState.services.forEach { card ->
                key(card.serviceId) {
                    TrackingServiceCard(
                        themeColor = themeColor,
                        card = card,
                        onAction = onAction,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackingServiceCard(
    themeColor: ThemeColorState,
    card: TrackServiceCardUiModel,
    onAction: (TrackingUiAction) -> Unit,
) {
    OutlinedCard(
        shape = RoundedCornerShape(Shapes.sheetRadius),
        border =
            BorderStroke(
                Size.extraExtraTiny,
                MaterialTheme.colorScheme.onSurface.copy(
                    alpha = NekoColors.disabledAlphaLowContrast,
                ),
            ),
        modifier = Modifier.padding(horizontal = Size.small),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!card.isTracked) {
                NoTrack(
                    themeColor = themeColor,
                    card = card,
                    onLogoClick = { url, title -> onAction(TrackingUiAction.OpenLink(url, title)) },
                    searchTrackerClick = {
                        onAction(TrackingUiAction.SearchTracker(card.serviceId))
                    },
                )
            } else {
                TrackRowOne(
                    themeColor = themeColor,
                    card = card,
                    onLogoClick = { url, title -> onAction(TrackingUiAction.OpenLink(url, title)) },
                    searchTrackerClick = {
                        onAction(TrackingUiAction.SearchTracker(card.serviceId))
                    },
                    onRemoveClick = { onAction(TrackingUiAction.OpenRemoveDialog(card.serviceId)) },
                )
                Divider()
                TrackRowTwo(
                    card = card,
                    statusClick = { onAction(TrackingUiAction.OpenStatusDialog(card.serviceId)) },
                    scoreClick = { onAction(TrackingUiAction.OpenScoreDialog(card.serviceId)) },
                    chapterClick = { onAction(TrackingUiAction.OpenChapterDialog(card.serviceId)) },
                )
                if (card.supportsReadingDates) {
                    Divider()
                    TrackRowThree(
                        startDateText = card.startDateText,
                        finishDateText = card.finishDateText,
                        startDateClick = {
                            onAction(
                                TrackingUiAction.OpenDateSheet(
                                    serviceId = card.serviceId,
                                    isStartDate = true,
                                ),
                            )
                        },
                        finishDateClick = {
                            onAction(
                                TrackingUiAction.OpenDateSheet(
                                    serviceId = card.serviceId,
                                    isStartDate = false,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NoTrack(
    themeColor: ThemeColorState,
    card: TrackServiceCardUiModel,
    onLogoClick: (String, String) -> Unit,
    searchTrackerClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxSize().height(Size.huge).clickable { searchTrackerClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Logo(card = card, onClick = onLogoClick)
        Text(
            text = stringResource(id = R.string.add_tracking),
            color = themeColor.primaryColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TrackRowOne(
    themeColor: ThemeColorState,
    card: TrackServiceCardUiModel,
    onLogoClick: (String, String) -> Unit,
    searchTrackerClick: () -> Unit,
    onRemoveClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth().height(IntrinsicSize.Max).conditional(!card.isMdList) {
                clickable { searchTrackerClick() }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Logo(card = card, onClick = onLogoClick)
        if (!card.showRemoveButton) {
            Text(
                text = card.trackTitle,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Size.small),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = card.trackTitle,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(Size.small).fillMaxWidth(.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onRemoveClick) {
                Icon(
                    imageVector = Icons.Default.Cancel,
                    contentDescription = stringResource(id = R.string.remove),
                    modifier = Modifier.padding(end = Size.small).size(Size.large),
                    tint = themeColor.primaryColor,
                )
            }
        }
    }
}

@Composable
private fun TrackRowTwo(
    card: TrackServiceCardUiModel,
    statusClick: () -> Unit,
    scoreClick: () -> Unit,
    chapterClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackingBox(clickable = statusClick) {
            Text(
                text = card.statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        VerticalDivider()

        if (!card.isMdList) {
            TrackingBox(clickable = chapterClick) {
                val chapterText =
                    when {
                        (card.totalChapters > 0 && card.lastChapterRead == card.totalChapters) ||
                            card.isCompletedStatus -> stringResource(R.string.all_chapters_read)
                        card.totalChapters > 0 ->
                            stringResource(
                                R.string.chapter_x_of_y,
                                card.lastChapterRead,
                                card.totalChapters,
                            )
                        card.lastChapterRead > 0 ->
                            stringResource(R.string.chapter_, card.lastChapterRead.toString())
                        else -> stringResource(R.string.not_started)
                    }

                Text(
                    text = chapterText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            VerticalDivider()
        }

        TrackingBox(clickable = scoreClick) {
            if (!card.hasScore) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(id = R.string.score),
                        color =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = NekoColors.disabledAlphaHighContrast,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        modifier = Modifier.size(Size.smedium),
                        tint =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = NekoColors.disabledAlphaHighContrast,
                            ),
                    )
                }
            } else {
                Text(text = card.scoreText, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun TrackRowThree(
    startDateText: String?,
    finishDateText: String?,
    startDateClick: () -> Unit = {},
    finishDateClick: () -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackingBox(clickable = startDateClick) {
            val (startText, startColor) =
                if (startDateText != null) {
                    startDateText to MaterialTheme.colorScheme.onSurface
                } else {
                    stringResource(id = R.string.started_reading_date) to
                        MaterialTheme.colorScheme.onSurface.copy(
                            alpha = NekoColors.disabledAlphaHighContrast,
                        )
                }
            Text(text = startText, color = startColor, style = MaterialTheme.typography.bodyMedium)
        }

        VerticalDivider()

        TrackingBox(clickable = finishDateClick) {
            val (endText, endColor) =
                if (finishDateText != null) {
                    finishDateText to MaterialTheme.colorScheme.onSurface
                } else {
                    stringResource(id = R.string.finished_reading_date) to
                        MaterialTheme.colorScheme.onSurface.copy(
                            alpha = NekoColors.disabledAlphaHighContrast,
                        )
                }
            Text(text = endText, color = endColor, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Logo(card: TrackServiceCardUiModel, onClick: (String, String) -> Unit) {
    val trackingUrl = card.trackingUrl
    Box(
        modifier =
            Modifier.size(Size.extraHuge)
                .padding(start = Size.extraExtraTiny, top = Size.extraExtraTiny)
                .clip(RoundedCornerShape(topStart = 15.dp))
                .background(color = Color(card.logoColor))
                .conditional(card.isTracked && !trackingUrl.isNullOrBlank()) {
                    clickable { onClick(trackingUrl!!, card.trackTitle) }
                },
    ) {
        val logoVector = card.logoVector
        if (logoVector != null) {
            Image(
                imageVector = logoVector,
                contentDescription = stringResource(id = card.nameRes),
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (card.logoRes != 0) {
            Image(
                painter = painterResource(id = card.logoRes),
                contentDescription = stringResource(id = card.nameRes),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun RowScope.TrackingBox(clickable: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.weight(1f)
            .clickable { clickable() }
            .padding(horizontal = Size.small, vertical = Size.medium),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Preview
@Composable
private fun TrackingSheetPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        TrackingSheet(
            themeColor = defaultThemeColorState(),
            uiState =
                TrackingSheetUiState(
                    services =
                        listOf(
                            TrackServiceCardUiModel(
                                serviceId = 1,
                                nameRes = R.string.mdlist,
                                logoRes = 0,
                                logoColor = 0xFFFF6740.toInt(),
                                isTracked = true,
                                trackTitle = "Frieren: Beyond Journey's End",
                                trackingUrl = "https://mangadex.org/title/example",
                                isMdList = true,
                                showRemoveButton = false,
                                supportsReadingDates = false,
                                statusText = "Reading",
                                scoreText = "9",
                                hasScore = true,
                            ),
                            TrackServiceCardUiModel(
                                serviceId = 2,
                                nameRes = R.string.anilist,
                                logoRes = 0,
                                logoColor = 0xFF02A9FF.toInt(),
                                isTracked = true,
                                trackTitle = "Sousou no Frieren",
                                trackingUrl = "https://anilist.co/manga/118586",
                                isMdList = false,
                                showRemoveButton = true,
                                supportsReadingDates = true,
                                statusText = "Reading",
                                lastChapterRead = 120,
                                totalChapters = 135,
                                scoreText = "",
                                hasScore = false,
                                startDateText = "2024-01-15",
                                finishDateText = null,
                            ),
                            TrackServiceCardUiModel(
                                serviceId = 3,
                                nameRes = R.string.myanimelist,
                                logoRes = 0,
                                logoColor = 0xFF2E51A2.toInt(),
                                isTracked = false,
                                isMdList = false,
                                supportsReadingDates = true,
                            ),
                        ),
                ),
            onAction = {},
        )
    }
}
