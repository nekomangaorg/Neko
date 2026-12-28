package org.nekomanga.presentation.screens.settings

import org.nekomanga.presentation.components.listcard.ListCardType
import org.nekomanga.presentation.screens.settings.Preference.PreferenceItem
import org.nekomanga.presentation.screens.settings.widgets.SearchTerm

/** One row in the list of a settings page. */
internal sealed interface PreferenceRow {
    /**
     * Unique in the list, also for a setting and a group with the same title, and for two settings
     * with the same title in different groups.
     */
    val key: String

    data class Header(val title: String) : PreferenceRow {
        override val key = "header:$title"
    }

    data class Setting(
        val item: PreferenceItem<*>,
        val group: String?,
        val cardType: ListCardType,
    ) : PreferenceRow {
        override val key =
            if (group == null) "setting:${item.title}" else "setting:$group-${item.title}"
    }
}

/** Returns the rows of the page. The list shows exactly these rows, so an index is a list index. */
internal fun List<Preference>.toRows(): List<PreferenceRow> = flatMap { preference ->
    when (preference) {
        is Preference.PreferenceGroup ->
            if (preference.enabled) preference.toRows() else emptyList()
        is PreferenceItem<*> ->
            listOf(PreferenceRow.Setting(preference, group = null, ListCardType.Single))
    }
}

private fun Preference.PreferenceGroup.toRows(): List<PreferenceRow> =
    listOf(PreferenceRow.Header(title)) +
        preferenceItems.mapIndexed { index, item ->
            val cardType =
                when {
                    preferenceItems.size == 1 -> ListCardType.Single
                    index == 0 -> ListCardType.Top
                    index == preferenceItems.lastIndex -> ListCardType.Bottom
                    else -> ListCardType.Center
                }
            PreferenceRow.Setting(item, group = title, cardType)
        }

/**
 * Returns the index of the setting that [term] describes, or -1. A term can also be the title of a
 * group. The result is then the header of the group.
 *
 * A setting can be hidden while another setting is off. The result is then the header of its group,
 * or the closest setting above it when it has no group.
 */
internal fun List<PreferenceRow>.indexOfSetting(term: SearchTerm): Int {
    fun PreferenceRow.isSearched() =
        this is PreferenceRow.Setting &&
            item.title == term.title &&
            (term.group == null || group == term.group)

    val shown = indexOfFirst { it.isSearched() && it.isShownSetting() }
    if (shown >= 0) return shown

    val hidden = indexOfFirst { it.isSearched() }
    val group = term.group ?: (getOrNull(hidden) as? PreferenceRow.Setting)?.group ?: term.title
    val header = indexOfFirst { it is PreferenceRow.Header && it.title == group }
    if (header >= 0) return header
    return (0 until hidden).lastOrNull { this[it].isShownSetting() } ?: -1
}

private fun PreferenceRow.isShownSetting() = this is PreferenceRow.Setting && item.enabled
