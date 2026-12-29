package org.nekomanga.presentation.components.icons

import eu.kanade.tachiyomi.data.external.ExternalLinkVectorIcon
import eu.kanade.tachiyomi.data.track.TrackManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalLinkIconTest {

    @Test
    fun `given every ExternalLinkVectorIcon entry when calling toImageVector then returns expected ImageVector`() {
        // Given
        val expectedIcons =
            mapOf(
                ExternalLinkVectorIcon.AnimePlanet to AnimePlanetLogo,
                ExternalLinkVectorIcon.Bookwalker to BookwalkerLogo,
                ExternalLinkVectorIcon.Ebj to EbjLogo,
                ExternalLinkVectorIcon.Cdj to CdjLogo,
                ExternalLinkVectorIcon.Amazon to AmazonLogo,
                ExternalLinkVectorIcon.MangaUpdates to MangaUpdatesLogo,
                ExternalLinkVectorIcon.Mangadex to MangadexLogo,
                ExternalLinkVectorIcon.Anilist to AnilistLogo,
                ExternalLinkVectorIcon.Mal to MalLogo,
                ExternalLinkVectorIcon.Kitsu to KitsuLogo,
            )

        // When / Then
        assertEquals(ExternalLinkVectorIcon.entries.size, expectedIcons.size)
        ExternalLinkVectorIcon.entries.forEach { icon ->
            assertEquals(expectedIcons.getValue(icon), icon.toImageVector())
        }
    }

    @Test
    fun `given tracker IDs when calling trackerLogoVector then returns vector for MDList and MangaUpdates and null for others`() {
        // Given
        val vectorTrackerIds =
            mapOf(
                TrackManager.MDLIST to MangadexLogo,
                TrackManager.MANGA_UPDATES to MangaUpdatesLogo,
            )
        val nonVectorTrackerIds =
            listOf(
                TrackManager.MYANIMELIST,
                TrackManager.ANILIST,
                TrackManager.KITSU,
                TrackManager.MANGABAKA,
                -1,
                999,
            )

        // When / Then
        vectorTrackerIds.forEach { (id, expectedVector) ->
            val actual = trackerLogoVector(id)
            assertNotNull(actual)
            assertEquals(expectedVector, actual)
        }

        nonVectorTrackerIds.forEach { id ->
            assertNull("Expected null for trackerId $id", trackerLogoVector(id))
        }
    }
}
