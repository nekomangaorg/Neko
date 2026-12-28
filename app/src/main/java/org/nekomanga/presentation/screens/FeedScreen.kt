package org.nekomanga.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.kanade.tachiyomi.ui.main.ObserveAsEvents
import eu.kanade.tachiyomi.ui.main.states.RefreshState
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.nekomanga.R
import org.nekomanga.presentation.components.AppBar
import org.nekomanga.presentation.components.ButtonGroup
import org.nekomanga.presentation.components.scaffold.RootScaffold
import org.nekomanga.presentation.screens.feed.DownloadScreenActions
import org.nekomanga.presentation.screens.feed.FeedBottomSheet
import org.nekomanga.presentation.screens.feed.FeedScreenActions
import org.nekomanga.presentation.screens.feed.FeedScreenContent
import org.nekomanga.presentation.screens.feed.FeedScreenDialogs
import org.nekomanga.presentation.screens.feed.FeedScreenState
import org.nekomanga.presentation.screens.feed.FeedScreenTopBar
import org.nekomanga.presentation.screens.feed.FeedScreenType
import org.nekomanga.presentation.screens.feed.FeedSettingActions
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.presentation.screens.feed.HistoryScreenPagingState
import org.nekomanga.presentation.screens.feed.SummaryScreenPagingState
import org.nekomanga.presentation.screens.feed.UpdatesScreenPagingState
import org.nekomanga.presentation.theme.Size

/**
 * FeedScreen displays the user's customized feeds, including reading history, recent updates, and
 * summaries of newly added or continue reading items.
 *
 * This screen-level Composable is responsive to [WindowSizeClass]. On expanded screens
 * (tablets/foldables), the layout limits the maximum width of the feed lists and grids to 800.dp
 * and centers it, preventing UI stretching and delivering a premium, polished user experience.
 *
 * @param navigationRail Optional sidebar navigation rail shown on larger screens.
 * @param bottomBar Optional bottom navigation bar shown on compact screens.
 * @param feedViewModel The Viewmodel managing the state and operations for the feeds.
 * @param mainDropdown Main application drop down menu configuration.
 * @param mainDropdownShowing Boolean state representing if the dropdown menu is visible.
 * @param openManga Callback triggered when a manga item is clicked.
 * @param windowSizeClass The screen's window size class constraints used to determine adaptive
 *   layouts.
 */
@Composable
fun FeedScreen(
    navigationRail: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    feedViewModel: FeedViewModel,
    mainDropdown: AppBar.MainDropdown,
    mainDropdownShowing: Boolean,
    openManga: (Long) -> Unit,
    windowSizeClass: WindowSizeClass,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentUpdateMangaForChanges by rememberUpdatedState(feedViewModel::updateMangaForChanges)

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                currentUpdateMangaForChanges()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val feedScreenState by feedViewModel.feedScreenState.collectAsStateWithLifecycle()
    val updatesScreenState by feedViewModel.updatesScreenPagingState.collectAsStateWithLifecycle()
    val historyScreenState by feedViewModel.historyScreenPagingState.collectAsStateWithLifecycle()
    val summaryScreenState by feedViewModel.summaryScreenPagingState.collectAsStateWithLifecycle()

    ObserveAsEvents(flow = feedViewModel.uiEvents, key1 = context) { uiText ->
        context.toast(uiText)
    }

    val feedSettingActions =
        remember(feedViewModel) {
            FeedSettingActions(
                groupHistoryClick = feedViewModel::toggleGroupHistoryType,
                clearHistoryClick = feedViewModel::deleteAllHistoryForAllManga,
                switchUploadsSortOrder = feedViewModel::toggleUploadsSortOrder,
                outlineCoversClick = feedViewModel::toggleOutlineCovers,
                outlineCardsClick = feedViewModel::toggleOutlineCards,
                clearDownloadQueueClick = feedViewModel::clearDownloadQueue,
                toggleDownloadOnUnmetered = feedViewModel::toggleDownloadOnUnmetered,
                toggleGroupUpdateChapters = feedViewModel::togglerGroupUpdateChapters,
                toggleSwipeRefresh = feedViewModel::toggleSwipeRefresh,
            )
        }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val feedScreenActions =
        remember(feedViewModel, openManga, context, resources, snackbarHostState, scope) {
            var snackbarJob: Job? = null
            fun showSnackbarMessage(@StringRes messageRes: Int) {
                snackbarJob?.cancel()
                snackbarJob = scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(resources.getString(messageRes))
                }
            }
            FeedScreenActions(
                mangaClick = openManga,
                chapterClick = { mangaId, chapterId ->
                    context.startActivity(ReaderActivity.newIntent(context, mangaId, chapterId))
                },
                chapterSwipe = feedViewModel::toggleChapterRead,
                switchViewType = feedViewModel::switchViewType,
                deleteAllHistoryClick = feedViewModel::deleteAllHistory,
                deleteHistoryClick = feedViewModel::deleteHistory,
                search = feedViewModel::search,
                downloadClick = feedViewModel::downloadChapter,
                toggleShowingDownloads = feedViewModel::toggleShowingDownloads,
                updateLibrary = feedViewModel::toggleLibraryUpdate,
                removedMangaClick = { showSnackbarMessage(R.string.manga_no_longer_available) },
                removedChapterClick = { showSnackbarMessage(R.string.chapter_no_longer_available) },
            )
        }

    val downloadScreenActions =
        remember(feedViewModel) {
            DownloadScreenActions(
                onRowAction = feedViewModel::onDownloadRowAction,
                clearSourceClick = feedViewModel::cancelDownloadSource,
                fabClick = feedViewModel::toggleDownloader,
            )
        }

    FeedWrapper(
        navigationRail = navigationRail,
        bottomBar = bottomBar,
        snackbarHostState = snackbarHostState,
        feedScreenState = feedScreenState,
        updatesScreenState = updatesScreenState,
        historyScreenState = historyScreenState,
        summaryScreenState = summaryScreenState,
        windowSizeClass = windowSizeClass,
        mainDropdown = mainDropdown,
        mainDropdownShowing = mainDropdownShowing,
        loadNextPage = feedViewModel::loadNextPage,
        feedSettingActions = feedSettingActions,
        feedScreenActions = feedScreenActions,
        downloadScreenActions = downloadScreenActions,
    )
}

