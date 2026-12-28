package org.nekomanga.presentation.screens.manga

import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.HotelClass
import androidx.compose.material.icons.outlined._18UpRating
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import com.google.accompanist.drawablepainter.rememberDrawablePainter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.utils.MdLang
import java.text.NumberFormat
import java.util.Locale
import jp.wasabeef.gap.Gap
import kotlin.math.roundToInt
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.domain.manga.Stats
import org.nekomanga.presentation.components.NekoColors
import org.nekomanga.presentation.components.NoRippleText
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.dropdown.SimpleDropDownItem
import org.nekomanga.presentation.components.dropdown.SimpleDropdownMenu
import org.nekomanga.presentation.components.icons.MergeCheckIcon
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

@Composable
fun InformationBlock(
    themeColorState: ThemeColorState,
    // 1. API Simplified: Pass values directly instead of lambda providers.
    title: String,
    author: String,
    artist: String,
    stats: Stats?,
    langFlag: String?,
    status: Int,
    year: Int? = null,
    lastChapter: Pair<Int?, Int?>,
    isPornographic: Boolean,
    missingChapters: String?,
    estimatedMissingChapters: String?,
    isExpanded: Boolean,
    showMergedIcon: Boolean,
    modifier: Modifier = Modifier,
    titleLongClick: (String) -> Unit = {},
    creatorCopyClick: (String) -> Unit = {},
    creatorSearchClick: (String) -> Unit = {},
) {
    val highAlpha =
        MaterialTheme.colorScheme.onSurface.copy(alpha = NekoColors.highAlphaLowContrast)
    val mediumAlpha =
        MaterialTheme.colorScheme.onSurface.copy(alpha = NekoColors.mediumAlphaLowContrast)

    val creatorText =
        remember(author, artist) {
            if (author.trim() == artist.trim()) {
                author.trim()
            } else {
                listOfNotNull(
                        author.trim().takeIf { it.isNotBlank() },
                        artist.trim().takeIf { it.isNotBlank() },
                    )
                    .joinToString(Constants.SEPARATOR)
            }
        }

    val statusString =
        if (status != 0) {
            val statusRes =
                when (status) {
                    SManga.ONGOING -> R.string.ongoing
                    SManga.COMPLETED -> R.string.completed
                    SManga.LICENSED -> R.string.licensed
                    SManga.PUBLICATION_COMPLETE -> R.string.publication_complete
                    SManga.HIATUS -> R.string.hiatus
                    SManga.CANCELLED -> R.string.cancelled
                    else -> R.string.unknown
                }
            stringResource(statusRes)
        } else {
            null
        }

    val finalSummary =
        remember(lastChapter) { formatFinalSummary(lastChapter.first, lastChapter.second) }
    val finalText = finalSummary?.let { stringResource(id = R.string.final_status_label, it) }

    val statusText =
        remember(statusString, year, lastChapter, finalText) {
            formatStatusLine(
                statusString = statusString,
                year = year,
                lastVolume = lastChapter.first,
                lastChapter = lastChapter.second,
                finalFormatter = { finalText ?: it },
            )
        }

    val formattedYearAccessibility =
        if (year != null && year > 0) {
            stringResource(id = R.string.publication_year_accessibility, year)
        } else {
            null
        }

    val statusContentDescription =
        remember(statusString, year, lastChapter, formattedYearAccessibility, finalText) {
            formattedYearAccessibility?.let { yearLabel ->
                formatStatusLine(
                    statusString = statusString,
                    year = year,
                    lastVolume = lastChapter.first,
                    lastChapter = lastChapter.second,
                    yearFormatter = { yearLabel },
                    finalFormatter = { finalText ?: it },
                )
            }
        }

    Column(modifier = modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = Size.small)) {
        if (title.isNotEmpty()) {
            NoRippleText(
                text = title,
                maxLines = if (isExpanded) Int.MAX_VALUE else 4,
                onLongClick = { titleLongClick(title) },
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
                color = highAlpha,
            )
        }

        if (creatorText.isNotEmpty()) {
            var creatorExpanded by remember { mutableStateOf(false) }
            Gap(Size.tiny)
            NoRippleText(
                text = creatorText,
                onClick = { creatorExpanded = !creatorExpanded },
                maxLines = if (isExpanded) 5 else 2,
                style = MaterialTheme.typography.bodyLarge,
                color = mediumAlpha,
            )
            CreatorDropdown(
                expanded = creatorExpanded,
                onDismiss = { creatorExpanded = false },
                themeColorState = themeColorState,
                creatorText = creatorText,
                onCopy = { creator ->
                    creatorExpanded = false
                    creatorCopyClick(creator)
                },
                onSearch = { creator ->
                    creatorExpanded = false
                    creatorSearchClick(creator)
                },
            )
        }

        if (statusText.isNotEmpty()) {
            Gap(Size.tiny)
            Text(
                text = statusText,
                modifier =
                    if (statusContentDescription != null) {
                        Modifier.semantics { contentDescription = statusContentDescription }
                    } else {
                        Modifier
                    },
                style = MaterialTheme.typography.bodyLarge,
                color = mediumAlpha,
            )
        }

        // Stats are grouped into a FlowRow for responsiveness.
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = Size.tiny),
            horizontalArrangement = Arrangement.spacedBy(Size.small),
            verticalArrangement = Arrangement.spacedBy(Size.tiny),
        ) {
            langFlag?.let { LanguageFlag(langFlag = it) }

            if (isPornographic) {
                Icon(
                    imageVector = Icons.Outlined._18UpRating,
                    contentDescription = "Pornographic content",
                    tint = Color.Red,
                )
            }

            stats?.let {
                val numberFormat = remember { NumberFormat.getNumberInstance(Locale.US) }
                it.rating.toDoubleOrNull()?.let { rating ->
                    val formattedRating = ((rating * 100).roundToInt() / 100.0).toString()
                    StatItem(
                        text = formattedRating,
                        icon = Icons.Filled.HotelClass,
                        color = mediumAlpha,
                        contentDescription = stringResource(id = R.string.rating),
                    )
                }
                it.follows.toIntOrNull()?.let { follows ->
                    StatItem(
                        text = numberFormat.format(follows),
                        icon = Icons.Filled.Bookmarks,
                        color = mediumAlpha,
                        contentDescription = stringResource(id = R.string.bookmarked),
                    )
                }
                it.repliesCount.toIntOrNull()?.let { replies ->
                    StatItem(
                        text = numberFormat.format(replies),
                        icon = Icons.AutoMirrored.Filled.Comment,
                        color = mediumAlpha,
                        contentDescription = stringResource(id = R.string.comments),
                    )
                }
            }

            if (showMergedIcon) {
                StatItem(
                    text = "",
                    icon = MergeCheckIcon,
                    color = mediumAlpha,
                    contentDescription = stringResource(id = R.string.merged),
                )
            }
        }

        if (!missingChapters.isNullOrBlank()) {
            var showEstimatedMissingChapters by remember { mutableStateOf(false) }
            Gap(Size.tiny)
            NoRippleText(
                text = stringResource(id = R.string.missing_chapters, missingChapters),
                style = MaterialTheme.typography.bodyLarge,
                color = mediumAlpha,
                onClick = { showEstimatedMissingChapters = !showEstimatedMissingChapters },
            )
            AnimatedVisibility(
                visible = showEstimatedMissingChapters && !estimatedMissingChapters.isNullOrBlank(),
            ) {
                NoRippleText(
                    modifier = Modifier.padding(top = Size.tiny),
                    text = estimatedMissingChapters!!,
                    maxLines = 4,
                    style = MaterialTheme.typography.bodySmall,
                    color = mediumAlpha,
                )
            }
        }
    }
}

