package org.nekomanga.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import eu.kanade.tachiyomi.ui.main.ObserveAsEvents
import eu.kanade.tachiyomi.ui.source.latest.DisplayNavigationEvent
import eu.kanade.tachiyomi.ui.source.latest.DisplayScreenState
import eu.kanade.tachiyomi.ui.source.latest.DisplayViewModel
import kotlinx.coroutines.launch
import org.nekomanga.R
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.manga.DisplayManga
import org.nekomanga.presentation.components.MangaGrid
import org.nekomanga.presentation.components.MangaList
import org.nekomanga.presentation.components.ResultList
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.scaffold.ChildScreenScaffold
import org.nekomanga.presentation.functions.numberOfColumns
import org.nekomanga.presentation.screens.browse.DisplayScreenSheet
import org.nekomanga.presentation.screens.browse.DisplaySheetScreen
import org.nekomanga.presentation.screens.display.DisplayTopBar
import org.nekomanga.presentation.theme.Size

/**
 * DisplayScreen displays search results, listings, or other manga lists.
 *
 * This screen-level Composable is responsive to [WindowSizeClass]. On expanded screens
 * (tablets/foldables), a list is at most 800.dp wide and centered, so that its rows do not stretch
 * uncomfortably wide. A cover grid uses the full width.
 *
 * @param viewModel The ViewModel orchestrating the display screen state.
 * @param windowSizeClass The screen's window size class constraints used to determine adaptive
 *   styling.
 * @param onBackPressed Callback invoked when the user navigates back.
 * @param onNavigateTo Callback invoked to navigate to another screen.
 */
@Composable
fun DisplayScreen(
    viewModel: DisplayViewModel,
    windowSizeClass: WindowSizeClass,
    onBackPressed: () -> Unit,
    onNavigateTo: (NavKey) -> Unit,
) {
    val screenState by viewModel.displayScreenState.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    val currentUpdateMangaForChanges by rememberUpdatedState(viewModel::updateMangaForChanges)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                currentUpdateMangaForChanges()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ObserveAsEvents(flow = viewModel.navigationEvent, key1 = onNavigateTo) { event ->
        when (event) {
            is DisplayNavigationEvent.NavigateToDisplay -> {
                onNavigateTo(Screens.Display(event.displayScreenType))
            }
        }
    }

    DisplayWrapper(
        displayScreenState = screenState,
        windowSizeClass = windowSizeClass,
        switchDisplayClick = viewModel::switchDisplayMode,
        libraryEntryVisibilityClick = viewModel::switchLibraryEntryVisibility,
        onBackPress = onBackPressed,
        openManga = { mangaId: Long -> onNavigateTo(Screens.Manga(mangaId)) },
        resultItemClick = viewModel::onResultItemClick,
        addNewCategory = viewModel::addNewCategory,
        toggleFavorite = viewModel::toggleFavorite,
        loadNextPage = viewModel::loadNextItems,
        retryClick = viewModel::loadNextItems,
    )
}

