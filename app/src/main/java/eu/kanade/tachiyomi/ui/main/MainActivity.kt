package eu.kanade.tachiyomi.ui.main

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.filled.AccessTimeFilled
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.work.WorkInfo
import androidx.work.WorkManager
import eu.kanade.tachiyomi.Migrations
import eu.kanade.tachiyomi.crash.shareCrashReport
import eu.kanade.tachiyomi.data.cache.ChapterCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.updater.RELEASE_URL
import eu.kanade.tachiyomi.ui.base.activity.BaseMainActivity
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.security.SecureActivityDelegate
import eu.kanade.tachiyomi.util.chapter.ChapterItemSort
import eu.kanade.tachiyomi.util.chapter.isAvailable
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.view.setComposeContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.nekomanga.BuildConfig
import org.nekomanga.core.R
import org.nekomanga.data.database.repository.ChapterRepository
import org.nekomanga.data.database.repository.MangaRepository
import org.nekomanga.domain.chapter.toSimpleChapter
import org.nekomanga.domain.navigation.SideNavMode
import org.nekomanga.domain.storage.StoragePreferences
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.components.dialog.AppUpdateDialog
import org.nekomanga.presentation.components.dialog.CrashReportDialog
import org.nekomanga.presentation.components.dialog.WhatsNewDialog
import org.nekomanga.presentation.screens.MainScreen
import org.nekomanga.presentation.screens.Screens
import org.nekomanga.presentation.screens.main.BottomBar
import org.nekomanga.presentation.screens.main.NavigationSideBar
import org.nekomanga.presentation.screens.openLink
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

class MainActivity : BaseMainActivity() {

