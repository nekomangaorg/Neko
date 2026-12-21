package org.nekomanga.presentation.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import eu.kanade.tachiyomi.source.online.utils.MdLang
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import jp.wasabeef.gap.Gap
import me.saket.swipe.SwipeAction
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.presentation.components.dropdown.SimpleDropDownItem
import org.nekomanga.presentation.components.dropdown.SimpleDropdownMenu
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.extensions.conditional
import org.nekomanga.presentation.extensions.surfaceColorAtElevationCustomColor
import org.nekomanga.presentation.theme.Size

@Composable
fun ChapterRow(
    model: ChapterRowUiModel,
    themeColor: ThemeColorState,
    shouldHideChapterTitles: Boolean = false,
    swipeRightAction: MangaConstants.ChapterSwipeAction =
        MangaConstants.ChapterSwipeAction.ToggleBookmark,
    swipeLeftAction: MangaConstants.ChapterSwipeAction =
        MangaConstants.ChapterSwipeAction.ToggleRead,
    onAction: (ChapterUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalRippleConfiguration provides themeColor.rippleConfiguration) {
        val colorScheme = MaterialTheme.colorScheme
        val swipeActionBackgroundColor =
            remember(colorScheme, themeColor.primaryColor) {
                colorScheme.surfaceColorAtElevationCustomColor(
                    themeColor.primaryColor,
                    Size.small,
                )
            }

        val rightSwipeAction =
            chapterSwipeAction(
                action = swipeRightAction,
                model = model,
                themeColor = themeColor,
                background = swipeActionBackgroundColor,
                onAction = onAction,
            )
        val leftSwipeAction =
            chapterSwipeAction(
                action = swipeLeftAction,
                model = model,
                themeColor = themeColor,
                background = swipeActionBackgroundColor,
                onAction = onAction,
            )

        val startSwipeActions = remember(rightSwipeAction) { listOfNotNull(rightSwipeAction) }
        val endSwipeActions = remember(leftSwipeAction) { listOfNotNull(leftSwipeAction) }

        // The app theme forces LTR, so swiping right reveals the start actions.
        ChapterSwipe(
            startSwipeActions = startSwipeActions,
            endSwipeActions = endSwipeActions,
        ) {
            ChapterRowContent(
                model = model,
                themeColorState = themeColor,
                shouldHideChapterTitles = shouldHideChapterTitles,
                onAction = onAction,
                modifier = modifier,
            )
        }
    }
}

/** Swipe action for one side of the row, or null when that side should do nothing. */
@Composable
private fun chapterSwipeAction(
    action: MangaConstants.ChapterSwipeAction,
    model: ChapterRowUiModel,
    themeColor: ThemeColorState,
    background: Color,
    onAction: (ChapterUiAction) -> Unit,
): SwipeAction? {
    val (icon, textRes, onSwipe) =
        when (action) {
            MangaConstants.ChapterSwipeAction.Disabled -> return null
            MangaConstants.ChapterSwipeAction.ToggleRead -> {
                val (readIcon, readTextRes) =
                    if (model.isRead) Icons.Default.VisibilityOff to R.string.mark_as_unread
                    else Icons.Default.Visibility to R.string.mark_as_read
                Triple(readIcon, readTextRes) {
                    onAction(ChapterUiAction.MarkRead(chapterId = model.id, read = !model.isRead))
                }
            }
            MangaConstants.ChapterSwipeAction.ToggleBookmark -> {
                val (bookmarkIcon, bookmarkTextRes) =
                    if (model.isBookmarked) Icons.Default.BookmarkRemove to R.string.remove_bookmark
                    else Icons.Default.BookmarkAdd to R.string.add_bookmark
                Triple(bookmarkIcon, bookmarkTextRes) {
                    onAction(
                        ChapterUiAction.Bookmark(
                            chapterId = model.id,
                            bookmarked = !model.isBookmarked,
                        ),
                    )
                }
            }
            MangaConstants.ChapterSwipeAction.Download -> {
                when (model.downloadState) {
                    ChapterDownloadState.Downloaded ->
                        Triple(Icons.Default.Delete, R.string.remove) {
                            onAction(
                                ChapterUiAction.Download(
                                    chapterId = model.id,
                                    action = MangaConstants.DownloadAction.Remove,
                                ),
                            )
                        }
                    ChapterDownloadState.Queued,
                    ChapterDownloadState.Downloading,
                    ChapterDownloadState.Error ->
                        Triple(Icons.Default.Cancel, R.string.cancel) {
                            onAction(
                                ChapterUiAction.Download(
                                    chapterId = model.id,
                                    action = MangaConstants.DownloadAction.Cancel,
                                ),
                            )
                        }
                    ChapterDownloadState.None -> {
                        if (model.isLocked) return null
                        Triple(Icons.Default.Download, R.string.download) {
                            onAction(
                                ChapterUiAction.Download(
                                    chapterId = model.id,
                                    action = MangaConstants.DownloadAction.Download,
                                ),
                            )
                        }
                    }
                }
            }
        }

    return SwipeAction(
        icon = {
            SwipeIcon(
                icon = icon,
                text = stringResource(textRes),
                contentColor = themeColor.primaryColor,
            )
        },
        background = background,
        onSwipe = onSwipe,
    )
}

