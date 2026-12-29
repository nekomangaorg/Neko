package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.vector.ImageVector
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import org.nekomanga.domain.track.TrackServiceItem

/** Resolves the vector logo for a tracker by [TrackManager] ID, or null for drawable logos. */
fun trackerLogoVector(trackerId: Int): ImageVector? =
    when (trackerId) {
        TrackManager.MDLIST -> MangadexLogo
        TrackManager.MANGA_UPDATES -> MangaUpdatesLogo
        else -> null
    }

/** Resolves the Compose vector logo for this [TrackServiceItem]. */
fun TrackServiceItem.logoVector(): ImageVector? = trackerLogoVector(id)

/** Resolves the Compose vector logo for this [TrackService]. */
fun TrackService.logoVector(): ImageVector? = trackerLogoVector(id)
