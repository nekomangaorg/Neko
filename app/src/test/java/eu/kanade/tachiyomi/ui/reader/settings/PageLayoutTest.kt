package eu.kanade.tachiyomi.ui.reader.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class PageLayoutTest {

    @Test
    fun `fromWebtoonPreference returns the layout that the webtoon setting stores`() {
        PageLayout.entries.forEach { layout ->
            assertEquals(layout, PageLayout.fromWebtoonPreference(layout.webtoonValue))
        }
    }

    @Test
    fun `fromWebtoonPreference returns single page for an unknown value`() {
        assertEquals(PageLayout.SINGLE_PAGE, PageLayout.fromWebtoonPreference(99))
    }
}
