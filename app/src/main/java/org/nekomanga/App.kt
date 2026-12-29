package org.nekomanga

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebView
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.work.Configuration
import coil3.SingletonImageLoader
import eu.kanade.tachiyomi.AppModule
import eu.kanade.tachiyomi.Migrations
import eu.kanade.tachiyomi.PreferenceModule
import eu.kanade.tachiyomi.crash.CrashActivity
import eu.kanade.tachiyomi.crash.GlobalExceptionHandler
import eu.kanade.tachiyomi.crash.VisibleActivityTracker
import eu.kanade.tachiyomi.crash.currentProcessName
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.cache.StartupCacheCleaner
import eu.kanade.tachiyomi.data.coil.coilImageLoader
import eu.kanade.tachiyomi.data.notification.NotificationHandler
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.ui.reader.coil.ReaderPageFetcher
import eu.kanade.tachiyomi.ui.reader.coil.ReaderPageInterceptor
import eu.kanade.tachiyomi.ui.reader.coil.ReaderPageKeyer
import eu.kanade.tachiyomi.ui.reader.coil.ReaderPageSplitFetcher
import eu.kanade.tachiyomi.ui.reader.coil.ReaderPageSplitKeyer
import eu.kanade.tachiyomi.ui.security.SecureActivityDelegate
import eu.kanade.tachiyomi.util.manga.MangaCoverMetadata
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil
import eu.kanade.tachiyomi.util.system.launchIO
import eu.kanade.tachiyomi.util.system.notification
import java.security.Security
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.conscrypt.Conscrypt
import org.nekomanga.core.network.NetworkPreferences
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.domain.site.MangaDexPreferences
import org.nekomanga.logging.CrashReportingTree
import org.nekomanga.logging.DebugReportingTree
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.coil.ArtworkItemUiModelMapper
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.presentation.screens.library.LibraryViewModel
import tachiyomi.core.util.system.WebViewUtil
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

private const val ACTION_DISABLE_INCOGNITO_MODE = "tachi.action.DISABLE_INCOGNITO_MODE"

