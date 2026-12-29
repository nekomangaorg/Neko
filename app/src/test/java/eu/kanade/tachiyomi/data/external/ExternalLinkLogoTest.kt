package eu.kanade.tachiyomi.data.external

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.nekomanga.R

class ExternalLinkLogoTest {

    @Test
    fun `given ExternalLink with vector logo when accessing logo then returns expected ExternalLinkLogo Vector and showLogo true`() {
        // Given
        val expectedVectorLogos =
            listOf(
                AnimePlanet("1") to ExternalLinkVectorIcon.AnimePlanet,
                BookWalker("1") to ExternalLinkVectorIcon.Bookwalker,
                EBookJapan("1") to ExternalLinkVectorIcon.Ebj,
                CdJapan("1") to ExternalLinkVectorIcon.Cdj,
                Amazon("1") to ExternalLinkVectorIcon.Amazon,
                MangaUpdatesLink("1") to ExternalLinkVectorIcon.MangaUpdates,
                Dex("1") to ExternalLinkVectorIcon.Mangadex,
                DexComments("1") to ExternalLinkVectorIcon.Mangadex,
                DexApi("1") to ExternalLinkVectorIcon.Mangadex,
                AniList("1") to ExternalLinkVectorIcon.Anilist,
                Mal("1") to ExternalLinkVectorIcon.Mal,
                Kitsu("1") to ExternalLinkVectorIcon.Kitsu,
            )

        // When / Then
        expectedVectorLogos.forEach { (link, expectedIcon) ->
            assertEquals(
                "Unexpected logo for ${link.name}",
                ExternalLinkLogo.Vector(expectedIcon),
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