@Composable
private fun DisplayWrapper(
    displayScreenState: DisplayScreenState,
    windowSizeClass: WindowSizeClass,
    switchDisplayClick: () -> Unit,
    libraryEntryVisibilityClick: (Int) -> Unit,
    onBackPress: () -> Unit,
    openManga: (Long) -> Unit,
    resultItemClick: (String) -> Unit,
    addNewCategory: (String) -> Unit,
    toggleFavorite: (Long, List<CategoryItem>) -> Unit,
    loadNextPage: () -> Unit,
    retryClick: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var currentBottomSheet: DisplaySheetScreen? by remember { mutableStateOf(null) }

    LaunchedEffect(currentBottomSheet) {
        if (currentBottomSheet != null) {
            sheetState.show()
        } else {
            sheetState.hide()
        }
    }

    /** Close the bottom sheet on back if its open */
    BackHandler(enabled = sheetState.isVisible) { scope.launch { sheetState.hide() } }

    val openSheet: (DisplaySheetScreen) -> Unit = { scope.launch { currentBottomSheet = it } }

    if (currentBottomSheet != null) {

        ModalBottomSheet(
            sheetState = sheetState,
            onDismissRequest = { currentBottomSheet = null },
            content = {
                Box(modifier = Modifier.defaultMinSize(minHeight = Size.extraExtraTiny)) {
                    currentBottomSheet?.let { currentSheet ->
                        DisplayScreenSheet(
                            currentScreen = currentSheet,
                            addNewCategory = addNewCategory,
                            contentPadding =
                                WindowInsets.navigationBars
                                    .only(WindowInsetsSides.Bottom)
                                    .asPaddingValues(),
                            closeSheet = { currentBottomSheet = null },
                            categories = displayScreenState.categories,
                            isList = displayScreenState.isList,
                            libraryEntryVisibility = displayScreenState.libraryEntryVisibility,
                        )
                    }
                }
            },
        )
    }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    val haptic = LocalHapticFeedback.current
    fun mangaLongClick(displayManga: DisplayManga) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!displayManga.inLibrary && displayScreenState.promptForCategories) {
            scope.launch {
                openSheet(
                    DisplaySheetScreen.CategoriesSheet(
                        setCategories = { selectedCategories ->
                            scope.launch { sheetState.hide() }
                            toggleFavorite(displayManga.mangaId, selectedCategories)
                        },
                    ),
                )
            }
        } else {
            toggleFavorite(displayManga.mangaId, emptyList())
        }
    }
    ChildScreenScaffold(
        scrollBehavior = scrollBehavior,
        topBar = {
            DisplayTopBar(
                screenState = displayScreenState,
                onNavigationIconClicked = onBackPress,
                scrollBehavior = scrollBehavior,
                onSettingClick = {
                    scope.launch {
                        openSheet(
                            DisplaySheetScreen.BrowseDisplayOptionsSheet(
                                showIsList = true,
                                switchDisplayClick = switchDisplayClick,
                                libraryEntryVisibilityClick = libraryEntryVisibilityClick,
                            ),
                        )
                    }
                },
            )
        },
    ) { contentPadding ->
        val isTablet = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val contentModifier =
                if (isTablet && displayScreenState.showsRows) Modifier.widthIn(max = 800.dp)
                else Modifier.fillMaxSize()
            Box(modifier = contentModifier) {
                if (displayScreenState.initialLoading) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        ContainedLoadingIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                } else if (displayScreenState.error != null) {
                    EmptyScreen(
                        contentPadding = contentPadding,
                        message = UiText.String(displayScreenState.error),
                        actions =
                            listOf(
                                Action(
                                    text = UiText.StringResource(R.string.retry),
                                    onClick = retryClick,
                                ),
                            ),
                    )
                } else if (displayScreenState.visibleItemCount == 0) {
                    EmptyScreen(
                        contentPadding = contentPadding,
                        message = UiText.StringResource(R.string.no_results_found),
                        actions =
                            if (displayScreenState.showLoadMore)
                                listOf(
                                    Action(
                                        text = UiText.StringResource(R.string.load_more),
                                        onClick = loadNextPage,
                                    ),
                                )
                            else listOf(),
                    )
                } else {
                    if (displayScreenState.isDisplayResult) {
                        ResultList(
                            results = displayScreenState.alternativeDisplay,
                            contentPadding = contentPadding,
                            onClick = resultItemClick,
                        )
                    } else if (displayScreenState.isList) {
                        MangaList(
                            contentPadding = contentPadding,
                            mangaList = displayScreenState.filteredDisplayManga,
                            shouldOutlineCover = displayScreenState.outlineCovers,
                            dynamicCover = displayScreenState.dynamicCovers,
                            onClick = openManga,
                            onLongClick = ::mangaLongClick,
                            lastPage = displayScreenState.endReached,
                            showLoadMore = displayScreenState.showLoadMore,
                            loadNextItems = loadNextPage,
                        )
                    } else {
                        MangaGrid(
                            contentPadding = contentPadding,
                            mangaList = displayScreenState.filteredDisplayManga,
                            shouldOutlineCover = displayScreenState.outlineCovers,
                            dynamicCover = displayScreenState.dynamicCovers,
                            columns = numberOfColumns(rawValue = displayScreenState.rawColumnCount),
                            isComfortable = displayScreenState.isComfortableGrid,
                            onClick = openManga,
                            onLongClick = ::mangaLongClick,
                            lastPage = displayScreenState.endReached,
                            showLoadMore = displayScreenState.showLoadMore,
                            loadNextItems = loadNextPage,
                        )
                    }
                    if (displayScreenState.isLoading || displayScreenState.needsNextPage) {
                        Box(Modifier.fillMaxSize()) {
                            val strokeWidth = with(LocalDensity.current) { Size.tiny.toPx() }
                            val stroke =
                                remember(strokeWidth) {
                                    Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                }
                            LinearWavyProgressIndicator(
                                modifier =
                                    Modifier.fillMaxWidth()
                                        .align(Alignment.TopStart)
                                        .statusBarsPadding(),
                                color = MaterialTheme.colorScheme.secondary,
                                trackColor =
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.24f),
                                stroke = stroke,
                                trackStroke = stroke,
                            )
                        }
                    }
                }
            }
        }
    }
}
