package eu.kanade.tachiyomi.ui.reader.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

class PageLayoutTest {

    @ParameterizedTest
    @EnumSource(PageLayout::class)
    fun `fromWebtoonPreference returns the layout that the webtoon setting stores`(
        layout: PageLayout,
    ) {
        assertEquals(layout, PageLayout.fromWebtoonPreference(layout.webtoonValue))
    }

    @Test
    fun `fromWebtoonPreference returns single page for an unknown value`() {
        assertEquals(PageLayout.SINGLE_PAGE, PageLayout.fromWebtoonPreference(99))
    }
}