@Composable
private fun FeedWrapper(
    navigationRail: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    snackbarHostState: SnackbarHostState,
    feedScreenState: FeedScreenState,
    updatesScreenState: UpdatesScreenPagingState,
    historyScreenState: HistoryScreenPagingState,
    summaryScreenState: SummaryScreenPagingState,
    windowSizeClass: WindowSizeClass,
    mainDropdown: AppBar.MainDropdown,
    mainDropdownShowing: Boolean,
    loadNextPage: () -> Unit,
    feedSettingActions: FeedSettingActions,
    feedScreenActions: FeedScreenActions,
    downloadScreenActions: DownloadScreenActions,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showBottomSheet by remember { mutableStateOf(false) }

    LaunchedEffect(showBottomSheet) {
        if (showBottomSheet) {
            sheetState.show()
        } else {
            sheetState.hide()
        }
    }

    /** Close the bottom sheet on back if its open */
    BackHandler(enabled = sheetState.isVisible) { scope.launch { sheetState.hide() } }

    val feedScreenType = feedScreenState.feedScreenType

    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var showClearDownloadsDialog by remember { mutableStateOf(false) }

    var downloadScreenVisible by
        remember(
            feedScreenState.showingDownloads,
            feedScreenState.downloadScreenUiModel.totalDownloadsCount,
        ) {
            mutableStateOf(
                feedScreenState.showingDownloads &&
                    feedScreenState.downloadScreenUiModel.totalDownloadsCount > 0,
            )
        }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showBottomSheet) {
            ModalBottomSheet(
                sheetState = sheetState,
                onDismissRequest = { showBottomSheet = false },
                content = {
                    Box(modifier = Modifier.defaultMinSize(minHeight = Size.extraExtraTiny)) {
                        FeedBottomSheet(
                            feedScreenType = feedScreenState.feedScreenType,
                            downloadScreenVisible = downloadScreenVisible,
                            downloadOnlyOnUnmetered = feedScreenState.downloadOnlyOnUnmetered,
                            historyGrouping = historyScreenState.historyGrouping,
                            sortByFetched = updatesScreenState.updatesSortedByFetch,
                            outlineCovers = feedScreenState.outlineCovers,
                            outlineCards = feedScreenState.outlineCards,
                            swipeRefreshEnabled = feedScreenState.swipeRefreshEnabled,
                            groupUpdateChapters = feedScreenState.groupUpdateChapters,
                            groupHistoryClick = { feedHistoryGroup ->
                                feedSettingActions.groupHistoryClick(feedHistoryGroup)
                            },
                            clearHistoryClick = { showClearHistoryDialog = true },
                            clearDownloadsClick = { showClearDownloadsDialog = true },
                            sortClick = { feedSettingActions.switchUploadsSortOrder() },
                            outlineCoversClick = { feedSettingActions.outlineCoversClick() },
                            outlineCardsClick = { feedSettingActions.outlineCardsClick() },
                            toggleDownloadOnUnmetered = {
                                feedSettingActions.toggleDownloadOnUnmetered()
                            },
                            toggleGroupUpdateChapters = {
                                feedSettingActions.toggleGroupUpdateChapters()
                            },
                            toggleSwipeRefresh = { feedSettingActions.toggleSwipeRefresh() },
                        )
                    }
                },
            )
        }
        val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

        val refreshState =
            remember(
                feedScreenState.swipeRefreshEnabled,
                feedScreenState.isRefreshing,
                feedScreenActions.updateLibrary,
            ) {
                RefreshState(
                    enabled = feedScreenState.swipeRefreshEnabled,
                    isRefreshing = feedScreenState.isRefreshing,
                    onRefresh = { feedScreenActions.updateLibrary(true) },
                )
            }

        RootScaffold(
            refreshState = refreshState,
            scrollBehavior = scrollBehavior,
            mainSettingsExpanded = mainDropdownShowing,
            navigationRail = navigationRail,
            bottomBar = bottomBar,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = Size.huge),
                )
            },
            topBar = {
                FeedScreenTopBar(
                    scrollBehavior = scrollBehavior,
                    mainDropDown = mainDropdown,
                    feedScreenState = feedScreenState,
                    feedScreenActions = feedScreenActions,
                    openSheetClick = { showBottomSheet = true },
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

            val recyclerPadding =
                PaddingValues(top = innerPadding.calculateTopPadding(), bottom = Size.huge)

            val isTablet = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded
            Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                FeedScreenContent(
                    modifier =
                        if (isTablet) Modifier.widthIn(max = 800.dp) else Modifier.fillMaxSize(),
                    downloadScreenVisible = downloadScreenVisible,
                    contentPadding = recyclerPadding,
                    feedScreenState = feedScreenState,
                    summaryScreenPagingState = summaryScreenState,
                    historyPagingScreenState = historyScreenState,
                    updatesPagingScreenState = updatesScreenState,
                    downloadScreenActions = downloadScreenActions,
                    feedScreenActions = feedScreenActions,
                    loadNextPage = loadNextPage,
                )

                if (!feedScreenState.firstLoad) {
                    val buttonItems = remember {
                        listOf(
                            FeedScreenType.Summary,
                            FeedScreenType.History,
                            FeedScreenType.Updates,
                        )
                    }

                    val downloadButton = "downloads"
                    val items: List<Any> =
                        if (feedScreenState.downloadScreenUiModel.totalDownloadsCount > 0) {
                            buttonItems + downloadButton
                        } else {
                            buttonItems
                        }

                    val selectedItem: Any =
                        when (feedScreenState.showingDownloads) {
                            true -> downloadButton
                            false -> feedScreenType
                        }

                    ButtonGroup(
                        modifier =
                            Modifier.align(Alignment.BottomCenter).padding(horizontal = Size.tiny),
                        items = items,
                        selectedItem = selectedItem,
                        onItemClick = { item ->
                            scope.launch { sheetState.hide() }
                            if (item is FeedScreenType) {
                                if (feedScreenState.showingDownloads) {
                                    feedScreenActions.toggleShowingDownloads()
                                }
                                if (feedScreenType != item) {
                                    feedScreenActions.switchViewType(item)
                                }
                            } else {
                                feedScreenActions.toggleShowingDownloads()
                            }
                        },
                    ) { item ->
                        when (item) {
                            is FeedScreenType -> {
                                val name =
                                    when (item) {
                                        FeedScreenType.History -> stringResource(R.string.history)

                                        FeedScreenType.Updates -> stringResource(R.string.updates)

                                        FeedScreenType.Summary -> stringResource(R.string.summary)
                                    }
                                Text(
                                    text = name,
                                    style =
                                        MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Medium,
                                        ),
                                )
                            }

                            else -> {
                                Icon(
                                    imageVector = Icons.Default.Downloading,
                                    contentDescription = stringResource(id = R.string.downloads),
                                )
                            }
                        }
                    }
                }
            }
        }

        FeedScreenDialogs(
            showClearHistoryDialog = showClearHistoryDialog,
            showClearDownloadsDialog = showClearDownloadsDialog,
            onClearHistoryDismiss = { showClearHistoryDialog = false },
            onClearHistoryConfirm = { feedSettingActions.clearHistoryClick() },
            onClearDownloadsDismiss = { showClearDownloadsDialog = false },
            onClearDownloadsConfirm = { feedSettingActions.clearDownloadQueueClick() },
            scope = scope,
            sheetStateHide = { sheetState.hide() },
        )
    }
}