@Composable
private fun ChapterRowContent(
    model: ChapterRowUiModel,
    themeColorState: ThemeColorState,
    shouldHideChapterTitles: Boolean,
    onAction: (ChapterUiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDropdownExpanded by remember(model.id) { mutableStateOf(false) }

    val haptic = LocalHapticFeedback.current
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    val textColor =
        remember(model.isRead, onSurfaceColor) {
            if (model.isRead) onSurfaceColor.copy(alpha = NekoColors.disabledAlphaLowContrast)
            else onSurfaceColor
        }
    val secondaryTextColor =
        remember(model.isRead, onSurfaceColor) {
            if (model.isRead) onSurfaceColor.copy(alpha = NekoColors.disabledAlphaLowContrast)
            else onSurfaceColor.copy(alpha = NekoColors.mediumAlphaLowContrast)
        }

    if (isDropdownExpanded) {
        val dropdownItems =
            remember(model.id, model.isLocal, model.isMerged, model.blockableScanlators, onAction) {
                buildChapterDropdownItems(
                    chapterId = model.id,
                    isLocal = model.isLocal,
                    isMerged = model.isMerged,
                    blockableScanlators = model.blockableScanlators,
                    onAction = onAction,
                )
            }

        SimpleDropdownMenu(
            expanded = true,
            themeColorState = themeColorState,
            onDismiss = { isDropdownExpanded = false },
            dropDownItems = dropdownItems,
        )
    }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .conditional(isDropdownExpanded) {
                    background(themeColorState.rippleColor.copy(alpha = 0.2f))
                }
                .combinedClickable(
                    onClick = { onAction(ChapterUiAction.Open(model.id)) },
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        isDropdownExpanded = true
                    },
                    role = Role.Button,
                    onClickLabel = stringResource(id = R.string.start_reading),
                )
                .padding(start = Size.small, top = Size.small, bottom = Size.small),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            ChapterTitle(
                shouldHideChapterTitles = shouldHideChapterTitles,
                title = model.name,
                formattedChapterNumber = model.formattedChapterNumber,
                isBookmarked = model.isBookmarked,
                textColor = textColor,
                themeColor = themeColorState.primaryColor,
            )

            val resolvedPagesLeft = model.pagesLeftText?.asString()
            val subtitleText =
                remember(model.relativeDate, resolvedPagesLeft, model.scanlatorSegments) {
                    buildList {
                            model.relativeDate?.let(::add)
                            resolvedPagesLeft?.let(::add)
                            addAll(model.scanlatorSegments)
                        }
                        .joinToString(Constants.SEPARATOR)
                }

            ChapterSubtitle(
                subtitleText = subtitleText,
                language = model.language,
                textColor = secondaryTextColor,
            )
        }
        ChapterDownloadIndicator(
            isLocked = model.isLocked,
            downloadState = model.downloadState,
            downloadProgress = model.downloadProgress,
            onDownload = { action ->
                onAction(ChapterUiAction.Download(chapterId = model.id, action = action))
            },
            themeColorState = themeColorState,
        )
    }
}

