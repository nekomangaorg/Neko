package org.nekomanga.presentation.screens.onboarding

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import eu.kanade.tachiyomi.util.system.launchRequestPackageInstallsPermission
import org.nekomanga.R
import org.nekomanga.logging.TimberKt
import org.nekomanga.presentation.theme.NekoTheme
import org.nekomanga.presentation.theme.Size
import org.nekomanga.presentation.theme.Themes
import org.nekomanga.presentation.theme.colorSchemeFromTheme

@Composable
fun PermissionStep(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val showNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    var installGranted by remember {
        mutableStateOf(context.packageManager.canRequestPackageInstalls())
    }

    var notificationGranted by remember {
        mutableStateOf(
            if (showNotificationPermission) {
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            },
        )
    }

    var batteryGranted by remember {
        mutableStateOf(
            context
                .getSystemService<PowerManager>()
                ?.isIgnoringBatteryOptimizations(context.packageName) ?: true,
        )
    }

    DisposableEffect(lifecycleOwner.lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                installGranted = context.packageManager.canRequestPackageInstalls()
                batteryGranted =
                    context
                        .getSystemService<PowerManager>()
                        ?.isIgnoringBatteryOptimizations(context.packageName) ?: true
                if (showNotificationPermission) {
                    notificationGranted =
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                            PackageManager.PERMISSION_GRANTED
                }
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionRequester =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
            onResult = { granted -> notificationGranted = granted },
        )

    PermissionStepContent(
        uiState =
            PermissionStepUiState(
                installGranted = installGranted,
                notificationGranted = notificationGranted,
                batteryGranted = batteryGranted,
                showNotificationPermission = showNotificationPermission,
            ),
        onGrantInstallPermission = {
            try {
                context.launchRequestPackageInstallsPermission()
            } catch (e: ActivityNotFoundException) {
                TimberKt.e(e) { "Failed to launch install packages permission screen" }
            }
        },
        onGrantNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionRequester.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onGrantBatteryOptimization = {
            try {
                @SuppressLint("BatteryLife")
                val intent =
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = "package:${context.packageName}".toUri()
                    }
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                TimberKt.e(e) { "Failed to launch ignore battery optimizations screen" }
            }
        },
        modifier = modifier,
    )
}

@Composable
fun PermissionStepContent(
    uiState: PermissionStepUiState,
    onGrantInstallPermission: () -> Unit,
    onGrantNotificationPermission: () -> Unit,
    onGrantBatteryOptimization: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(vertical = Size.medium)) {
        PermissionItem(
            title = stringResource(R.string.onboarding_permission_install_apps),
            subtitle = stringResource(R.string.onboarding_permission_install_apps_description),
            granted = uiState.installGranted,
            onButtonClick = onGrantInstallPermission,
        )

        if (uiState.showNotificationPermission) {
            PermissionItem(
                title = stringResource(R.string.onboarding_permission_notifications),
                subtitle = stringResource(R.string.onboarding_permission_notifications_description),
                granted = uiState.notificationGranted,
                onButtonClick = onGrantNotificationPermission,
            )
        }

        PermissionItem(
            title = stringResource(R.string.onboarding_permission_ignore_battery_opts),
            subtitle =
                stringResource(R.string.onboarding_permission_ignore_battery_opts_description),
            granted = uiState.batteryGranted,
            onButtonClick = onGrantBatteryOptimization,
        )
    }
}

@Composable
private fun PermissionItem(
    title: String,
    subtitle: String,
    granted: Boolean,
    modifier: Modifier = Modifier,
    onButtonClick: () -> Unit,
) {
    ListItem(
        modifier = modifier,
        headlineContent = { Text(text = title) },
        supportingContent = { Text(text = subtitle) },
        trailingContent = {
            OutlinedButton(enabled = !granted, onClick = onButtonClick) {
                if (granted) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Text(stringResource(R.string.onboarding_permission_action_grant))
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PermissionStepContentPreview() {
    NekoTheme(
        colorScheme =
            colorSchemeFromTheme(
                context = LocalContext.current,
                theme = Themes.Neko,
                isSystemInDarkTheme = isSystemInDarkTheme(),
            ),
    ) {
        Surface {
            PermissionStepContent(
                uiState =
                    PermissionStepUiState(
                        installGranted = true,
                        notificationGranted = false,
                        batteryGranted = false,
                        showNotificationPermission = true,
                    ),
                onGrantInstallPermission = {},
                onGrantNotificationPermission = {},
                onGrantBatteryOptimization = {},
            )
        }
    }
}