/** Formats the final volume and chapter numbers into a space-separated summary. */
internal fun formatFinalSummary(lastVolume: Int?, lastChapter: Int?): String? =
    listOfNotNull(lastVolume?.let { "Vol.$it" }, lastChapter?.let { "Ch.$it" })
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" ")

/** Formats the manga status, publication year, and final volume/chapter into a single line. */
internal fun formatStatusLine(
    statusString: String?,
    year: Int?,
    lastVolume: Int?,
    lastChapter: Int?,
    yearFormatter: (Int) -> String = Int::toString,
    finalFormatter: (String) -> String = { "Final: $it" },
): String {
    val statusLine = mutableListOf<String>()
    if (!statusString.isNullOrBlank()) {
        statusLine.add(statusString)
    }

    if (year != null && year > 0) {
        statusLine.add(yearFormatter(year))
    }

    formatFinalSummary(lastVolume, lastChapter)?.let { summary ->
        statusLine.add(finalFormatter(summary))
    }

    return statusLine.joinToString(Constants.SEPARATOR)
}

// 3. Reusable Components: `StatItem` reduces code duplication significantly.
@Composable
private fun StatItem(text: String, color: Color, icon: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        if (text.isNotBlank()) {
            Gap(Size.tiny)
            NoRippleText(text = text, style = MaterialTheme.typography.bodyLarge, color = color)
        }
    }
}

