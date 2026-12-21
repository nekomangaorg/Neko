package org.nekomanga.presentation.components.sheets

import Header
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedSuggestionChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.zedlabs.pastelplaceholder.Pastel
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.source.online.utils.MdLang
import jp.wasabeef.gap.Gap
import org.nekomanga.R
import org.nekomanga.domain.manga.MergeArtwork
import org.nekomanga.presentation.components.NekoColors
import org.nekomanga.presentation.components.SearchFooter
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.components.theme.defaultThemeColorState
import org.nekomanga.presentation.extensions.conditional
import org.nekomanga.presentation.theme.Shapes
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.ThemeConfig
import org.nekomanga.presentation.theme.ThemeConfigProvider
import org.nekomanga.presentation.theme.ThemedPreviews

@Composable
fun MergeSheet(
    themeColorState: ThemeColorState,
    uiState: MergeSheetUiState,
    onOpenUrl: (url: String, title: String) -> Unit,
    onRemoveMerge: (MergedItemUiModel) -> Unit,
    onSearch: (query: String, mergeType: MergeType) -> Unit,
    onAddMerge: (MergeSearchItemUiModel) -> Unit,
    onClearSearch: () -> Unit = {},
) {
    var addingMergeSource by rememberSaveable { mutableStateOf(false) }
    var selectedMergeTypeId: Int? by rememberSaveable { mutableStateOf(null) }
    val selectedSource =
        remember(selectedMergeTypeId, uiState.availableSources) {
            selectedMergeTypeId?.let { id ->
                uiState.availableSources.firstOrNull { it.mergeType.id == id && it.isAvailable }
            }
        }

    DisposableEffect(Unit) { onDispose { onClearSearch() } }

    MergeSheetContent(
        themeColorState = themeColorState,
        uiState = uiState,
        addingMergeSource = addingMergeSource,
        selectedSource = selectedSource,
        onAddSourceClick = { addingMergeSource = true },
        onSelectSource = { source ->
            if (source == null) {
                selectedMergeTypeId = null
                onClearSearch()
            } else {
                selectedMergeTypeId = source.mergeType.id
            }
        },
        onBackClick = {
            if (selectedMergeTypeId != null) {
                selectedMergeTypeId = null
                onClearSearch()
            } else {
                addingMergeSource = false
            }
        },
        onOpenUrl = onOpenUrl,
        onRemoveMerge = onRemoveMerge,
        onSearch = onSearch,
        onAddMerge = onAddMerge,
    )
}

