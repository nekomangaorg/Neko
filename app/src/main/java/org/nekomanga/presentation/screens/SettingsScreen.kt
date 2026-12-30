package org.nekomanga.presentation.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import eu.kanade.tachiyomi.ui.main.ObserveAsEvents
import eu.kanade.tachiyomi.ui.setting.AdvancedSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.AppearanceSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.DataStorageSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.DebugSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.DownloadSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.GeneralSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.LibrarySettingsViewModel
import eu.kanade.tachiyomi.ui.setting.MangaDexSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.MergeSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.ReaderSettingsViewModel
import eu.kanade.tachiyomi.ui.setting.SettingsViewModel
import eu.kanade.tachiyomi.ui.setting.TrackingSettingsViewModel
import eu.kanade.tachiyomi.util.system.appDelegateNightMode
import eu.kanade.tachiyomi.util.system.getActivity
import eu.kanade.tachiyomi.util.system.isInNightMode
import org.nekomanga.presentation.screens.settings.SettingsMainScreen
import org.nekomanga.presentation.screens.settings.editCategoryscreens.AddEditCategoriesScreen
import org.nekomanga.presentation.screens.settings.screens.AdvancedSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.AppearanceSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.DataStorageSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.DebugSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.DownloadSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.GeneralSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.LibrarySettingsScreen
import org.nekomanga.presentation.screens.settings.screens.MangaDexSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.MergeSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.ReaderSettingsScreen
import org.nekomanga.presentation.screens.settings.screens.SecuritySettingsScreen
import org.nekomanga.presentation.screens.settings.screens.TrackingSettingsScreen

