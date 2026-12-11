package eu.kanade.tachiyomi.data.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nekomanga.R
import org.nekomanga.presentation.components.icons.AmazonLogo
import org.nekomanga.presentation.components.icons.AnilistLogo
import org.nekomanga.presentation.components.icons.AnimePlanetLogo
import org.nekomanga.presentation.components.icons.BookwalkerLogo
import org.nekomanga.presentation.components.icons.CdjLogo
import org.nekomanga.presentation.components.icons.EbjLogo
import org.nekomanga.presentation.components.icons.KitsuLogo
import org.nekomanga.presentation.components.icons.MalLogo
import org.nekomanga.presentation.components.icons.MangaUpdatesLogo
import org.nekomanga.presentation.components.icons.MangadexLogo

class ExternalLinkLogoTest {

    @Test
    fun `given ExternalLink with vector logo when accessing logo then returns expected ExternalLinkLogo Vector and showLogo true`() {
        // Given
        val expectedVectorLogos =
            listOf(
                AnimePlanet("1") to AnimePlanetLogo,
                BookWalker("1") to BookwalkerLogo,
                EBookJapan("1") to EbjLogo,
                CdJapan("1") to CdjLogo,
                Amazon("1") to AmazonLogo,
                MangaUpdatesLink("1") to MangaUpdatesLogo,
                Dex("1") to MangadexLogo,
                DexComments("1") to MangadexLogo,
                DexApi("1") to MangadexLogo,
                AniList("1") to AnilistLogo,
                Mal("1") to MalLogo,
                Kitsu("1") to KitsuLogo,
            )

        // When / Then
        expectedVectorLogos.forEach { (link, expectedVector) ->
            assertEquals(
                "Unexpected logo for ${link.name}",
                ExternalLinkLogo.Vector(expectedVector),
                link.logo,
            )
            assertTrue("Expected showLogo true for ${link.name}", link.showLogo)
        }
    }

    @Test
    fun `given MangaBakaLink when accessing logo then returns Resource with ic_tracker_mangabaka and showLogo true`() {
        // Given
        val link = MangaBakaLink("1")

        // When
        val logo = link.logo

        // Then
        assertEquals(ExternalLinkLogo.Resource(R.drawable.ic_tracker_mangabaka), logo)
        assertTrue(link.showLogo)
    }

    @Test
    fun `given Raw and Engtl links when accessing logo then returns None with showLogo false`() {
        // Given
        val links = listOf(Raw("https://example.com/raw"), Engtl("https://example.com/tl"))

        // When / Then
        links.forEach { link ->
            assertEquals("Expected None logo for ${link.name}", ExternalLinkLogo.None, link.logo)
            assertFalse("Expected showLogo false for ${link.name}", link.showLogo)
        }
    }
}
