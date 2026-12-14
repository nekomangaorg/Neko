package org.nekomanga.presentation.components.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zedlabs.pastelplaceholder.Pastel
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.theme.Shapes
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

@Composable
fun ArtworkSheet(
    uiModel: ArtworkSheetUiModel,
    themeColorState: ThemeColorState,
    onAction: (ArtworkSheetAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(
        LocalRippleConfiguration provides themeColorState.rippleConfiguration,
        LocalTextSelectionColors provides themeColorState.textSelectionColors,
    ) {
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        val (imageHeight, thumbnailSize, gradientHeight) =
            remember(screenHeight) {
                Triple(screenHeight * 0.7f, Size.squareCoverLarge, Size.squareCoverLarge / 2f)
            }

        BaseSheet(
            themeColor = themeColorState,
            maxSheetHeightPercentage = .9f,
        ) {
            val selectedArtwork = uiModel.selectedArtwork
            if (uiModel.artworks.isEmpty() || selectedArtwork == null) {
                Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.no_artwork_found),
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Text(
                    text = selectedArtwork.description,
                    modifier = Modifier.padding(horizontal = Size.small),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                )

                Box(
                    modifier =
                        modifier
                            .fillMaxWidth()
                            .padding(horizontal = Size.small)
                            .heightIn(imageHeight / 2, imageHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = selectedArtwork,
                        contentDescription = stringResource(R.string.artwork),
                        contentScale = ContentScale.Fit,
                    )
                }

                Column(verticalArrangement = Arrangement.Bottom) {
                    Gap(Size.tiny)
                    ActionButtons(
                        inLibrary = uiModel.isInLibrary,
                        themeColorState = themeColorState,
                        onSave = { onAction(ArtworkSheetAction.SaveArtwork(selectedArtwork.id)) },
                        onSet = { onAction(ArtworkSheetAction.SetAsCover(selectedArtwork.id)) },
                        onReset = { onAction(ArtworkSheetAction.ResetCover) },
                        onShare = { onAction(ArtworkSheetAction.ShareArtwork(selectedArtwork.id)) },
                    )
                    if (uiModel.artworks.size > 1) {
                        Gap(Size.small)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Size.tiny)) {
                            item { Gap(Size.tiny) }
                            items(uiModel.artworks, key = { it.id }) { artwork ->
                                ArtworkThumbnail(
                                    artwork = artwork,
                                    themeColorState = themeColorState,
                                    thumbnailSize = thumbnailSize,
                                    gradientHeight = gradientHeight,
                                    onClick = {
                                        onAction(ArtworkSheetAction.SelectArtwork(artwork.id))
                                    },
                                )
                            }
                            item { Gap(Size.tiny) }
                        }
                    }
                    Gap(Size.small)
                }
            }
        }
    }
}

@Composable
private fun ActionButtons(
    inLibrary: Boolean,
    themeColorState: ThemeColorState,
    onSave: () -> Unit,
    onSet: () -> Unit,
    onReset: () -> Unit,
    onShare: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Size.tiny),
        horizontalArrangement = Arrangement.spacedBy(Size.tiny),
    ) {
        ArtworkButton(
            text = stringResource(id = R.string.save),
            color = themeColorState.primaryColor,
            modifier = Modifier.weight(1f),
            onClick = onSave,
        )
        if (inLibrary) {
            ArtworkButton(
                text = stringResource(id = R.string.set),
                color = themeColorState.primaryColor,
                modifier = Modifier.weight(1f),
                onClick = onSet,
            )
            ArtworkButton(
                text = stringResource(id = R.string.reset),
                color = themeColorState.primaryColor,
                modifier = Modifier.weight(1f),
                onClick = onReset,
            )
        }
        ArtworkButton(
            text = stringResource(id = R.string.share),
            color = themeColorState.primaryColor,
            modifier = Modifier.weight(1f),
            onClick = onShare,
        )
    }
}

@Composable
private fun ArtworkButton(text: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier,
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = color,
                contentColor = MaterialTheme.colorScheme.surface,
            ),
    ) {
        Text(text = text)
    }
}

@Composable
private fun ArtworkThumbnail(
    artwork: ArtworkItemUiModel,
    themeColorState: ThemeColorState,
    thumbnailSize: Dp,
    gradientHeight: Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier.size(thumbnailSize)
                .clip(RoundedCornerShape(Shapes.coverRadius))
                .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = artwork,
            placeholder = ColorPainter(colorResource(Pastel.getColorLight())),
            contentDescription = stringResource(id = R.string.artwork),
            contentScale = ContentScale.Crop,
            modifier = Modifier.aspectRatio(1f / 1f),
        )
        if (artwork.isActive) {
            ActiveIndicator(themeColorState = themeColorState)
        }
        if (artwork.volume.isNotBlank()) {
            VolumeLabel(
                volume = artwork.volume,
                thumbnailSize = thumbnailSize,
                gradientHeight = gradientHeight,
            )
        }
    }
}

@Composable
private fun BoxScope.VolumeLabel(volume: String, thumbnailSize: Dp, gradientHeight: Dp) {
    Box(
        modifier =
            Modifier.align(Alignment.BottomCenter)
                .width(thumbnailSize)
                .height(gradientHeight)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, MaterialTheme.colorScheme.onSurface),
                    ),
                ),
    )
    Text(
        text = volume,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Size.tiny),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.surface,
    )
}

@Composable
private fun ActiveIndicator(themeColorState: ThemeColorState) {
    Box(
        modifier =
            Modifier.padding(Size.tiny)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface),
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            modifier = Modifier.padding(Size.tiny),
            contentDescription = null,
            tint = themeColorState.primaryColor,
        )
    }
}

@Preview
@Composable
private fun ArtworkSheetSingleCoverPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        val cover =
            ArtworkItemUiModel(
                id = "cover-1",
                mangaId = 1L,
                imageUrl = "cover-1",
                description = "Volume 1 Cover",
                volume = "Vol. 1",
                isActive = true,
                inLibrary = true,
            )
        ArtworkSheet(
            uiModel =
                ArtworkSheetUiModel(
                    selectedArtwork = cover,
                    artworks = listOf(cover),
                    isInLibrary = true,
                ),
            themeColorState = defaultThemeColorState(),
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun ArtworkSheetMultiCoverPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        val cover1 =
            ArtworkItemUiModel(
                id = "cover-1",
                mangaId = 1L,
                imageUrl = "cover-1",
                description = "Volume 1 Cover",
                volume = "Vol. 1",
                isActive = true,
                inLibrary = true,
            )
        val cover2 =
            ArtworkItemUiModel(
                id = "cover-2",
                mangaId = 1L,
                imageUrl = "cover-2",
                description = "Volume 2 Cover",
                volume = "Vol. 2",
                isActive = false,
                inLibrary = true,
            )
        ArtworkSheet(
            uiModel =
                ArtworkSheetUiModel(
                    selectedArtwork = cover2,
                    artworks = listOf(cover1, cover2),
                    isInLibrary = true,
                ),
            themeColorState = defaultThemeColorState(),
            onAction = {},
        )
    }
}

@Preview
@Composable
private fun ArtworkSheetEmptyPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        ArtworkSheet(
            uiModel = ArtworkSheetUiModel(),
            themeColorState = defaultThemeColorState(),
            onAction = {},
        )
    }
}