@Composable
private fun ChapterTitle(
    shouldHideChapterTitles: Boolean,
    title: String,
    formattedChapterNumber: String,
    isBookmarked: Boolean,
    textColor: Color,
    themeColor: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (isBookmarked) {
            Icon(
                imageVector = Icons.Filled.Bookmark,
                contentDescription = null,
                modifier = Modifier.size(Size.medium),
                tint = themeColor,
            )
            Gap(Size.tiny)
        }
        Text(
            text =
                if (shouldHideChapterTitles)
                    stringResource(id = R.string.chapter_, formattedChapterNumber)
                else title,
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    color = textColor,
                    fontWeight = FontWeight.Medium,
                ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChapterSubtitle(subtitleText: String, language: String, textColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (language.isNotBlank()) {
            LanguageIcon(language = language, textColor = textColor)
        }
        Text(
            text = subtitleText,
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    color = textColor,
                    fontWeight = FontWeight.Medium,
                ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RowScope.LanguageIcon(language: String, textColor: Color) {
    if (language.equals(MdLang.ENGLISH.lang, true)) return

    val mdLang = remember(language) { MdLang.fromIsoCode(language) }

    if (mdLang?.iconResId != null) {
        Image(
            painter = painterResource(id = mdLang.iconResId),
            modifier = Modifier.height(Size.medium).clip(RoundedCornerShape(Size.tiny)),
            contentDescription = mdLang.prettyPrint,
        )
        Gap(Size.tiny)
    } else {
        Text(
            text = "$language?",
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    color = textColor,
                    fontWeight = FontWeight.Medium,
                ),
        )
        Gap(Size.tiny)
    }
}

@Composable
private fun ChapterDownloadIndicator(
    isLocked: Boolean,
    downloadState: ChapterDownloadState,
    downloadProgress: Int,
    onDownload: (MangaConstants.DownloadAction) -> Unit,
    themeColorState: ThemeColorState,
) {
    val isDownloaded = downloadState == ChapterDownloadState.Downloaded

    when {
        isLocked && !isDownloaded -> {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = stringResource(id = R.string.unavailable),
                modifier = Modifier.padding(Size.extraTiny).size(Size.extraLarge),
                tint = themeColorState.primaryColor,
            )
        }
        else -> {
            DownloadButton(
                themeColorState = themeColorState,
                modifier = Modifier,
                downloadState = downloadState.toLegacyDownloadState(),
                downloadProgress = downloadProgress,
                onClick = onDownload,
            )
        }
    }
}

private fun buildChapterDropdownItems(
    chapterId: Long,
    isLocal: Boolean,
    isMerged: Boolean,
    blockableScanlators: List<BlockableScanlator>,
    onAction: (ChapterUiAction) -> Unit,
): List<SimpleDropDownItem> {
    return buildList {
        if (!isLocal) {
            add(
                SimpleDropDownItem.Action(
                    text = UiText.StringResource(R.string.open_in_webview),
                    onClick = { onAction(ChapterUiAction.OpenInBrowser(chapterId)) },
                ),
            )
        }

        add(
            SimpleDropDownItem.Parent(
                text = UiText.StringResource(R.string.mark_previous_as),
                children =
                    listOf(
                        SimpleDropDownItem.Action(
                            text = UiText.StringResource(R.string.read),
                            onClick = {
                                onAction(
                                    ChapterUiAction.MarkPrevious(
                                        chapterId = chapterId,
                                        read = true,
                                    ),
                                )
                            },
                        ),
                        SimpleDropDownItem.Action(
                            text = UiText.StringResource(R.string.unread),
                            onClick = {
                                onAction(
                                    ChapterUiAction.MarkPrevious(
                                        chapterId = chapterId,
                                        read = false,
                                    ),
                                )
                            },
                        ),
                    ),
            ),
        )

        if (blockableScanlators.isNotEmpty() && !isLocal) {
            add(
                SimpleDropDownItem.Parent(
                    text = UiText.StringResource(R.string.block_scanlator),
                    children =
                        blockableScanlators.map { scanlator ->
                            SimpleDropDownItem.Action(
                                text = UiText.String(scanlator.name),
                                onClick = {
                                    onAction(
                                        ChapterUiAction.BlockScanlator(
                                            type = scanlator.type,
                                            scanlator = scanlator.name,
                                        ),
                                    )
                                },
                            )
                        },
                ),
            )
        }

        if (!isMerged && !isLocal) {
            add(
                SimpleDropDownItem.Action(
                    text = UiText.StringResource(R.string.comments),
                    onClick = { onAction(ChapterUiAction.OpenComment(chapterId)) },
                ),
            )
        }
    }
}

@Composable
private fun SwipeIcon(icon: ImageVector, text: String, contentColor: Color) {
    Box(Modifier.padding(horizontal = Size.medium)) {
        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = contentColor)
            Text(text = text, textAlign = TextAlign.Center, color = contentColor)
        }
    }
}
