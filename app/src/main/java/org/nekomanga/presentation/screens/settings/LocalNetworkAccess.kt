package org.nekomanga.presentation.screens.settings

import android.Manifest
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
     * The state after the screen resumes. Only a request result can tell that the system stopped
     * asking, because shouldShowRequestPermissionRationale is also false before the first request.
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
) {
    var state: LocalNetworkAccessState by mutableStateOf(initial)
        private set

    /** Applies the answer to a request launched from the row or a Sign in button. */
    fun onRequestResult(granted: Boolean) {
        state = state.afterRequest(granted, shouldShowRationale())
    }

    /** Checks the permission again, since the user can change it in app settings. */
    fun refresh() {
        state = state.afterResume(isGranted(), shouldShowRationale())
    }

    companion object {
        /** Saves only [LocalNetworkAccessState.wontAskAgain]; restoring reads the grant again. */
        fun saver(
            sdkInt: Int,
            isGranted: () -> Boolean,
            shouldShowRationale: () -> Boolean,
        ): Saver<LocalNetworkAccess, Boolean> =
            Saver(
                save = { it.state.wontAskAgain },
                restore = { wontAskAgain ->
                    LocalNetworkAccess(
                        LocalNetworkAccessState(sdkInt, isGranted(), wontAskAgain),
                        isGranted,
                        shouldShowRationale,
                    )
                },
            )
    }
}

/** The [LocalNetworkAccess] of the current screen, checked again on each resume. */
@Composable
internal fun rememberLocalNetworkAccess(): LocalNetworkAccess {
    val context = LocalContext.current
    val isGranted = { context.hasPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) }
    val shouldShowRationale = {
        context.getActivity()?.let {
            ActivityCompat.shouldShowRequestPermissionRationale(
                it,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        } ?: false
    }
    val sdkInt = Build.VERSION.SDK_INT
    val access =
        rememberSaveable(saver = LocalNetworkAccess.saver(sdkInt, isGranted, shouldShowRationale)) {
            LocalNetworkAccess(
                LocalNetworkAccessState(sdkInt, isGranted()),
                isGranted,
                shouldShowRationale,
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
