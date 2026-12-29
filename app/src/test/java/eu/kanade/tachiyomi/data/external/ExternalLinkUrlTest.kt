package eu.kanade.tachiyomi.data.external

import android.text.TextUtils
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ExternalLinkUrlTest {

    @Before
    fun setup() {
        mockkStatic(TextUtils::class)
        every { TextUtils.isDigitsOnly(any()) } answers
            {
                val str = firstArg<CharSequence>()
                str.isNotEmpty() && str.all { it.isDigit() }
            }
    }

    @After
    fun tearDown() {
        unmockkStatic(TextUtils::class)
    }

    @Test
    fun `given MangaBakaLink when calling getUrl then handles valid and blank IDs`() {
        // Given
        val validLink = MangaBakaLink("12345")
        val emptyLink = MangaBakaLink("")
        val blankLink = MangaBakaLink("   ")

        // When / Then
        assertEquals("https://mangabaka.org/12345", validLink.getUrl())
        assertEquals("", emptyLink.getUrl())
        assertEquals("", blankLink.getUrl())
    }

    @Test
    fun `given MangaUpdatesLink IDs at boundary when calling getUrl then formats legacy numeric vs new alphanumeric URLs`() {
        // Given
        val lastLegacyLink = MangaUpdatesLink("200591")
        val firstNewNumericLink = MangaUpdatesLink("200592")
        val alphanumericLink = MangaUpdatesLink("7c31110")

        // When / Then
        assertEquals("https://www.mangaupdates.com/series.html?id=200591", lastLegacyLink.getUrl())
        assertEquals("https://www.mangaupdates.com/series/200592", firstNewNumericLink.getUrl())
        assertEquals("https://www.mangaupdates.com/series/7c31110", alphanumericLink.getUrl())
    }
}