@Composable
fun SettingsScreen(windowSizeClass: WindowSizeClass, onBackPressed: () -> Unit, deepLink: NavKey?) {
    val context = LocalContext.current

    val backStack = rememberNavBackStack(*startingSettingsScreens(deepLink).toTypedArray())

    val settingsVm: SettingsViewModel = viewModel()

    val animationSpec = tween<IntOffset>(durationMillis = 300)
    val fadeSpec = tween<Float>(durationMillis = 300)

    val isTablet = windowSizeClass.widthSizeClass == WindowWidthSizeClass.Expanded

    val detailBackStack = rememberNavBackStack(Screens.Settings.General)

    remember(isTablet) {
        arrangeSettingsScreens(isTablet, backStack, detailBackStack)
        true
    }

    // A detail screen's arrow closes only that screen. The first one beside the list has no arrow.
    val detailNavigationIconClick: (NavKey) -> (() -> Unit)? = { screen ->
        if (isTablet && detailBackStack.size == 1) {
            null
        } else {
            { closeSettingsScreen(if (isTablet) detailBackStack else backStack, from = screen) }
        }
    }

    val entryProvider: (NavKey) -> NavEntry<NavKey> = entryProvider {
        entry<Screens.Settings.Main> { list ->
            val selectedScreen =
                if (isTablet && detailBackStack.size > 0) detailBackStack.last() else null

            SettingsMainScreen(
                onNavigateClick = { screen ->
                    if (isTablet) {
                        detailBackStack.clear()
                        detailBackStack.add(screen)
                    } else {
                        openSettingsScreen(backStack, from = list, screen)
                    }
                },
                incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                developerMode = settingsVm.developerMode.collectAsStateWithLifecycle().value,
                onNavigationIconClick = onBackPressed,
                selectedScreen = selectedScreen,
            )
        }

        entry<Screens.Settings.General> { screen ->
            val vm: GeneralSettingsViewModel = viewModel()
            GeneralSettingsScreen(
                    onNavigationIconClick = detailNavigationIconClick(screen),
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    uiState = vm.uiState.collectAsStateWithLifecycle().value,
                    showNotificationSetting = true,
                    onStartingTabChanged = vm::setStartingTab,
                    onDateFormatChanged = vm::setDateFormat,
                    onOpenLinksInBrowserChanged = vm::setOpenLinksInBrowser,
                    onShowSeriesInShortcutsChanged = vm::setShowSeriesInShortcuts,
                    onOpenChapterInShortcutsChanged = vm::setOpenChapterInShortcuts,
                    onAppShouldAutoUpdateChanged = vm::setAppShouldAutoUpdate,
                    manageNotificationsClicked = { manageNotificationClick(context) },
                )
                .Content()
        }
        entry<Screens.Settings.Appearance> { screen ->
            val vm: AppearanceSettingsViewModel = viewModel()
            ObserveAsEvents(flow = vm.recreateActivityEvent) { event ->
                context.getActivity()?.let { activity ->
                    val targetNightMode = event.nightMode
                    val willFlipNightMode =
                        when (targetNightMode) {
                            AppCompatDelegate.MODE_NIGHT_YES -> !activity.isInNightMode()
                            AppCompatDelegate.MODE_NIGHT_NO -> activity.isInNightMode()
                            else -> false
                        }
                    if (targetNightMode != null) {
                        AppCompatDelegate.setDefaultNightMode(targetNightMode)
                    }
                    if (!willFlipNightMode) {
                        ActivityCompat.recreate(activity)
                    }
                }
            }
            AppearanceSettingsScreen(
                    onNavigationIconClick = detailNavigationIconClick(screen),
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    mangaDetailsPreferences = settingsVm.mangaDetailsPreferences,
                    uiState = vm.uiState.collectAsStateWithLifecycle().value,
                    onThemeSelected = vm::selectTheme,
                    onFollowSystemThemeChanged = { followSystem ->
                        vm.setFollowSystemTheme(followSystem, context.appDelegateNightMode())
                    },
                    onUseVividColorHeadersChanged = vm::setUseVividColorHeaders,
                    onSideNavIconAlignmentChanged = vm::setSideNavIconAlignment,
                    onSideNavModeChanged = vm::setSideNavMode,
                )
                .Content()
        }
        entry<Screens.Settings.Library> { library ->
            val vm: LibrarySettingsViewModel = viewModel()
            LibrarySettingsScreen(
                    onNavigationIconClick = detailNavigationIconClick(library),
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    libraryPreferences = vm.libraryPreferences,
                    categories = vm.allCategories.collectAsStateWithLifecycle().value,
                    onUpdateIntervalChanged = vm::onUpdateIntervalChanged,
                    onUpdateRestrictionsChanged = vm::onUpdateRestrictionsChanged,
                    onAddEditCategoryClick = {
                        openSettingsScreen(
                            backStack = if (isTablet) detailBackStack else backStack,
                            from = library,
                            screen = Screens.Settings.Categories,
                        )
                    },
                )
                .Content()
        }
        entry<Screens.Settings.Categories> { screen ->
            val vm: LibrarySettingsViewModel = viewModel()
            AddEditCategoriesScreen(
                    onNavigationIconClick = detailNavigationIconClick(screen),
                    categories = vm.allCategories.collectAsStateWithLifecycle().value,
                    addUpdateCategory = vm::addUpdateCategory,
                    deleteCategory = vm::deleteCategory,
                    onChangeOrder = vm::onChangeOrder,
                )
                .Content()
        }
        entry<Screens.Settings.DataStorage> { screen ->
            val vm: DataStorageSettingsViewModel = viewModel()

            DataStorageSettingsScreen(
                    onNavigationIconClick = detailNavigationIconClick(screen),
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    storagePreferences = vm.storagePreferences,
                    clearCache = vm::clearParentCache,
                    toastEvent = vm.toastEvent,
                    cacheData = vm.cacheData.collectAsStateWithLifecycle().value,
                    storageUsage = vm.storageUsage.collectAsStateWithLifecycle().value,
                    lastAutoBackupText = vm.lastAutoBackupText.collectAsStateWithLifecycle().value,
                    isBackupRunning = vm.isBackupRunning.collectAsStateWithLifecycle().value,
                    isRestoreRunning = vm.isRestoreRunning.collectAsStateWithLifecycle().value,
                    getBackupFilename = vm::getBackupFilename,
                    createBackup = vm::createBackup,
                    restoreBackup = vm::restoreBackup,
                )
                .Content()
        }
        entry<Screens.Settings.MangaDex> { screen ->
            val vm: MangaDexSettingsViewModel = viewModel()
            MangaDexSettingsScreen(
                    onNavigationIconClick = detailNavigationIconClick(screen),
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    mangaDexPreferences = vm.mangaDexPreference,
                    mangaDexSettingsState = vm.state.collectAsStateWithLifecycle().value,
                    createLoginUrl = vm::createLoginUrl,
                    deleteSavedFilters = vm::deleteAllBrowseFilters,
                    logout = vm::logout,
                )
                .Content()
        }
        entry<Screens.Settings.MergeSource> { screen ->
            val vm: MergeSettingsViewModel = viewModel()
            MergeSettingsScreen(
                    login = vm::login,
                    logout = vm::logout,
                    onNavigationIconClick = detailNavigationIconClick(screen),
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    loginEvent = vm.loginEvent,
                    komgaState = vm.komgaMergeScreenState.collectAsStateWithLifecycle().value,
                    suwayomiState = vm.suwayomiMergeScreenState.collectAsStateWithLifecycle().value,
                    uiState = vm.uiState.collectAsStateWithLifecycle().value,
                    onSuwayomiLoginModeChanged = vm::setSuwayomiLoginMode,
                    onMarkLocalNetworkAccessRequested = vm::markLocalNetworkAccessRequested,
                )
                .Content()
        }
        entry<Screens.Settings.Reader> { screen ->
            val vm: ReaderSettingsViewModel = viewModel()
            ReaderSettingsScreen(
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    readerPreferences = vm.readerPreferences,
                    onNavigationIconClick = detailNavigationIconClick(screen),
                )
                .Content()
        }

        entry<Screens.Settings.Downloads> { screen ->
            val vm: DownloadSettingsViewModel = viewModel()

            DownloadSettingsScreen(
                    uiState = vm.uiState.collectAsStateWithLifecycle().value,
                    readerPreferences = vm.readerPreferences,
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    allCategories = vm.allCategories.collectAsStateWithLifecycle().value,
                    onDownloadOnlyOverUnmeteredChanged = vm::setDownloadOnlyOverUnmetered,
                    onSaveChaptersAsCBZChanged = vm::setSaveChaptersAsCBZ,
                    onRemoveAfterMarkedAsReadChanged = vm::setRemoveAfterMarkedAsRead,
                    onRemoveAfterReadSlotsChanged = vm::setRemoveAfterReadSlots,
                    onDownloadNewChaptersChanged = vm::setDownloadNewChapters,
                    onDownloadNewChapterCategoriesChanged = vm::setDownloadNewChapterCategories,
                    onAutoDownloadWhileReadingChanged = vm::setAutoDownloadWhileReading,
                    onDeleteRemovedChaptersChanged = vm::setDeleteRemovedChapters,
                    onNavigationIconClick = detailNavigationIconClick(screen),
                )
                .Content()
        }

        entry<Screens.Settings.Tracking> { screen ->
            val vm: TrackingSettingsViewModel = viewModel()

            TrackingSettingsScreen(
                    trackingScreenState = vm.state.collectAsStateWithLifecycle().value,
                    onAutoUpdateTrackChanged = vm::setAutoUpdateTrack,
                    onTrackMarkedAsReadChanged = vm::setTrackMarkedAsRead,
                    onSyncChaptersWithTrackerChanged = vm::setSyncChaptersWithTracker,
                    onAutoTrackContentRatingSelectionsChanged =
                        vm::setAutoTrackContentRatingSelections,
                    createMangaBakaAuthUrl = vm::createMangaBakaAuthUrl,
                    updateAutoAddTrack = vm::updateAutoAddTrack,
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    loginEvent = vm.loginEvent,
                    login = vm::login,
                    logout = vm::logout,
                    onNavigationIconClick = detailNavigationIconClick(screen),
                )
                .Content()
        }
        entry<Screens.Settings.Security> { screen ->
            SecuritySettingsScreen(
                    securityPreferences = settingsVm.securityPreferences,
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    onNavigationIconClick = detailNavigationIconClick(screen),
                )
                .Content()
        }
        entry<Screens.Settings.Advanced> { screen ->
            val vm: AdvancedSettingsViewModel = viewModel()

            AdvancedSettingsScreen(
                    uiState = vm.uiState.collectAsStateWithLifecycle().value,
                    readerPreferences = vm.readerPreferences,
                    networkPreferences = vm.networkPreference,
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    toastEvent = vm.toastEvent,
                    onSendCrashReportsChanged = vm::setSendCrashReports,
                    dumpCrashLogs = vm::dumpCrashLogs,
                    clearWebViewData = vm::clearWebViewData,
                    clearNetworkCookies = vm::clearNetworkCookies,
                    clearDatabase = vm::clearDatabase,
                    cleanupDownloads = vm::cleanupDownloads,
                    reindexDownloads = vm::reindexDownloads,
                    dedupeCategories = vm::dedupeCategories,
                    libraryRepairConfirm = vm.libraryRepairConfirm,
                    checkLibraryRepair = vm::checkLibraryRepair,
                    startLibraryRepair = vm::startLibraryRepair,
                    dismissLibraryRepair = vm::dismissLibraryRepair,
                    onNavigationIconClick = detailNavigationIconClick(screen),
                )
                .Content()
        }

        entry<Screens.Settings.Debug> { screen ->
            val vm: DebugSettingsViewModel = viewModel()

            DebugSettingsScreen(
                    toastEvent = vm.toastEvent,
                    incognitoMode = settingsVm.securityPreferences.incognitoMode().get(),
                    unfollowAllLibraryManga = vm::unfollowAllLibraryManga,
                    removeAllMangaWithStatusOnMangaDex = vm::removeAllMangaWithStatusOnMangaDex,
                    clearAllManga = vm::clearAllManga,
                    clearAllTrackers = vm::clearAllTrackers,
                    clearAllCategories = vm::clearAllCategories,
                    onNavigationIconClick = detailNavigationIconClick(screen),
                )
                .Content()
        }
    }

    if (isTablet) {
        Row(modifier = Modifier.fillMaxSize()) {
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.weight(1f),
                onBack = { closeSettingsScreen(backStack) },
                entryDecorators =
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                transitionSpec = {
                    slideInHorizontally(
                        animationSpec = animationSpec,
                        initialOffsetX = { it / 4 },
                    ) + fadeIn(animationSpec = fadeSpec) togetherWith
                        fadeOut(animationSpec = fadeSpec)
                },
                popTransitionSpec = {
                    fadeIn(animationSpec = fadeSpec) togetherWith
                        slideOutHorizontally(
                            animationSpec = animationSpec,
                            targetOffsetX = { it / 4 },
                        ) + fadeOut(animationSpec = fadeSpec)
                },
                predictivePopTransitionSpec = {
                    fadeIn(animationSpec = fadeSpec) togetherWith
                        slideOutHorizontally(
                            animationSpec = animationSpec,
                            targetOffsetX = { it / 4 },
                        ) + fadeOut(animationSpec = fadeSpec)
                },
                entryProvider = entryProvider,
            )

            NavDisplay(
                backStack = detailBackStack,
                modifier = Modifier.weight(2f),
                onBack = { closeSettingsScreen(detailBackStack) },
                entryDecorators =
                    listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                transitionSpec = {
                    fadeIn(animationSpec = fadeSpec) togetherWith fadeOut(animationSpec = fadeSpec)
                },
                popTransitionSpec = {
                    fadeIn(animationSpec = fadeSpec) togetherWith fadeOut(animationSpec = fadeSpec)
                },
                predictivePopTransitionSpec = {
                    fadeIn(animationSpec = fadeSpec) togetherWith fadeOut(animationSpec = fadeSpec)
                },
                entryProvider = entryProvider,
            )
        }
    } else {
        NavDisplay(
            backStack = backStack,
            onBack = { closeSettingsScreen(backStack) },
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
            transitionSpec = {
                slideInHorizontally(animationSpec = animationSpec, initialOffsetX = { it / 4 }) +
                    fadeIn(animationSpec = fadeSpec) togetherWith fadeOut(animationSpec = fadeSpec)
            },
            popTransitionSpec = {
                fadeIn(animationSpec = fadeSpec) togetherWith
                    slideOutHorizontally(
                        animationSpec = animationSpec,
                        targetOffsetX = { it / 4 },
                    ) + fadeOut(animationSpec = fadeSpec)
            },
            predictivePopTransitionSpec = {
                fadeIn(animationSpec = fadeSpec) togetherWith
                    slideOutHorizontally(
                        animationSpec = animationSpec,
                        targetOffsetX = { it / 4 },
                    ) + fadeOut(animationSpec = fadeSpec)
            },
            entryProvider = entryProvider,
        )
    }
}

