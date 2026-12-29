package eu.kanade.tachiyomi.ui.main

import eu.kanade.tachiyomi.data.updater.AppUpdateResult
import java.io.File
import org.nekomanga.domain.navigation.SideNavAlignment
import org.nekomanga.domain.navigation.SideNavMode

data class MainScreenState(
    val incognitoMode: Boolean = false,
    val appUpdateResult: AppUpdateResult.NewUpdate? = null,
    val sideNavAlignment: SideNavAlignment = SideNavAlignment.Center,
    val sideNavMode: SideNavMode = SideNavMode.Default,
    val showWhatsNewDialog: Boolean = false,
    val pendingCrashReport: File? = null,
)
