package eu.kanade.tachiyomi.source.online.utils

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.nekomanga.domain.details.SortState

class MdSortTest {

    @Test
    fun `no two options ask MangaDex for the same order`() {
        val optionsByOrder = MdSort.entries.groupBy { it.key to it.state }

        assertEquals(
            emptyMap<Pair<String, SortState>, List<MdSort>>(),
            optionsByOrder.filterValues { it.size > 1 },
        )
    }

    @Test
    fun `Oldest added starts with the oldest title`() {
        assertEquals(SortState.Ascending, MdSort.OldestAdded.state)
    }
}
