package org.nekomanga.presentation.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ElevatedButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import eu.kanade.tachiyomi.ui.main.states.RefreshState
import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.nekomanga.R
import org.nekomanga.domain.chapter.ChapterMarkActions
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.AppBar
import org.nekomanga.presentation.components.UiText
import org.nekomanga.presentation.components.dialog.ConfirmationDialog
import org.nekomanga.presentation.components.scaffold.RootScaffold
import org.nekomanga.presentation.screens.library.HorizontalCategoriesPage
import org.nekomanga.presentation.screens.library.LibraryBottomSheet
import org.nekomanga.presentation.screens.library.LibraryBottomSheetScreen
import org.nekomanga.presentation.screens.library.LibraryCategoryActions
import org.nekomanga.presentation.screens.library.LibraryEmptyType
import org.nekomanga.presentation.screens.library.LibraryScreenActions
import org.nekomanga.presentation.screens.library.LibraryScreenEvent
import org.nekomanga.presentation.screens.library.LibraryScreenState
import org.nekomanga.presentation.screens.library.LibraryScreenTopBar
import org.nekomanga.presentation.screens.library.LibrarySheetActions
import org.nekomanga.presentation.screens.library.LibraryViewModel
import org.nekomanga.presentation.screens.library.VerticalCategoriesPage
import org.nekomanga.presentation.theme.Shapes
import org.nekomanga.presentation.theme.Size

@Composable
fun LibraryScreen(
    libraryViewModel: LibraryViewModel,
    mainDropdown: AppBar.MainDropdown,
    mainDropdownShowing: Boolean,
    openManga: (Long) -> Unit,
    onSearchMangaDex: (String) -> Unit,
    windowSizeClass: WindowSizeClass,
    navigationRail: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val currentResources by rememberUpdatedState(LocalResources.current)
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(libraryViewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            withContext(Dispatchers.Main.immediate) {
                libraryViewModel.events.collect { event ->
                    when (event) {
                        is LibraryScreenEvent.ShareManga -> {
                            val intent =
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, event.urls)
                                }
                            try {
                                context.startActivity(
                                    Intent.createChooser(
                                        intent,
                                        currentResources.getString(R.string.share),
                                    ),
                                )
                            } catch (e: ActivityNotFoundException) {
                                TimberKt.e(e) { "Failed to launch share chooser" }
                            }
                        }
                    }
                }
            }
        }
    }

    // Optimize: Remember the action objects to prevent unnecessary recompositions of child
    // composables
    // when LibraryScreen recomposes but these actions (and their dependencies) haven't changed.
    val libraryScreenActions =
        remember(libraryViewModel, openManga, onSearchMangaDex, context) {
            LibraryScreenActions(
                mangaClick = openManga,
                mangaLongClick = libraryViewModel::libraryItemLongClick,
                selectAllLibraryMangaItems = libraryViewModel::selectAllLibraryMangaItems,
                deleteSelectedLibraryMangaItems = libraryViewModel::deleteSelectedLibraryMangaItems,
                clearSelectedManga = libraryViewModel::clearSelectedManga,
                search = libraryViewModel::search,
                saveSearch = libraryViewModel::saveSearch,
                clearRecentSearches = libraryViewModel::clearRecentSearches,
                removeRecentSearch = libraryViewModel::removeRecentSearch,
                onSearchMangaDex = onSearchMangaDex,
                pagerIndexChanged = libraryViewModel::pagerIndexChanged,
                scrollPositionChanged = libraryViewModel::scrollPositionChanged,
                updateLibrary = libraryViewModel::updateLibrary,
                collapseExpandAllCategories = libraryViewModel::collapseExpandAllCategories,
                clearActiveFilters = libraryViewModel::clearActiveFilters,
                filterToggled = libraryViewModel::filterToggled,
                downloadChapters = libraryViewModel::downloadChapters,
                shareManga = libraryViewModel::shareSelectedManga,
                markMangaChapters = libraryViewModel::markChapters,
                syncMangaToDex = libraryViewModel::syncMangaToDex,
                mangaStartReadingClick = { mangaId ->
                    libraryViewModel.openNextUnread(
                        mangaId,
                        { manga, chapter ->
                            context.startActivity(ReaderActivity.newIntent(context, manga, chapter))
                        },
                    )
                },
            )
        }

    val librarySheetActions =
        remember(libraryViewModel) {
            LibrarySheetActions(
                groupByClick = libraryViewModel::groupByClick,
                categoryItemLibrarySortClick = libraryViewModel::categoryItemLibrarySortClick,
                libraryDisplayModeClick = libraryViewModel::libraryDisplayModeClick,
                rawColumnCountChanged = libraryViewModel::rawColumnCountChanged,
                outlineCoversToggled = libraryViewModel::outlineCoversToggled,
                downloadBadgesToggled = libraryViewModel::downloadBadgesToggled,
                unreadBadgesToggled = libraryViewModel::unreadBadgesToggled,
                startReadingButtonToggled = libraryViewModel::startReadingButtonToggled,
                horizontalCategoriesToggled = libraryViewModel::horizontalCategoriesToggled,
                showLibraryButtonBarToggled = libraryViewModel::showLibraryButtonBarToggled,
                editCategories = libraryViewModel::editCategories,
                addNewCategory = libraryViewModel::addNewCategory,
            )
        }

    val libraryCategoryActions =
        remember(libraryViewModel) {
            LibraryCategoryActions(
                categoryItemClick = libraryViewModel::categoryItemClick,
                categoryAscendingClick = libraryViewModel::categoryAscendingClick,
                categoryRefreshClick = libraryViewModel::refreshCategory,
            )
        }

    LibraryWrapper(
        navigationRail = navigationRail,
        bottomBar = bottomBar,
        mainDropdown = mainDropdown,
        mainDropdownShowing = mainDropdownShowing,
        libraryStateFlow = libraryViewModel.libraryScreenState,
        onSearchLoaded = libraryViewModel::clearInitialSearch,
        libraryScreenActions = libraryScreenActions,
        librarySheetActions = librarySheetActions,
        libraryCategoryActions = libraryCategoryActions,
        windowSizeClass = windowSizeClass,
    )
}

