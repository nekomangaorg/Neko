package org.nekomanga.presentation.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import eu.kanade.tachiyomi.source.online.utils.MdLang
import org.nekomanga.R
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.Themed
import org.nekomanga.presentation.theme.ThemedPreviews
import org.nekomanga.presentation.theme.withThemes

@Composable
private fun ChapterRowPreviewContent(model: ChapterRowUiModel) {
    val themeColorState = defaultThemeColorState()
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.padding(Size.medium)) {
        ChapterRow(
            model = model,
            themeColor = themeColorState,
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun ChapterRowPreview(
    @PreviewParameter(ChapterRowUiModelProvider::class) themedChapter: Themed<ChapterRowUiModel>,
) {
    ThemedPreviews(themedChapter.themeConfig) { ChapterRowPreviewContent(themedChapter.value) }
}

private class ChapterRowUiModelProvider : PreviewParameterProvider<Themed<ChapterRowUiModel>> {
    override val values: Sequence<Themed<ChapterRowUiModel>> =
        sequenceOf(
                // 1. Normal, Unread, English
                ChapterRowUiModel(
                    id = 1L,
                    name = "Chapter 1: The Beginning",
                    chapterNumber = 1.0,
                    relativeDate = "Today",
                    scanlatorSegments = listOf("ScanGroup A"),
                    language = MdLang.ENGLISH.lang,
                ),
                // 2. Read, Bookmarked, Japanese
                ChapterRowUiModel(
                    id = 2L,
                    name = "Chapter 2: The Middle",
                    chapterNumber = 2.0,
                    relativeDate = "Yesterday",
                    scanlatorSegments = listOf("ScanGroup B"),
                    language = MdLang.JAPANESE.lang,
                    isRead = true,
                    isBookmarked = true,
                ),
                // 3. Downloading, Progress 45%, Pages Left
                ChapterRowUiModel(
                    id = 3L,
                    name = "Chapter 3: The Climax",
                    chapterNumber = 3.0,
                    relativeDate = "2 days ago",
                    pagesLeftText = UiText.PluralsResource(R.plurals.pages_left, 5, 5),
                    scanlatorSegments = listOf("ScanGroup A"),
                    language = MdLang.ENGLISH.lang,
                    downloadState = ChapterDownloadState.Downloading,
                    downloadProgress = 45,
                ),
                // 4. Unavailable/Locked
                ChapterRowUiModel(
                    id = 4L,
                    name = "Chapter 4: The End",
                    chapterNumber = 4.0,
                    scanlatorSegments = listOf("Official Publisher"),
                    language = MdLang.ENGLISH.lang,
                    isUnavailable = true,
                ),
            )
            .withThemes()
}
