package eu.kanade.tachiyomi.data.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.preference.PreferenceManager
import eu.kanade.tachiyomi.util.system.toast
import org.nekomanga.R

class AppUpdateBroadcast : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (AppDownloadInstallJob.PACKAGE_INSTALLED_ACTION == intent.action) {
            val extras = intent.extras ?: return
            when (val status = extras.getInt(PackageInstaller.EXTRA_STATUS)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirmIntent = extras[Intent.EXTRA_INTENT] as? Intent ?: return
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val sessionId = extras.getInt(PackageInstaller.EXTRA_SESSION_ID, -1)
                    AppDownloadInstallJob.onUserActionRequired(context, sessionId)
                    AppUpdateNotifier(context).onInstallNeedsConfirm(confirmIntent, sessionId)
                    // Android blocks this start while Neko is not on screen, so the prompt above
                    // stays as the way to confirm
                    context.startActivity(confirmIntent)
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
                    prefs.edit {
                        remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY)
                        remove(AppDownloadInstallJob.USER_ACTION_SESSION_KEY)
                    }
                    val notifyOnInstall =
                        extras.getBoolean(AppDownloadInstallJob.EXTRA_NOTIFY_ON_INSTALL, false)
                    try {
                        if (notifyOnInstall) {
                            AppUpdateNotifier(context).onInstallFinished()
                        }
                    } finally {
                        AppDownloadInstallJob.stop(context)
                    }
                }
                PackageInstaller.STATUS_FAILURE,
                PackageInstaller.STATUS_FAILURE_ABORTED,
                PackageInstaller.STATUS_FAILURE_BLOCKED,
                PackageInstaller.STATUS_FAILURE_CONFLICT,
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
                PackageInstaller.STATUS_FAILURE_INVALID,
                PackageInstaller.STATUS_FAILURE_STORAGE -> {
                    if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                        // waitForInstall keeps the flag while a session waits for the user, and
                        // a confirmed install can fail after that
                        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
                        prefs.edit {
                            remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY)
                            remove(AppDownloadInstallJob.USER_ACTION_SESSION_KEY)
                        }
                        context.toast(R.string.could_not_install_update)
                        val uri =
                            intent.getStringExtra(AppDownloadInstallJob.EXTRA_FILE_URI) ?: return
                        val appUpdateNotifier = AppUpdateNotifier(context)
                        appUpdateNotifier.cancelInstallNotification()
                        appUpdateNotifier.onInstallError(uri.toUri())
                        AppDownloadInstallJob.onInstallFailed(
                            extras.getInt(PackageInstaller.EXTRA_SESSION_ID, -1),
                        )
                    } else if (
                        AppDownloadInstallJob.isWaitingForUser(
                            context,
                            extras.getInt(PackageInstaller.EXTRA_SESSION_ID, -1),
                        )
                    ) {
                        // The user declined the confirm screen, so offer the APK again
                        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
                        prefs.edit { remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY) }
                        val uri =
                            intent.getStringExtra(AppDownloadInstallJob.EXTRA_FILE_URI) ?: return
                        val appUpdateNotifier = AppUpdateNotifier(context)
                        appUpdateNotifier.cancelInstallNotification()
                        appUpdateNotifier.onDownloadFinished(uri.toUri())
                    }
                }
            }
        } else if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val notifyOnInstall =
                prefs.getBoolean(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY, false)
            prefs.edit {
                remove(AppDownloadInstallJob.NOTIFY_ON_INSTALL_KEY)
                // Android cleared the prompt of any session that waited for the user
                remove(AppDownloadInstallJob.USER_ACTION_SESSION_KEY)
            }
            if (notifyOnInstall) {
                AppUpdateNotifier(context).onInstallFinished()
            }
        }
    }
}
