package eu.kanade.tachiyomi.data.external

import java.util.stream.Stream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.nekomanga.R

class ExternalLinkLogoTest {

    @ParameterizedTest(name = "{0} has vector logo {1}")
    @MethodSource("vectorLogoLinks")
    fun `given ExternalLink with vector logo when accessing logo then returns expected ExternalLinkLogo Vector and showLogo true`(
        link: ExternalLink,
        expectedIcon: ExternalLinkVectorIcon,
    ) {
        // When / Then
        assertEquals(
            ExternalLinkLogo.Vector(expectedIcon),
            link.logo,
            "Unexpected logo for ${link.name}",
        )
        assertTrue(link.showLogo, "Expected showLogo true for ${link.name}")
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

    @ParameterizedTest(name = "{0} has no logo")
    @MethodSource("noLogoLinks")
    fun `given Raw and Engtl links when accessing logo then returns None with showLogo false`(
        link: ExternalLink,
    ) {
        // When / Then
        assertEquals(ExternalLinkLogo.None, link.logo, "Expected None logo for ${link.name}")
        assertFalse(link.showLogo, "Expected showLogo false for ${link.name}")
    }

    private companion object {
        @JvmStatic
        fun vectorLogoLinks(): Stream<Arguments> =
            Stream.of(
                Arguments.of(AnimePlanet("1"), ExternalLinkVectorIcon.AnimePlanet),
                Arguments.of(BookWalker("1"), ExternalLinkVectorIcon.Bookwalker),
                Arguments.of(EBookJapan("1"), ExternalLinkVectorIcon.Ebj),
                Arguments.of(CdJapan("1"), ExternalLinkVectorIcon.Cdj),
                Arguments.of(Amazon("1"), ExternalLinkVectorIcon.Amazon),
                Arguments.of(MangaUpdatesLink("1"), ExternalLinkVectorIcon.MangaUpdates),
                Arguments.of(Dex("1"), ExternalLinkVectorIcon.Mangadex),
                Arguments.of(DexComments("1"), ExternalLinkVectorIcon.Mangadex),
                Arguments.of(DexApi("1"), ExternalLinkVectorIcon.Mangadex),
                Arguments.of(AniList("1"), ExternalLinkVectorIcon.Anilist),
                Arguments.of(Mal("1"), ExternalLinkVectorIcon.Mal),
                Arguments.of(Kitsu("1"), ExternalLinkVectorIcon.Kitsu),
            )

        @JvmStatic
        fun noLogoLinks(): Stream<ExternalLink> =
            Stream.of(Raw("https://example.com/raw"), Engtl("https://example.com/tl"))
    }
}
