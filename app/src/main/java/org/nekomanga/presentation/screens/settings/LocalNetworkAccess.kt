package org.nekomanga.presentation.screens.settings

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import eu.kanade.tachiyomi.data.database.models.MergeType
import eu.kanade.tachiyomi.util.system.getActivity
import eu.kanade.tachiyomi.util.system.hasPermission

/** What the Local network access row on the Merge source screen shows. */
internal enum class LocalNetworkRow {
    /** Neko has the access it needs, or the device runs Android 16 or older. */
    Hidden,
    /** A tap asks for the permission. */
    Ask,
    /** The system no longer shows its dialog, so a tap opens Neko's app settings. */
    OpenSettings,
}

/**
 * Whether Neko may connect to a Komga or Suwayomi server on the local network. Android 17 blocks
 * those connections for apps that target API 37 until the user grants ACCESS_LOCAL_NETWORK.
 *
 * @property sdkInt the device's API level, passed in so tests can cover Android 16 and 17.
 * @property wontAskAgain true when a request was denied and the system won't show its dialog again.
 */
internal data class LocalNetworkAccessState(
    val sdkInt: Int,
    val granted: Boolean,
    val wontAskAgain: Boolean = false,
) {
    /** True while Sign in has to ask for the permission before it opens the sign-in dialog. */
    val needsPermission: Boolean
        get() = sdkInt >= Build.VERSION_CODES.CINNAMON_BUN && !granted

    val row: LocalNetworkRow
        get() =
            when {
                !needsPermission -> LocalNetworkRow.Hidden
                wontAskAgain -> LocalNetworkRow.OpenSettings
                else -> LocalNetworkRow.Ask
            }

    /** The state after a permission request answered [granted]. */
    fun afterRequest(granted: Boolean, shouldShowRationale: Boolean): LocalNetworkAccessState =
        copy(granted = granted, wontAskAgain = !granted && !shouldShowRationale)

    /**
     * The state after the screen resumes. Only a request result, or the saved request flag when the
     * screen opens, can tell that the system stopped asking, because
     * shouldShowRequestPermissionRationale is also false before the first request.
     */
    fun afterResume(granted: Boolean, shouldShowRationale: Boolean): LocalNetworkAccessState =
        copy(granted = granted, wontAskAgain = wontAskAgain && !granted && !shouldShowRationale)
}

/**
 * Holds the [LocalNetworkAccessState] of the Merge source screen. The row and both Sign in buttons
 * share one holder, so a denial from any of them updates the row.
 */
@Stable
internal class LocalNetworkAccess(
    initial: LocalNetworkAccessState,
    private val isGranted: () -> Boolean,
    private val shouldShowRationale: () -> Boolean,
    private val markRequested: () -> Unit,
) {
    var state: LocalNetworkAccessState by mutableStateOf(initial)
        private set

    /**
     * Applies the answer to a request launched from the row or a Sign in button, and saves that
     * Neko asked.
     */
    fun onRequestResult(granted: Boolean) {
        markRequested()
        state = state.afterRequest(granted, shouldShowRationale())
    }

    /**
     * Checks the permission again, since the user can change it in app settings. Below Android 17
     * it checks nothing.
     */
    fun refresh() {
        if (state.sdkInt < Build.VERSION_CODES.CINNAMON_BUN) return
        state = state.afterResume(isGranted(), shouldShowRationale())
    }

    companion object {
        /**
         * The holder for a newly opened screen. Below Android 17 it calls none of the checks, since
         * the row stays hidden whatever they return. [wasRequested] is true once Neko has asked for
         * the permission, so a screen opened after the system stopped asking points to app settings
         * at once.
         */
        fun create(
            sdkInt: Int,
            isGranted: () -> Boolean,
            shouldShowRationale: () -> Boolean,
            wasRequested: () -> Boolean,
            markRequested: () -> Unit,
        ): LocalNetworkAccess {
            val initial =
                if (sdkInt < Build.VERSION_CODES.CINNAMON_BUN) {
                    LocalNetworkAccessState(sdkInt, granted = false)
                } else {
                    val granted = isGranted()
                    LocalNetworkAccessState(
                        sdkInt,
                        granted = granted,
                        wontAskAgain = !granted && wasRequested() && !shouldShowRationale(),
                    )
                }
            return LocalNetworkAccess(initial, isGranted, shouldShowRationale, markRequested)
        }
    }
}

/**
 * The [LocalNetworkAccess] of the current screen, checked again on each resume.
 * [hasRequestedLocalNetworkAccess] reports whether Neko has asked for the permission across screens
 * and restarts, and [onMarkLocalNetworkAccessRequested] saves that state.
 */
@Composable
internal fun rememberLocalNetworkAccess(
    hasRequestedLocalNetworkAccess: Boolean,
    onMarkLocalNetworkAccessRequested: () -> Unit,
): LocalNetworkAccess {
    val context = LocalContext.current
    val currentHasRequested by rememberUpdatedState(hasRequestedLocalNetworkAccess)
    val currentOnMarkRequested by rememberUpdatedState(onMarkLocalNetworkAccessRequested)
    val access = remember {
        LocalNetworkAccess.create(
            sdkInt = Build.VERSION.SDK_INT,
            isGranted = { context.hasPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) },
            shouldShowRationale = {
                context.getActivity()?.let {
                    ActivityCompat.shouldShowRequestPermissionRationale(
                        it,
                        Manifest.permission.ACCESS_LOCAL_NETWORK,
                    )
                } ?: false
            },
            wasRequested = { currentHasRequested },
            markRequested = { currentOnMarkRequested() },
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner.lifecycle, access) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) access.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return access
}

/**
 * True when [mergeType] is Komga or Suwayomi and [LocalNetworkAccessState.needsPermission] holds,
 * so a failed request to it should point to Local network access. It cannot tell a blocked
 * connection from a server that is down, since Android 17 typically reports the block as a timeout.
 */
internal fun needsLocalNetworkHint(mergeType: MergeType?, sdkInt: Int, granted: Boolean): Boolean =
    (mergeType == MergeType.Komga || mergeType == MergeType.Suwayomi) &&
        LocalNetworkAccessState(sdkInt, granted).needsPermission

/** [needsLocalNetworkHint] for this device. Below Android 17 it checks no permission. */
internal fun Context.needsLocalNetworkHint(mergeType: MergeType?): Boolean {
    val sdkInt = Build.VERSION.SDK_INT
    val granted =
        sdkInt >= Build.VERSION_CODES.CINNAMON_BUN &&
            hasPermission(Manifest.permission.ACCESS_LOCAL_NETWORK)
    return needsLocalNetworkHint(mergeType, sdkInt, granted)
}