open class App :
    Application(), DefaultLifecycleObserver, SingletonImageLoader.Factory, Configuration.Provider {

    val preferences: PreferencesHelper by injectLazy()
    val networkPreferences: NetworkPreferences by injectLazy()
    val securityPreferences: SecurityPreferences by injectLazy()
    val mangaDexPreferences: MangaDexPreferences by injectLazy()
    private val coverCache: CoverCache by injectLazy()

    private val disableIncognitoReceiver = DisableIncognitoReceiver()

    @SuppressLint("LaunchActivityFromNotification")
    override fun onCreate() {
        super<Application>.onCreate()

        val activityTracker = VisibleActivityTracker()
        registerActivityLifecycleCallbacks(activityTracker)
        GlobalExceptionHandler.initialize(
            applicationContext,
            CrashActivity::class.java,
            currentProcessName(),
            activityTracker,
        )

        kotlin
            .runCatching { CookieManager.getInstance() }
            .onFailure {
                Toast.makeText(
                        applicationContext,
                        "Error! App requires WebView to be installed",
                        Toast.LENGTH_LONG,
                    )
                    .show()
            }

        // TLS 1.3 support for Android < 10
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Security.insertProviderAt(Conscrypt.newProvider(), 1)
        }

        // Avoid potential crashes
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val process = getProcessName()
            if (packageName != process) {
                kotlin.runCatching { WebView.setDataDirectorySuffix(process) }
            }
        }

        Injekt.importModule(PreferenceModule(this))
        Migrations.migrateRetiredDohProvider(Injekt.get())
        Injekt.importModule(AppModule(this))

        if (!BuildConfig.DEBUG) {
            TimberKt.plant(CrashReportingTree())
        }
        // also plant a debug tree in prod if enabled
        if (BuildConfig.DEBUG || networkPreferences.verboseLogging().get()) {
            TimberKt.plant(DebugReportingTree())
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(this)

        ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.Default) {
            setupNotificationChannels()
            MangaCoverMetadata.load()
        }

        val startedAt = System.currentTimeMillis()
        ProcessLifecycleOwner.get().lifecycleScope.launchIO {
            StartupCacheCleaner(cacheDir, coverCache).clean(startedAt)
        }

        preferences
            .nightMode()
            .changes()
            .onEach { AppCompatDelegate.setDefaultNightMode(it) }
            .launchIn((ProcessLifecycleOwner.get().lifecycleScope))

        // Show notification to disable Incognito Mode when it's enabled
        securityPreferences
            .incognitoMode()
            .changes()
            .onEach { enabled ->
                val notificationManager = NotificationManagerCompat.from(this)
                if (enabled) {
                    disableIncognitoReceiver.register()
                    val notification =
                        notification(Notifications.CHANNEL_INCOGNITO_MODE) {
                            val incogText = getString(R.string.incognito_mode)
                            setContentTitle(incogText)
                            setContentText(getString(R.string.turn_off_, incogText))
                            setSmallIcon(R.drawable.ic_incognito_24dp)
                            setOngoing(true)

                            val pendingIntent =
                                PendingIntent.getBroadcast(
                                    this@App,
                                    0,
                                    Intent(ACTION_DISABLE_INCOGNITO_MODE),
                                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
                                )
                            setContentIntent(pendingIntent)
                        }
                    if (
                        ActivityCompat.checkSelfPermission(
                            this,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        return@onEach
                    }
                    notificationManager.notify(Notifications.ID_INCOGNITO_MODE, notification)
                } else {
                    disableIncognitoReceiver.unregister()
                    notificationManager.cancel(Notifications.ID_INCOGNITO_MODE)
                }
            }
            .launchIn(ProcessLifecycleOwner.get().lifecycleScope)

        // Show notification when the user has been unexpectedly signed out of MangaDex
        // (auth refresh rejected). Checked once at startup and cleared so the notification
        // is only shown once.
        if (mangaDexPreferences.unexpectedLogout().get()) {
            mangaDexPreferences.unexpectedLogout().set(false)
            val notificationManager = NotificationManagerCompat.from(this)
            if (
                ActivityCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                val pendingIntent = NotificationHandler.openMangaDexSettingsPendingActivity(this)
                val body = getString(R.string.mangadex_session_expired_body)
                val notification =
                    notification(Notifications.Channel.Authentication) {
                        setContentTitle(getString(R.string.mangadex_session_expired_title))
                        setContentText(body)
                        setStyle(NotificationCompat.BigTextStyle().bigText(body))
                        setSmallIcon(R.drawable.ic_neko_notification)
                        setContentIntent(pendingIntent)
                        setAutoCancel(true)
                        priority = NotificationCompat.PRIORITY_HIGH
                    }
                notificationManager.notify(
                    Notifications.Id.Authentication.SessionExpired,
                    notification,
                )
            }
        }
    }

    override fun onPause(owner: LifecycleOwner) {
        if (!AuthenticatorUtil.isAuthenticating && securityPreferences.lockAfter().get() >= 0) {
            SecureActivityDelegate.locked = true
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        LibraryViewModel.onLowMemory()
        FeedViewModel.onLowMemory()
    }

    override fun getPackageName(): String {
        try {
            // Override the value passed as X-Requested-With in WebView requests
            val stackTrace = Looper.getMainLooper().thread.stackTrace
            val isChromiumCall = stackTrace.any { trace ->
                trace.className.lowercase() in
                    setOf("org.chromium.base.buildinfo", "org.chromium.base.apkinfo") &&
                    trace.methodName.lowercase() in setOf("getall", "getpackagename", "<init>")
            }

            if (isChromiumCall) return WebViewUtil.spoofedPackageName(applicationContext)
        } catch (e: Exception) {
            TimberKt.e(e) { "Failed to spoof package name" }
        }

        return super.getPackageName()
    }

    override fun newImageLoader(context: Context) =
        coilImageLoader(context) {
            add(ArtworkItemUiModelMapper())
            add(ReaderPageKeyer())
            add(ReaderPageSplitKeyer())
            add(ReaderPageFetcher.Factory())
            add(ReaderPageSplitFetcher.Factory())
            add(ReaderPageInterceptor())
        }

    // WorkManager starts on first use with this configuration, which comes after onCreate. Its
    // startup initializer (removed in the manifest) runs before onCreate, so a worker resumed at
    // process start could read Injekt before onCreate imports the modules.
    override val workManagerConfiguration: Configuration by lazy {
        Configuration.Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.DEBUG else Log.INFO)
            .build()
    }

    protected open fun setupNotificationChannels() {
        Notifications.createChannels(this)
    }

    private inner class DisableIncognitoReceiver : BroadcastReceiver() {
        private var registered = false

        override fun onReceive(context: Context, intent: Intent) {
            securityPreferences.incognitoMode().set(false)
        }

        fun register() {
            if (!registered) {
                ContextCompat.registerReceiver(
                    this@App,
                    this,
                    IntentFilter(ACTION_DISABLE_INCOGNITO_MODE),
                    ContextCompat.RECEIVER_EXPORTED,
                )
                registered = true
            }
        }

        fun unregister() {
            if (registered) {
                unregisterReceiver(this)
                registered = false
            }
        }
    }
}
