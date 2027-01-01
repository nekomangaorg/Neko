package eu.kanade.tachiyomi.ui.source.latest

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DisplayScreenStateTest {

    @Test
    fun `titles are no rows when the grid is selected`() {
        state(isList = false).showsRows shouldBe false
    }

    @Test
    fun `titles are rows when the list is selected`() {
        state(isList = true).showsRows shouldBe true
    }

    @Test
    fun `found authors are rows when the grid is selected`() {
        state(isList = false, isDisplayResult = true).showsRows shouldBe true
    }

    private fun state(isList: Boolean, isDisplayResult: Boolean = false) =
        DisplayScreenState(
            isList = isList,
            isDisplayResult = isDisplayResult,
            outlineCovers = false,
            dynamicCovers = false,
            isComfortableGrid = true,
            rawColumnCount = 3f,
            libraryEntryVisibility = 0,
        )
}
