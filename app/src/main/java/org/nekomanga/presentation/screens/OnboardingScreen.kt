package org.nekomanga.presentation.screens

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import eu.kanade.tachiyomi.ui.main.ObserveAsEvents
import eu.kanade.tachiyomi.util.system.getActivity
import eu.kanade.tachiyomi.util.system.isInNightMode
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import org.nekomanga.R
import org.nekomanga.presentation.InfoScreen
import org.nekomanga.presentation.screens.onboarding.FirstStepContent
import org.nekomanga.presentation.screens.onboarding.OnboardingEvent
import org.nekomanga.presentation.screens.onboarding.OnboardingStep
import org.nekomanga.presentation.screens.onboarding.OnboardingViewModel
import org.nekomanga.presentation.screens.onboarding.PermissionStep
import org.nekomanga.presentation.screens.onboarding.StorageStepContent
import org.nekomanga.presentation.screens.onboarding.ThemeStepContent
import org.nekomanga.presentation.theme.Size
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance

private const val STORAGE_HELP_URL =
    "https://mihon.app/docs/faq/storage#migrating-from-tachiyomi-v0-14-x-or-earlier"

@Composable
fun OnboardingScreen(
    finishedOnBoarding: () -> Unit,
    viewModel: OnboardingViewModel = viewModel(),
) {
    val slideDistance = rememberSlideDistance()
    var currentStep by rememberSaveable { mutableStateOf(OnboardingStep.Welcome) }
    var hasFinished by remember { mutableStateOf(false) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    ObserveAsEvents(flow = viewModel.eventChannel) { event ->
        when (event) {
            is OnboardingEvent.RecreateActivity -> {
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
            is OnboardingEvent.ShowToast -> {
                context.toast(event.message)
            }
        }
    }

    val pickStorageLocation =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                viewModel.onStorageLocationSelected(uri)
            }
        }

    val isLastStep = currentStep.isLast
    val canAccept =
        when (currentStep) {
            OnboardingStep.Storage -> uiState.storageStepUiState.isStorageConfigured
            OnboardingStep.Welcome,
            OnboardingStep.Theme,
            OnboardingStep.Permissions -> true
        }

    BackHandler(
        enabled = !currentStep.isFirst,
        onBack = { currentStep = currentStep.previous() },
    )

    InfoScreen(
        headingText = stringResource(R.string.onboarding_heading),
        subtitleText = stringResource(R.string.onboarding_description),
        acceptText =
            stringResource(
                when (isLastStep) {
                    true -> R.string.onboarding_action_finish
                    false -> R.string.onboarding_action_next
                },
            ),
        tint = MaterialTheme.colorScheme.primary,
        canAccept = canAccept,
        onAcceptClick = {
            if (isLastStep) {
                if (!hasFinished) {
                    hasFinished = true
                    finishedOnBoarding()
                }
            } else {
                currentStep = currentStep.next()
            }
        },
    ) {
        Box(
            modifier =
                Modifier.padding(vertical = Size.small)
                    .clip(MaterialTheme.shapes.small)
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    materialSharedAxisX(
                        forward = targetState.ordinal > initialState.ordinal,
                        slideDistance = slideDistance,
                    )
                },
                label = "stepContent",
            ) { step ->
                when (step) {
                    OnboardingStep.Welcome -> FirstStepContent()
                    OnboardingStep.Theme ->
                        ThemeStepContent(
                            uiState = uiState.themeStepUiState,
                            onThemeSelected = viewModel::onThemeSelected,
                            onFollowSystemToggle = { follow ->
                                viewModel.onFollowSystemToggle(
                                    follow = follow,
                                    isCurrentlyInNightMode = context.isInNightMode(),
                                )
                            },
                        )
                    OnboardingStep.Storage ->
                        StorageStepContent(
                            uiState = uiState.storageStepUiState,
                            onSelectStorage = {
                                try {
                                    pickStorageLocation.launch(null)
                                } catch (e: ActivityNotFoundException) {
                                    context.toast(R.string.file_picker_error)
                                }
                            },
                            onOpenHelp = { context.openInBrowser(STORAGE_HELP_URL) },
                        )
                    OnboardingStep.Permissions -> PermissionStep()
                }
            }
        }
    }
}