// Overloaded version for standard Material Icons
@Composable
private fun StatItem(
    text: String,
    icon: ImageVector,
    color: Color,
    contentDescription: String? = null,
) {
    StatItem(text = text, color = color) {
        Icon(imageVector = icon, contentDescription = contentDescription, tint = color)
    }
}

@Composable
private fun LanguageFlag(langFlag: String) {
    val context = LocalContext.current
    val mdLang = remember(langFlag) { MdLang.fromIsoCode(langFlag.lowercase(Locale.US)) }
    if (mdLang?.iconResId != null) {
        Image(
            painter =
                rememberDrawablePainter(
                    drawable = AppCompatResources.getDrawable(context, mdLang.iconResId),
                ),
            modifier = Modifier.height(Size.large).clip(RoundedCornerShape(Size.tiny)),
            contentDescription = mdLang.prettyPrint,
        )
    }
}

@Composable
private fun CreatorDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    themeColorState: ThemeColorState,
    creatorText: String,
    onCopy: (String) -> Unit,
    onSearch: (String) -> Unit,
) {
    val creators =
        remember(creatorText) { creatorText.split(Constants.SEPARATOR).map { it.trim() } }
    SimpleDropdownMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        themeColorState = themeColorState,
        dropDownItems =
            creators
                .map { individualCreator ->
                    SimpleDropDownItem.Parent(
                        text = UiText.String(individualCreator),
                        children =
                            listOf(
                                SimpleDropDownItem.Action(
                                    text = UiText.StringResource(R.string.copy),
                                    onClick = { onCopy(individualCreator) },
                                ),
                                SimpleDropDownItem.Action(
                                    text = UiText.StringResource(R.string.search),
                                    onClick = { onSearch(individualCreator) },
                                ),
                            ),
                    )
                }
                .toList(),
    )
}

@Preview
@Composable
private fun InformationBlockWithoutYearPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        InformationBlock(
            themeColorState = defaultThemeColorState(),
            title = "Sample Manga Title",
            author = "Author Name",
            artist = "Artist Name",
            stats = Stats(rating = "8.75", follows = "12345", repliesCount = "42"),
            langFlag = "ja",
            status = SManga.COMPLETED,
            year = null,
            lastChapter = 12 to 105,
            isPornographic = false,
            missingChapters = null,
            estimatedMissingChapters = null,
            isExpanded = false,
            showMergedIcon = false,
        )
    }
}

@Preview
@Composable
private fun InformationBlockWithYearPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        InformationBlock(
            themeColorState = defaultThemeColorState(),
            title = "Sample Manga Title",
            author = "Author Name",
            artist = "Artist Name",
            stats = Stats(rating = "8.75", follows = "12345", repliesCount = "42"),
            langFlag = "ja",
            status = SManga.COMPLETED,
            year = 2019,
            lastChapter = 12 to 105,
            isPornographic = false,
            missingChapters = null,
            estimatedMissingChapters = null,
            isExpanded = false,
            showMergedIcon = false,
        )
    }
}

@Preview
@Composable
private fun InformationBlockYearOnlyPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        InformationBlock(
            themeColorState = defaultThemeColorState(),
            title = "Sample Manga Title",
            author = "Author Name",
            artist = "Author Name",
            stats = null,
            langFlag = "ja",
            status = SManga.UNKNOWN,
            year = 2019,
            lastChapter = null to null,
            isPornographic = false,
            missingChapters = null,
            estimatedMissingChapters = null,
            isExpanded = false,
            showMergedIcon = false,
        )
    }
}