    private val viewModel: MainActivityViewModel by viewModels()
    private val storagePreferences: StoragePreferences by injectLazy()
    private val chapterCache: ChapterCache by injectLazy()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // When a notification started Neko, the launcher puts a second MainActivity on top. Close
        // it, so that the screen the user left shows again.
        if (
            !isTaskRoot &&
                intent.action == Intent.ACTION_MAIN &&
                intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        ) {
            finish()
            return
        }
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Force the 3-button navigation bar to be transparent
            // See:
            // https://developer.android.com/develop/ui/views/layout/edge-to-edge#create-transparent
            window.isNavigationBarContrastEnforced = false
        }

        // An intent must open its link only once. Android sends the first one again when it makes
        // the activity new, for example after a rotation, and when Recents starts a closed Neko.
        val isUsedIntent =
            savedInstanceState != null ||
                intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val isInitialDeepLink = !isUsedIntent && isDeepLink(intent)
        val isBenchmark = intent.getBooleanExtra("is_benchmark", false)

        val startingScreen =
            if (!viewModel.preferences.hasShownOnboarding().get() && !isBenchmark) {
                Screens.Onboarding
            } else {
                startingTabScreen(
                    startingTab = viewModel.preferences.startingTab().get(),
                    lastUsedTab = viewModel.preferences.lastUsedStartingTab().get(),
                )
            }

        if (!isUsedIntent) {
            handleDeepLink(intent)
        }

        if (Migrations.upgrade(viewModel.preferences)) {
            if (!BuildConfig.DEBUG && !isBenchmark) {
                viewModel.setWhatsNewDialog(true)
            }
        }

        // Fresh launch only, so a rotation or a restore after process death keeps the pages.
        if (savedInstanceState == null && storagePreferences.autoClearChapterCache().get()) {
            lifecycleScope.launchIO { chapterCache.clear() }
        }

        setComposeContent {
            val mainScreenState by viewModel.mainScreenState.collectAsStateWithLifecycle()

            val lifecycleOwner = LocalLifecycleOwner.current

            val backStack =
                rememberNavBackStack(
                    if (isInitialDeepLink) Screens.Loading(false) else startingScreen,
                )

            val selectedItemIndex =
                remember(backStack.lastOrNull()) {
                    when (backStack.lastOrNull()) {
                        is Screens.Library -> 0
                        is Screens.Feed -> 1
                        is Screens.Browse -> 2
                        else -> -1
                    }
                }

            var libraryUpdating by remember { mutableStateOf(false) }
            var downloaderRunning by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                lifecycleScope.launch {
                    repeatOnLifecycle(Lifecycle.State.STARTED) {
                        WorkManager.getInstance(this@MainActivity)
                            .getWorkInfosByTagFlow(LibraryUpdateJob.TAG)
                            .map { workInfoList ->
                                workInfoList.any { it.state == WorkInfo.State.RUNNING }
                            }
                            .collect { running -> libraryUpdating = running }
                    }
                }
                lifecycleScope.launch {
                    repeatOnLifecycle(Lifecycle.State.STARTED) {
                        viewModel.downloadManager.isDownloaderRunning.collect { running ->
                            downloaderRunning = running
                        }
                    }
                }
            }

            val lastUsedTab = lastUsedTab(backStack)

            // Save the tab when it opens. When the user leaves Neko, another screen can be open.
            LifecycleResumeEffect(lastUsedTab) {
                if (lastUsedTab != null) viewModel.saveLastUsedTab(lastUsedTab)
                onPauseOrDispose {}
            }

            DisposableEffect(lifecycleOwner) {
                // Create an observer
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_DESTROY) {
                        viewModel.saveExtras()
                    }
                }

                // Add the observer to the lifecycle
                lifecycleOwner.lifecycle.addObserver(observer)

                // When the composable leaves the composition, remove the observer
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val deepLink by viewModel.deepLinkScreen.collectAsStateWithLifecycle()

            LaunchedEffect(deepLink) {
                if (deepLink != null) {
                    openLink(backStack, deepLink!!, startingScreen.takeIf { isTaskRoot })
                    viewModel.consumeDeepLink()
                }
            }

            if (mainScreenState.showWhatsNewDialog) {
                WhatsNewDialog(
                    onDismissRequest = { viewModel.setWhatsNewDialog(false) },
                    onSeeWhatsNewClick = {
                        val intent = Intent(Intent.ACTION_VIEW, RELEASE_URL.toUri())
                        startActivity(intent)
                    },
                )
            }

            mainScreenState.pendingCrashReport?.let { report ->
                CrashReportDialog(
                    onDismissRequest = { viewModel.dismissCrashReport() },
                    onShareClick = {
                        viewModel.dismissCrashReport()
                        shareCrashReport(report)
                    },
                )
            }

            val windowSizeClass = calculateWindowSizeClass(this)
            val navItems =
                listOf(
                    NavigationItem(
                        screen = Screens.Library(),
                        title = stringResource(R.string.library),
                        unselectedIcon = Icons.AutoMirrored.Outlined.LibraryBooks,
                        selectedIcon = Icons.AutoMirrored.Filled.LibraryBooks,
                    ),
                    NavigationItem(
                        screen = Screens.Feed,
                        title = stringResource(R.string.feed),
                        unselectedIcon = Icons.Outlined.AccessTime,
                        selectedIcon = Icons.Filled.AccessTimeFilled,
                    ),
                    NavigationItem(
                        screen = Screens.Browse(),
                        title = stringResource(R.string.browse),
                        unselectedIcon = Icons.Outlined.Explore,
                        selectedIcon = Icons.Filled.Explore,
                    ),
                )

            val showNavigationRail =
                remember(windowSizeClass.widthSizeClass, mainScreenState.sideNavMode) {
                    when {
                        mainScreenState.sideNavMode == SideNavMode.Always -> true
                        mainScreenState.sideNavMode == SideNavMode.Never -> false
                        else -> windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact
                    }
                }

            val navigationRail: @Composable () -> Unit = {
                if (showNavigationRail) {
                    NavigationSideBar(
                        items = navItems,
                        sideNavAlignment = mainScreenState.sideNavAlignment,
                        libraryUpdating = libraryUpdating,
                        downloaderRunning = downloaderRunning,
                        selectedItemIndex = selectedItemIndex,
                        onNavigate = { screen ->
                            backStack.clear()
                            backStack.add(screen)
                        },
                    )
                }
            }

            val bottomBar: @Composable () -> Unit = {
                if (!showNavigationRail) {
                    BottomBar(
                        items = navItems,
                        libraryUpdating = libraryUpdating,
                        downloaderRunning = downloaderRunning,
                        selectedItemIndex = selectedItemIndex,
                        onNavigate = { screen ->
                            backStack.clear()
                            backStack.add(screen)
                        },
                    )
                }
            }

            MainScreen(
                backStack = backStack,
                windowSizeClass = windowSizeClass,
                incognitoMode = mainScreenState.incognitoMode,
                incognitoClick = viewModel::toggleIncoginito,
                onboardingCompleted = viewModel::onboardingCompleted,
                navigationRail = navigationRail,
                bottomBar = bottomBar,
            )

            if (mainScreenState.appUpdateResult != null) {
                AppUpdateDialog(
                    release = mainScreenState.appUpdateResult!!.release,
                    onDismissRequest = { viewModel.consumeAppUpdateResult() },
                    onConfirm = { release -> viewModel.downloadUpdate(release) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    private fun handleDeepLink(intent: Intent?) {
        if (intent == null) {
            return
        }

        var deepLinkScreens: List<NavKey>? = null

        // clear the notification
        val notificationId = intent.getIntExtra(DeepLinks.Extras.NotificationId, -1)
        if (notificationId > -1) {
            NotificationReceiver.dismissNotification(
                applicationContext,
                notificationId,
                intent.getIntExtra(DeepLinks.Extras.GroupId, 0),
            )
        }
        when (intent.action) {
            DeepLinks.Actions.UpdateNotes -> {
                val extras = intent.extras ?: return
                val downloadUrl = extras.getString(DeepLinks.Extras.AppUpdateUrl) ?: return
                val notes = extras.getString(DeepLinks.Extras.AppUpdateNotes) ?: return
                val releaseUrl = extras.getString(DeepLinks.Extras.AppUpdateReleaseUrl) ?: return
                val version = extras.getString(DeepLinks.Extras.AppUpdateVersion) ?: ""
                viewModel.addAppUpdateResult(downloadUrl, notes, releaseUrl, version)
            }
            Intent.ACTION_SEARCH,
            Intent.ACTION_SEND,
            "com.google.android.gms.actions.SEARCH_ACTION" -> {
                TimberKt.tag("DeepLink").d("Action Search Intent")
                // If the intent match the "standard" Android search intent
                // or the Google-specific search intent (triggered by saying or typing "search
                // *query* on *Tachiyomi*" in Google Search/Google Assistant)

                // Get the search query provided in extras, and if not null, perform a global search
                // with it.
                val query =
                    intent.getStringExtra(SearchManager.QUERY)
                        ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                if (query != null && query.isNotEmpty()) {
                    deepLinkScreens = listOf(Screens.Browse(title = query))
                } else {
                    finish()
                }
            }
            DeepLinks.Intents.Search -> {
                val host = intent.data?.host
                val pathSegments = intent.data?.pathSegments
                if (host != null && pathSegments != null && pathSegments.size >= 1) {
                    val (path, id) =
                        if (pathSegments.size == 1) {
                            "" to pathSegments[0]
                        } else {
                            pathSegments[0] to pathSegments[1]
                        }
                    if (id != null && id.isNotEmpty()) {
                        deepLinkScreens = listOf(Screens.DeepLink(host, path, id))
                    }
                }
            }
            DeepLinks.Actions.Manga,
            DeepLinks.Actions.MangaBack -> {
                val extras = intent.extras ?: return
                val mangaId = extras.getLong(DeepLinks.Extras.MangaId)

                if (
                    intent.action == DeepLinks.Actions.MangaBack &&
                        viewModel.preferences.openChapterInShortcuts().get()
                ) {
                    val mangaId = extras.getLong(DeepLinks.Extras.MangaId)
                    if (mangaId != 0L) {
                        val chapterRepository: ChapterRepository = Injekt.get()
                        val mangaRepository: MangaRepository = Injekt.get()

                        val downloadManager = Injekt.get<DownloadManager>()
                        // The lookup can outlive this activity, so it uses the application context
                        val appContext = applicationContext
                        // A rotation stops lifecycleScope, and the new activity does not open the
                        // link again
                        viewModel.viewModelScope.launch(Dispatchers.Default) {
                            val chapters = chapterRepository.getChaptersForManga(mangaId)
                            mangaRepository.getMangaById(mangaId)?.let { manga ->
                                val availableChapters = chapters.filter {
                                    it.isAvailable(downloadManager, manga)
                                }
                                val nextUnreadChapter =
                                    ChapterItemSort()
                                        .getNextUnreadChapter(
                                            manga,
                                            availableChapters.map {
                                                it.toSimpleChapter()!!.toChapterItem()
                                            },
                                            false,
                                        )
                                if (nextUnreadChapter != null) {
                                    val activity =
                                        ReaderActivity.newIntent(
                                                appContext,
                                                manga,
                                                nextUnreadChapter.chapter.toDbChapter(),
                                            )
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    appContext.startActivity(activity)
                                }
                            }
                        }
                    }
                }
                if (intent.action == DeepLinks.Actions.MangaBack) {
                    SecureActivityDelegate.promptLockIfNeeded(this, true)
                }
                deepLinkScreens = listOf(Screens.Library(), Screens.Manga(mangaId))
            }

            DeepLinks.Actions.ReaderSettings -> {
                deepLinkScreens = listOf(Screens.Settings.Main(Screens.Settings.Reader))
            }

            DeepLinks.Actions.MangaDexSettings -> {
                deepLinkScreens = listOf(Screens.Settings.Main(Screens.Settings.MangaDex))
            }
        }
        if (deepLinkScreens != null) {
            viewModel.setDeepLink(deepLinkScreens)
        }
        setIntent(null)
    }

    private fun isDeepLink(intent: Intent?): Boolean {
        if (intent == null) return false

        return when (intent.action) {
            Intent.ACTION_SEARCH,
            Intent.ACTION_SEND,
            "com.google.android.gms.actions.SEARCH_ACTION",
            DeepLinks.Intents.Search,
            DeepLinks.Actions.Manga,
            DeepLinks.Actions.MangaBack,
            DeepLinks.Actions.ReaderSettings,
            DeepLinks.Actions.MangaDexSettings -> true
            else -> false
        }
    }

    companion object {
        fun openMangaIntent(context: Context, id: Long?, canReturnToMain: Boolean = false) =
            Intent(context, MainActivity::class.java).apply {
                action =
                    if (canReturnToMain) DeepLinks.Actions.MangaBack else DeepLinks.Actions.Manga
                putExtra(DeepLinks.Extras.MangaId, id)
            }

        fun openReaderSettings(context: Context) =
            Intent(context, MainActivity::class.java).apply {
                action = DeepLinks.Actions.ReaderSettings
            }
    }
}