@Composable
private fun LibraryWrapper(
    navigationRail: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    libraryStateFlow: StateFlow<LibraryScreenState>,
    mainDropdown: AppBar.MainDropdown,
    mainDropdownShowing: Boolean,
    onSearchLoaded: () -> Unit,
    libraryScreenActions: LibraryScreenActions,
    librarySheetActions: LibrarySheetActions,
    libraryCategoryActions: LibraryCategoryActions,
    windowSizeClass: WindowSizeClass,
) {

    val libraryScreenState by libraryStateFlow.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectionMode by
        remember(libraryScreenState.selectedItems) {
            mutableStateOf(libraryScreenState.selectedItems.isNotEmpty())
        }

    var deleteMangaConfirmation by remember { mutableStateOf(false) }

    var markActionConfirmation by remember { mutableStateOf<ChapterMarkActions?>(null) }

    var removeActionConfirmation by remember {
        mutableStateOf<MangaConstants.DownloadAction?>(null)
    }

    var currentBottomSheet: LibraryBottomSheetScreen? by remember { mutableStateOf(null) }

    LaunchedEffect(currentBottomSheet) {
        if (currentBottomSheet != null) {
            sheetState.show()
        } else {
            sheetState.hide()
        }
    }

    /** Close the bottom sheet on back if its open */
    BackHandler(enabled = currentBottomSheet != null || selectionMode) {
        if (currentBottomSheet != null) {
            currentBottomSheet == null
        } else {
            libraryScreenActions.clearSelectedManga()
        }
    }

    // set the current sheet to null when bottom sheet is closed
    LaunchedEffect(key1 = sheetState.isVisible) {
        if (!sheetState.isVisible) {
            currentBottomSheet = null
        }
    }

    val openSheet: (LibraryBottomSheetScreen) -> Unit = { scope.launch { currentBottomSheet = it } }

    Box(modifier = Modifier.fillMaxSize()) {
        if (currentBottomSheet != null) {

            ModalBottomSheet(
                sheetState = sheetState,
                shape =
                    RoundedCornerShape(topStart = Shapes.sheetRadius, topEnd = Shapes.sheetRadius),
                onDismissRequest = { currentBottomSheet = null },
                content = {
                    Box(modifier = Modifier.defaultMinSize(minHeight = Size.extraExtraTiny)) {
                        currentBottomSheet?.let { currentSheet ->
                            LibraryBottomSheet(
                                libraryScreenState = libraryScreenState,
                                librarySheetActions = librarySheetActions,
                                currentScreen = currentSheet,
                                closeSheet = { scope.launch { currentBottomSheet = null } },
                            )
                        }
                    }
                },
            )
        }

        val topAppBarState = rememberTopAppBarState()
        val scrollBehavior =
            if (selectionMode) {
                TopAppBarDefaults.pinnedScrollBehavior(state = topAppBarState)
            } else {
                TopAppBarDefaults.enterAlwaysScrollBehavior(state = topAppBarState)
            }

        LaunchedEffect(selectionMode) {
            if (selectionMode) {
                topAppBarState.heightOffset = 0f
            }
        }

        val refreshState =
            remember(libraryScreenState.isRefreshing, libraryScreenActions.updateLibrary) {
                RefreshState(
                    enabled = true,
                    isRefreshing = libraryScreenState.isRefreshing,
                    onRefresh = libraryScreenActions.updateLibrary,
                )
            }

        RootScaffold(
            refreshState = refreshState,
            scrollBehavior = scrollBehavior,
            mainSettingsExpanded = mainDropdownShowing,
            navigationRail = navigationRail,
            bottomBar = bottomBar,
            topBar = {
                LibraryScreenTopBar(
                    scrollBehavior = scrollBehavior,
                    mainDropDown = mainDropdown,
                    libraryScreenState = libraryScreenState,
                    libraryScreenActions = libraryScreenActions,
                    onSearchLoaded = onSearchLoaded,
                    displayOptionsClick = {
                        scope.launch { openSheet(LibraryBottomSheetScreen.DisplayOptionsSheet) }
                    },
                    groupByClick = {
                        scope.launch { openSheet(LibraryBottomSheetScreen.GroupBySheet) }
                    },
                    editCategoryClick = {
                        scope.launch { openSheet(LibraryBottomSheetScreen.CategorySheet) }
                    },
                    removeFromLibraryClick = { deleteMangaConfirmation = true },
                    markActionClick = { markAction -> markActionConfirmation = markAction },
                    removeActionClick = { removeAction -> removeActionConfirmation = removeAction },
                )
            },
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            // Create new padding that ignores the top bar's height
            val contentPadding =
                PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    bottom = innerPadding.calculateBottomPadding(),
                    top = 0.dp,
                )

            val recyclerPadding = PaddingValues(top = innerPadding.calculateTopPadding())

            Box(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
                LibraryDialogs(
                    deleteMangaConfirmation = deleteMangaConfirmation,
                    markActionConfirmation = markActionConfirmation,
                    removeActionConfirmation = removeActionConfirmation,
                    onDeleteDismiss = { deleteMangaConfirmation = !deleteMangaConfirmation },
                    onDeleteConfirm = { libraryScreenActions.deleteSelectedLibraryMangaItems() },
                    onMarkDismiss = { markActionConfirmation = null },
                    onMarkConfirm = {
                        libraryScreenActions.markMangaChapters(markActionConfirmation!!)
                    },
                    onRemoveDismiss = { removeActionConfirmation = null },
                    onRemoveConfirm = {
                        libraryScreenActions.downloadChapters(removeActionConfirmation!!)
                    },
                )
                Column(modifier = Modifier.fillMaxSize()) {
                    if (!libraryScreenState.searchQuery.isNullOrBlank()) {
                        GlobalSearchRow(
                            query = libraryScreenState.searchQuery!!,
                            paddingValues = recyclerPadding, // Apply TopBar padding here
                            onSearchMangaDex = libraryScreenActions.onSearchMangaDex,
                        )
                    }

                    val listPadding =
                        if (!libraryScreenState.searchQuery.isNullOrBlank()) PaddingValues(0.dp)
                        else recyclerPadding

                    if (libraryScreenState.emptyType != LibraryEmptyType.None) {
                        EmptyLibrary(
                            emptyType = libraryScreenState.emptyType,
                            hasActiveFilters = libraryScreenState.hasActiveFilters,
                            contentPadding = listPadding,
                            onClearActiveFilters = libraryScreenActions.clearActiveFilters,
                        )
                    } else {
                        if (libraryScreenState.horizontalCategories) {
                            HorizontalCategoriesPage(
                                contentPadding = listPadding,
                                selectionMode = selectionMode,
                                libraryScreenState = libraryScreenState,
                                libraryScreenActions = libraryScreenActions,
                                libraryCategoryActions = libraryCategoryActions,
                                categorySortClick = { categoryItem ->
                                    scope.launch {
                                        openSheet(
                                            LibraryBottomSheetScreen.SortSheet(
                                                categoryItem = categoryItem,
                                            ),
                                        )
                                    }
                                },
                            )
                        } else {
                            VerticalCategoriesPage(
                                contentPadding = listPadding,
                                selectionMode = selectionMode,
                                libraryScreenState = libraryScreenState,
                                libraryScreenActions = libraryScreenActions,
                                libraryCategoryActions = libraryCategoryActions,
                                categorySortClick = { categoryItem ->
                                    scope.launch {
                                        openSheet(
                                            LibraryBottomSheetScreen.SortSheet(
                                                categoryItem = categoryItem,
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchRow(
    query: String,
    paddingValues: PaddingValues,
    onSearchMangaDex: (String) -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(paddingValues).padding(Size.small),
        contentAlignment = Alignment.Center,
    ) {
        ElevatedButton(onClick = { onSearchMangaDex(query) }) {
            Text(text = stringResource(R.string.search_globally) + ": " + query)
        }
    }
}

@Composable
private fun EmptyLibrary(
    emptyType: LibraryEmptyType,
    hasActiveFilters: Boolean,
    contentPadding: PaddingValues,
    onClearActiveFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clearFiltersAction =
        remember(onClearActiveFilters) {
            listOf(
                Action(
                    text = UiText.StringResource(resourceId = R.string.clear_filters),
                    onClick = onClearActiveFilters,
                ),
            )
        }

    Box(
        modifier = modifier.fillMaxSize().padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        when (emptyType) {
            LibraryEmptyType.Loading -> {
                ContainedLoadingIndicator()
            }
            LibraryEmptyType.NoSearchMatches -> {
                EmptyScreen(
                    message = UiText.StringResource(resourceId = R.string.no_results_found),
                    actions = if (hasActiveFilters) clearFiltersAction else emptyList(),
                )
            }
            LibraryEmptyType.NoFilterMatches -> {
                EmptyScreen(
                    message = UiText.StringResource(resourceId = R.string.no_matches_for_filters),
                    actions = clearFiltersAction,
                )
            }
            LibraryEmptyType.EmptyLibrary -> {
                EmptyScreen(
                    message =
                        UiText.StringResource(
                            resourceId = R.string.library_is_empty_add_from_browse,
                        ),
                )
            }
            LibraryEmptyType.None -> Unit
        }
    }
}

@Composable
private fun LibraryDialogs(
    deleteMangaConfirmation: Boolean,
    markActionConfirmation: ChapterMarkActions?,
    removeActionConfirmation: MangaConstants.DownloadAction?,
    onDeleteDismiss: () -> Unit,
    onDeleteConfirm: () -> Unit,
    onMarkDismiss: () -> Unit,
    onMarkConfirm: () -> Unit,
    onRemoveDismiss: () -> Unit,
    onRemoveConfirm: () -> Unit,
) {
    if (deleteMangaConfirmation) {
        ConfirmationDialog(
            title = stringResource(R.string.remove),
            body = stringResource(R.string.remove_from_library_question),
            confirmButton = stringResource(R.string.remove),
            onDismiss = onDeleteDismiss,
            onConfirm = onDeleteConfirm,
        )
    }
    if (markActionConfirmation != null) {
        val (title, body) =
            when (markActionConfirmation is ChapterMarkActions.Read) {
                true -> R.string.mark_all_as_read to R.string.mark_all_chapters_as_read

                false -> R.string.mark_all_as_unread to R.string.mark_all_chapters_as_unread
            }
        ConfirmationDialog(
            title = stringResource(title),
            body = stringResource(body),
            confirmButton = stringResource(R.string.mark),
            onDismiss = onMarkDismiss,
            onConfirm = onMarkConfirm,
        )
    }
    if (removeActionConfirmation != null) {
        val (title, body) =
            when (removeActionConfirmation is MangaConstants.DownloadAction.RemoveAll) {
                true -> R.string.remove_downloads to R.string.remove_all_downloads

                false -> R.string.remove_downloads to R.string.remove_all_read_downloads
            }
        ConfirmationDialog(
            title = stringResource(title),
            body = stringResource(body),
            confirmButton = stringResource(R.string.remove),
            onDismiss = onRemoveDismiss,
            onConfirm = onRemoveConfirm,
        )
    }
}
