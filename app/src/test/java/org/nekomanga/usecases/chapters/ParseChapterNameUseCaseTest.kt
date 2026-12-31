package org.nekomanga.usecases.chapters

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class ParseChapterNameUseCaseTest {

    private val parseChapterName = ParseChapterNameUseCase()

    @ParameterizedTest
    @CsvSource(
        "vol.1 ch.2, 15, Ch.0002 Vol.0001 Pg.0015",
        "ch.3 title, 10, Ch.0003 Pg.0010 title",
        "ch.4, 5, Ch.0004 Pg.0005",
        "vol.5 title, 20, Vol.0005 Pg.0020 title",
        "vol.7 ch.8, 9, Ch.0008 Vol.0007 Pg.0009",
        "VoL.9 CH.10, 11, Ch.0010 Vol.0009 Pg.0011",
    )
    fun `parses chapter volume and page`(input: String, page: String, expected: String) {
        assertEquals(expected, parseChapterName(input, page))
    }

    @Test
    fun `test long title`() {
        val longTitle = "a".repeat(250)
        val result = parseChapterName("ch.6 $longTitle", "1")
        val expectedTitle = "a".repeat(199)
        assertEquals("Ch.0006 Pg.0001 $expectedTitle", result)
    }
}
