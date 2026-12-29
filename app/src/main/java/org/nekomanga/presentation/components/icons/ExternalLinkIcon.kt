package org.nekomanga.presentation.components.icons

import androidx.compose.ui.graphics.vector.ImageVector
import eu.kanade.tachiyomi.data.external.ExternalLinkVectorIcon

/** Maps a domain [ExternalLinkVectorIcon] to its Compose [ImageVector]. */
fun ExternalLinkVectorIcon.toImageVector(): ImageVector =
    when (this) {
        ExternalLinkVectorIcon.AnimePlanet -> AnimePlanetLogo
        ExternalLinkVectorIcon.Bookwalker -> BookwalkerLogo
        ExternalLinkVectorIcon.Ebj -> EbjLogo
        ExternalLinkVectorIcon.Cdj -> CdjLogo
        ExternalLinkVectorIcon.Amazon -> AmazonLogo
        ExternalLinkVectorIcon.MangaUpdates -> MangaUpdatesLogo
        ExternalLinkVectorIcon.Mangadex -> MangadexLogo
        ExternalLinkVectorIcon.Anilist -> AnilistLogo
        ExternalLinkVectorIcon.Mal -> MalLogo
        ExternalLinkVectorIcon.Kitsu -> KitsuLogo
    }
