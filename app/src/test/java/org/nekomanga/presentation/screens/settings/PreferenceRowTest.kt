package org.nekomanga.presentation.screens.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.nekomanga.presentation.components.listcard.ListCardType
import org.nekomanga.presentation.screens.settings.Preference.PreferenceGroup
import org.nekomanga.presentation.screens.settings.Preference.PreferenceItem.InfoPreference
import org.nekomanga.presentation.screens.settings.Preference.PreferenceItem.TextPreference
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm

class PreferenceRowTest {

    private val paged =
        PreferenceGroup(
            title = "Paged",
            preferenceItems =
                listOf(TextPreference(title = "Tap zones"), TextPreference(title = "Crop borders")),
        )
    private val webtoon =
        PreferenceGroup(
            title = "Webtoon",
            preferenceItems =
                listOf(
                    TextPreference(title = "Crop borders"),
                    TextPreference(title = "Disable gaps"),
                    TextPreference(title = "Page layout", enabled = false),
                ),
        )

    @Test
    fun `given a setting in the second group when it is searched then its row is found`() {
        val index =
            listOf(paged, webtoon)
                .toRows()
                .indexOfSetting(SearchTerm(title = "Disable gaps", group = "Webtoon"))

        // Paged, Tap zones, Crop borders, Webtoon, Crop borders, Disable gaps
        assertEquals(5, index)
    }

    @Test
    fun `given two settings with the same title when one is searched then its group decides`() {
        val rows = listOf(paged, webtoon).toRows()

        assertEquals(2, rows.indexOfSetting(SearchTerm(title = "Crop borders", group = "Paged")))
        assertEquals(4, rows.indexOfSetting(SearchTerm(title = "Crop borders", group = "Webtoon")))
    }

    @Test
    fun `given a group that does not show when a setting below it is searched then its row is found`() {
        val index =
            listOf(paged.copy(enabled = false), webtoon)
                .toRows()
                .indexOfSetting(SearchTerm(title = "Disable gaps", group = "Webtoon"))

        assertEquals(2, index)
    }

    @Test
    fun `given a setting without a group when it is searched then its row is found`() {
        val index =
            listOf(
                    TextPreference(title = "Storage location"),
                    paged,
                    TextPreference(title = "Debug"),
                )
                .toRows()
                .indexOfSetting(SearchTerm(title = "Debug"))

        assertEquals(4, index)
    }

    @Test
    fun `given a search term without a group when the setting is in a group then its row is found`() {
        val index = listOf(paged, webtoon).toRows().indexOfSetting(SearchTerm(title = "Tap zones"))

        assertEquals(1, index)
    }

    @Test
    fun `given a setting that does not show when it is searched then the header of its group is found`() {
        val index =
            listOf(paged, webtoon)
                .toRows()
                .indexOfSetting(SearchTerm(title = "Page layout", group = "Webtoon"))

        assertEquals(3, index)
    }

    @Test
    fun `given a hidden setting and a search term without a group when it is searched then the header of its group is found`() {
        val index =
            listOf(paged, webtoon).toRows().indexOfSetting(SearchTerm(title = "Page layout"))

        assertEquals(3, index)
    }

    @Test
    fun `given a hidden setting without a group when it is searched then the setting above it is found`() {
        val rows =
            listOf(
                    TextPreference(title = "Secure screen"),
                    TextPreference(title = "Require unlock"),
                    TextPreference(title = "Lock when idle", enabled = false),
                )
                .toRows()

        assertEquals(1, rows.indexOfSetting(SearchTerm(title = "Lock when idle")))
    }

    @Test
    fun `given only hidden settings above a hidden setting when it is searched then no row is found`() {
        val rows =
            listOf(
                    TextPreference(title = "Require unlock", enabled = false),
                    TextPreference(title = "Lock when idle", enabled = false),
                    TextPreference(title = "Secure screen"),
                )
                .toRows()

        assertEquals(-1, rows.indexOfSetting(SearchTerm(title = "Require unlock")))
        assertEquals(-1, rows.indexOfSetting(SearchTerm(title = "Lock when idle")))
    }

    @Test
    fun `given the title of a group when it is searched then its header is found`() {
        val rows =
            listOf(paged, webtoon, PreferenceGroup("Storage usage", preferenceItems = emptyList()))
                .toRows()

        assertEquals(3, rows.indexOfSetting(SearchTerm(title = "Webtoon")))
        assertEquals(
            7,
            rows.indexOfSetting(SearchTerm(title = "Storage usage", group = "Storage usage")),
        )
    }

    @Test
    fun `given a setting that is not on the page when it is searched then no row is found`() {
        val rows = listOf(paged, InfoPreference(title = "Some info")).toRows()

        assertEquals(-1, rows.indexOfSetting(SearchTerm(title = "Komga")))
        assertEquals(-1, rows.indexOfSetting(SearchTerm(title = "Tap zones", group = "Webtoon")))
    }

    @Test
    fun `given two settings with the same title when the page is shown then each row has its own key`() {
        val rows = listOf(TextPreference(title = "Crop borders"), paged, webtoon).toRows()

        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun `given a setting and a group with the same title when the page is shown then each row has its own key`() {
        val rows = listOf(TextPreference(title = "Webtoon"), webtoon).toRows()

        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }

    @Test
    fun `given a group when the page is shown then its cards join from the first to the last one`() {
        val single = PreferenceGroup("Navigation", preferenceItems = listOf(TextPreference("Pan")))
        val rows = listOf(TextPreference(title = "Debug"), webtoon, single).toRows()

        assertEquals(
            listOf(
                ListCardType.Single,
                null,
                ListCardType.Top,
                ListCardType.Center,
                ListCardType.Bottom,
                null,
                ListCardType.Single,
            ),
            rows.map { (it as? PreferenceRow.Setting)?.cardType },
        )
    }
}