@Composable
private fun MergeSheetContent(
    themeColorState: ThemeColorState,
    uiState: MergeSheetUiState,
    addingMergeSource: Boolean,
    selectedSource: MergeSourceUiModel?,
    onAddSourceClick: () -> Unit,
    onSelectSource: (MergeSourceUiModel?) -> Unit,
    onBackClick: () -> Unit,
    onOpenUrl: (url: String, title: String) -> Unit,
    onRemoveMerge: (MergedItemUiModel) -> Unit,
    onSearch: (query: String, mergeType: MergeType) -> Unit,
    onAddMerge: (MergeSearchItemUiModel) -> Unit,
) {
    if (addingMergeSource || !uiState.isMerged) {
        MergeSelectionSheet(
            themeColorState = themeColorState,
            uiState = uiState,
            addingMergeSource = addingMergeSource,
            selectedSource = selectedSource,
            onSelectSource = onSelectSource,
            onBackClick = onBackClick,
            onOpenUrl = onOpenUrl,
            onSearch = onSearch,
            onAddMerge = onAddMerge,
        )
    } else {
        val hasAvailableSources =
            remember(uiState.availableSources) {
                !uiState.availableSources.none { it.isAvailable }
            }

        BaseSheet(themeColor = themeColorState) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Size.small),
            ) {
                uiState.mergedItems.forEach { mergedItem ->
                    MergedItem(
                        themeColorState = themeColorState,
                        mergedItem = mergedItem,
                        onOpenWebView = {
                            if (mergedItem.webUrl.isNotBlank()) {
                                onOpenUrl(mergedItem.webUrl, mergedItem.title)
                            }
                        },
                        onRemove = { onRemoveMerge(mergedItem) },
                    )
                }

                if (hasAvailableSources) {
                    AddMergedSourceItem(
                        themeColorState = themeColorState,
                        onClick = onAddSourceClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun MergeSelectionSheet(
    themeColorState: ThemeColorState,
    uiState: MergeSheetUiState,
    addingMergeSource: Boolean,
    selectedSource: MergeSourceUiModel?,
    onSelectSource: (MergeSourceUiModel?) -> Unit,
    onBackClick: () -> Unit,
    onOpenUrl: (url: String, title: String) -> Unit,
    onSearch: (query: String, mergeType: MergeType) -> Unit,
    onAddMerge: (MergeSearchItemUiModel) -> Unit,
) {
    BaseSheet(themeColor = themeColorState) {
        if (selectedSource == null) {
            if (addingMergeSource) {
                Header(stringResource(id = R.string.add_merge_source), onBackClick)
            }

            val hasAvailableSources =
                remember(uiState.availableSources) {
                    !uiState.availableSources.none { it.isAvailable }
                }

            if (!hasAvailableSources) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Size.large),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(id = R.string.no_results_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Size.medium),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    uiState.availableSources.forEach { source ->
                        if (source.isAvailable) {
                            MergeLogo(
                                icon = source.icon,
                                title = source.name,
                                onClick = { onSelectSource(source) },
                                onLongClick = {
                                    if (source.homeUrl.isNotBlank()) {
                                        onOpenUrl(source.homeUrl, source.scanlatorName)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        } else {
            val selectedMergeType = selectedSource.mergeType
            var searchTitle by
                rememberSaveable(selectedMergeType.id) { mutableStateOf(uiState.title) }

            LaunchedEffect(key1 = selectedMergeType) {
                onSearch(searchTitle, selectedMergeType)
            }

            val maxLazyHeight = LocalConfiguration.current.screenHeightDp.dp * 0.5f

            Header(stringResource(id = R.string.select_an_entry), { onSelectSource(null) })
            Box(
                modifier = Modifier.fillMaxWidth().requiredHeightIn(Size.none, maxLazyHeight),
            ) {
                val results = uiState.searchResults
                if (results is MergeSheetSearchResult.Success) {
                    SuccessResults(
                        searchItems = results.items,
                        onItemClick = onAddMerge,
                        onItemLongClick = { item ->
                            if (item.webUrl.isNotBlank()) {
                                onOpenUrl(item.webUrl, item.title)
                            }
                        },
                    )
                }
                NonSuccessResultsAndChips(
                    themeColorState = themeColorState,
                    searchResults = results,
                    title = uiState.title,
                    altTitles = uiState.altTitles,
                    chipClick = { chipText ->
                        searchTitle = chipText
                        onSearch(chipText, selectedMergeType)
                    },
                )
            }

            SearchFooter(
                themeColorState = themeColorState,
                labelText = stringResource(id = R.string.title),
                title = searchTitle,
                textChanged = { searchTitle = it },
                search = { query -> onSearch(query, selectedMergeType) },
            )
        }
    }
}

@Composable
fun MergeLogo(
    icon: MergeSourceIcon,
    title: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    small: Boolean = false,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    .conditional(!small) { padding(Size.small) }
                    .clip(RoundedCornerShape(Shapes.coverRadius))
                    .conditional(small) { fillMaxHeight() },
        ) {
            val imageModifier =
                if (small) {
                    Modifier.size(Size.huge)
                } else {
                    Modifier.size(Size.squareCoverLarge - Size.small)
                }
            when (icon) {
                is MergeSourceIcon.Vector ->
                    Image(
                        imageVector = icon.imageVector,
                        contentDescription = title,
                        modifier = imageModifier,
                    )
                is MergeSourceIcon.Resource ->
                    if (icon.id != 0) {
                        Image(
                            painter = painterResource(id = icon.id),
                            contentDescription = title,
                            modifier = imageModifier,
                        )
                    }
            }
        }
        if (!small) Text(text = title, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun MergedItem(
    themeColorState: ThemeColorState,
    mergedItem: MergedItemUiModel,
    onOpenWebView: () -> Unit,
    onRemove: () -> Unit,
) {
    val logoIcon = mergedItem.mergeType.toIcon()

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
        Row(
            modifier = Modifier.fillMaxWidth().height(Size.extraExtraHuge),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Size.small),
        ) {
            MergeLogo(
                icon = logoIcon,
                title = mergedItem.sourceName.ifEmpty { mergedItem.mergeType.name },
                onClick = onOpenWebView,
                small = true,
            )
            Text(
                text = mergedItem.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).align(Alignment.CenterVertically),
            )
            IconButton(onClick = onRemove, modifier = Modifier.padding(end = Size.tiny)) {
                Icon(
                    imageVector = Icons.Default.Cancel,
                    contentDescription = stringResource(id = R.string.remove),
                    modifier = Modifier.size(Size.largePlus),
                    tint = themeColorState.primaryColor,
                )
            }
        }
    }
}

@Composable
fun AddMergedSourceItem(themeColorState: ThemeColorState, onClick: () -> Unit) {
    OutlinedCard(
        shape = MaterialTheme.shapes.medium,
        border =
            BorderStroke(
                Size.extraExtraTiny,
                MaterialTheme.colorScheme.onSurface.copy(
                    alpha = NekoColors.disabledAlphaLowContrast,
                ),
            ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = Size.small),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().height(Size.huge).clickable { onClick() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(id = R.string.add_merge_source),
                color = themeColorState.primaryColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SuccessResults(
    searchItems: List<MergeSearchItemUiModel>,
    onItemClick: (MergeSearchItemUiModel) -> Unit,
    onItemLongClick: (MergeSearchItemUiModel) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = Size.squareCoverLarge),
        modifier = Modifier.fillMaxWidth(),
        contentPadding =
            PaddingValues(
                top = Size.medium,
                bottom = Size.huge * 2,
                start = Size.small,
                end = Size.small,
            ),
        verticalArrangement = Arrangement.spacedBy(Size.small),
        horizontalArrangement = Arrangement.spacedBy(Size.small),
    ) {
        itemsIndexed(
            items = searchItems,
            key = { index, item -> "${item.mergeType.id}:${item.url}:$index" },
        ) { _, item ->
            Box(
                modifier =
                    Modifier.aspectRatio(3f / 4f)
                        .fillMaxWidth(.25f)
                        .clip(RoundedCornerShape(Shapes.coverRadius))
                        .combinedClickable(
                            onClick = { onItemClick(item) },
                            onLongClick = { onItemLongClick(item) },
                        ),
            ) {
                AsyncImage(
                    model =
                        ImageRequest.Builder(LocalContext.current)
                            .data(MergeArtwork(url = item.coverUrl, mergeType = item.mergeType))
                            .crossfade(true)
                            .build(),
                    placeholder = ColorPainter(colorResource(Pastel.getColorLight())),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth(),
                )
                val mdLang =
                    remember(item.language) {
                        item.language
                            ?.takeUnless { it.equals("en", ignoreCase = true) }
                            ?.let { MdLang.fromIsoCode(it) }
                    }
                if (mdLang != null && mdLang.iconResId != 0) {
                    Image(
                        painter = painterResource(id = mdLang.iconResId),
                        contentDescription = mdLang.prettyPrint,
                        modifier =
                            Modifier.align(Alignment.TopStart)
                                .padding(Size.tiny)
                                .height(Size.mediumLarge)
                                .clip(RoundedCornerShape(Size.tiny)),
                        contentScale = ContentScale.Crop,
                    )
                }
                Column(
                    Modifier.fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .background(
                            Brush.verticalGradient(
                                colors =
                                    listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.scrim.copy(alpha = .95f),
                                    ),
                            ),
                            shape =
                                RoundedCornerShape(
                                    bottomStart = Shapes.coverRadius,
                                    bottomEnd = Shapes.coverRadius,
                                ),
                        )
                        .padding(top = Size.tiny),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = item.title,
                        modifier = Modifier.padding(Size.tiny),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White,
                        style =
                            MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.NonSuccessResultsAndChips(
    themeColorState: ThemeColorState,
    searchResults: MergeSheetSearchResult,
    title: String,
    altTitles: List<String>,
    chipClick: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().align(Alignment.BottomStart),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Gap(Size.medium)
        when (searchResults) {
            is MergeSheetSearchResult.Loading ->
                CircularProgressIndicator(
                    color = themeColorState.primaryColor,
                    modifier = Modifier.size(Size.extraLarge),
                )

            is MergeSheetSearchResult.NoResult ->
                Text(text = stringResource(id = R.string.no_results_found))

            is MergeSheetSearchResult.Error -> Text(text = searchResults.errorMessage)
            is MergeSheetSearchResult.Initial,
            is MergeSheetSearchResult.Success -> Unit
        }
        Gap(Size.medium)
        if (altTitles.isNotEmpty()) {
            val partitioned =
                remember(title, altTitles) {
                    val allTitles =
                        (listOf(title) + altTitles.sorted()).filter { it.isNotBlank() }.distinct()
                    val (oddIndexed, evenIndexed) =
                        allTitles.withIndex().partition { it.index % 2 != 0 }
                    listOf(oddIndexed.map { it.value }, evenIndexed.map { it.value }).filter {
                        it.isNotEmpty()
                    }
                }

            partitioned.forEach { chunk ->
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Size.tiny),
                    contentPadding = PaddingValues(horizontal = Size.small),
                ) {
                    items(items = chunk, key = { it }) { item ->
                        ElevatedSuggestionChip(
                            onClick = { chipClick(item) },
                            label = {
                                Text(text = item, color = MaterialTheme.colorScheme.surface)
                            },
                            colors =
                                SuggestionChipDefaults.elevatedSuggestionChipColors(
                                    containerColor = themeColorState.primaryColor,
                                ),
                        )
                    }
                }
            }
        }
    }
}

private val previewSources =
    listOf(
        MergeSourceUiModel(
            mergeType = MergeType.Komga,
            homeUrl = "https://komga.example.org",
            isAvailable = true,
        ),
        MergeSourceUiModel(
            mergeType = MergeType.WeebCentral,
            homeUrl = MergeType.WeebCentral.baseUrl,
            isAvailable = true,
        ),
        MergeSourceUiModel(
            mergeType = MergeType.Toonily,
            homeUrl = MergeType.Toonily.baseUrl,
            isAvailable = true,
        ),
        MergeSourceUiModel(
            mergeType = MergeType.Comix,
            homeUrl = MergeType.Comix.baseUrl,
            isAvailable = true,
        ),
    )

@Preview
@Composable
private fun MergeSheetZeroMergedPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        MergeSheet(
            themeColorState = defaultThemeColorState(),
            uiState =
                MergeSheetUiState(
                    isMerged = false,
                    title = "Frieren: Beyond Journey's End",
                    altTitles = listOf("Sousou no Frieren"),
                    mergedItems = emptyList(),
                    availableSources = previewSources,
                ),
            onOpenUrl = { _, _ -> },
            onRemoveMerge = {},
            onSearch = { _, _ -> },
            onAddMerge = {},
        )
    }
}

@Preview
@Composable
private fun MergeSheetOneMergedPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        MergeSheet(
            themeColorState = defaultThemeColorState(),
            uiState =
                MergeSheetUiState(
                    isMerged = true,
                    title = "Frieren: Beyond Journey's End",
                    altTitles = listOf("Sousou no Frieren"),
                    mergedItems =
                        listOf(
                            MergedItemUiModel(
                                id = 1L,
                                mangaId = 10L,
                                title = "Frieren: Beyond Journey's End",
                                sourceName = MergeType.WeebCentral.name,
                                url = "/series/frieren",
                                webUrl = "https://weebcentral.com/series/frieren",
                                mergeType = MergeType.WeebCentral,
                            ),
                        ),
                    availableSources = previewSources,
                ),
            onOpenUrl = { _, _ -> },
            onRemoveMerge = {},
            onSearch = { _, _ -> },
            onAddMerge = {},
        )
    }
}

@Preview
@Composable
private fun MergeSheetMultipleMergedPreview(
    @PreviewParameter(ThemeConfigProvider::class) themeConfig: ThemeConfig,
) {
    ThemedPreviews(themeConfig) {
        MergeSheet(
            themeColorState = defaultThemeColorState(),
            uiState =
                MergeSheetUiState(
                    isMerged = true,
                    title = "Frieren: Beyond Journey's End",
                    altTitles = listOf("Sousou no Frieren"),
                    mergedItems =
                        listOf(
                            MergedItemUiModel(
                                id = 1L,
                                mangaId = 10L,
                                title = "Frieren: Beyond Journey's End",
                                sourceName = MergeType.Komga.name,
                                url = "/series/01HXYZ",
                                webUrl = "https://komga.example.org/series/01HXYZ",
                                mergeType = MergeType.Komga,
                            ),
                            MergedItemUiModel(
                                id = 2L,
                                mangaId = 10L,
                                title = "Sousou no Frieren (Official)",
                                sourceName = MergeType.WeebCentral.name,
                                url = "/series/frieren",
                                webUrl = "https://weebcentral.com/series/frieren",
                                mergeType = MergeType.WeebCentral,
                            ),
                            MergedItemUiModel(
                                id = 3L,
                                mangaId = 10L,
                                title = "Frieren - Comix Mirror",
                                sourceName = MergeType.Comix.name,
                                url = "/frieren",
                                webUrl = "https://comix.example.org/title/frieren",
                                mergeType = MergeType.Comix,
                            ),
                        ),
                    availableSources = previewSources,
                ),
            onOpenUrl = { _, _ -> },
            onRemoveMerge = {},
            onSearch = { _, _ -> },
            onAddMerge = {},
        )
    }
}