/** The screens Settings opens with: the list, then the screen a link asked for. */
internal fun startingSettingsScreens(deepLink: NavKey?): List<NavKey> =
    listOfNotNull(Screens.Settings.Main(), deepLink)

/**
 * Puts the open screens where the window shows them. A wide window keeps the list in [backStack]
 * and the rest in [detailBackStack]. A narrow one has a single pane, so the rest moves onto
 * [backStack], except General, which is what the detail pane shows by default.
 *
 * This also runs when the activity is recreated. It moves the screens instead of copying them,
 * because a copy left in the other stack would open again after the user closed it.
 */
internal fun arrangeSettingsScreens(
    isTablet: Boolean,
    backStack: MutableList<NavKey>,
    detailBackStack: MutableList<NavKey>,
) {
    if (isTablet) {
        // If switching from Phone to Tablet
        if (backStack.size > 1) {
            val items = backStack.drop(1)
            backStack.clear()
            backStack.add(Screens.Settings.Main())

            detailBackStack.clear()
            detailBackStack.addAll(items)
        }
    } else {
        // If switching from Tablet to Phone
        if (detailBackStack.isNotEmpty() && detailBackStack.last() !is Screens.Settings.General) {
            val items = detailBackStack.toList()
            detailBackStack.clear()
            detailBackStack.add(Screens.Settings.General)

            backStack.clear()
            backStack.add(Screens.Settings.Main())
            backStack.addAll(items)
        }
    }
}

/**
 * Opens [screen] on top of [from]. Does nothing when another screen is already there, because the
 * rows of [from] still take taps while it slides in and a double tap would open it twice.
 */
internal fun openSettingsScreen(backStack: MutableList<NavKey>, from: NavKey, screen: NavKey) {
    if (backStack.lastOrNull() == from) {
        backStack.add(screen)
    }
}

/**
 * Closes the open screen, unless it is the only one left. An arrow passes its own screen as [from],
 * because it still takes taps while that screen slides out and a second tap would close the screen
 * below.
 *
 * This must not leave Settings through onBackPressed. NavDisplay's back handler stays enabled until
 * the next frame, so with nothing below Settings, a second Back in the same frame would come back
 * here in an endless loop.
 */
internal fun closeSettingsScreen(
    backStack: MutableList<NavKey>,
    from: NavKey? = backStack.lastOrNull(),
) {
    if (backStack.size > 1 && backStack.lastOrNull() == from) {
        backStack.removeLastOrNull()
    }
}

@SuppressLint("InlinedApi")
fun manageNotificationClick(context: Context) {
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    context.startActivity(intent)
}
