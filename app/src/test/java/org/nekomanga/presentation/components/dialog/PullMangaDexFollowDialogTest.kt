package org.nekomanga.presentation.components.dialog

import androidx.compose.runtime.saveable.SaverScope
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PullMangaDexFollowDialogTest {

    private val dummySaverScope =
        object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }

    @Test
    fun defaultStateIncludesDefaultOptionsAndSelections() {
        val state = PullMangaDexFollowDialogState()

        assertEquals(PullMangaDexFollowDialogState.defaultStatusOptions, state.followStatusOptions)
        assertEquals(PullMangaDexFollowDialogState.defaultSelectedStatuses, state.selectedStatuses)
        assertTrue(state.isSelected(FollowStatus.READING))
        assertTrue(state.isSelected(FollowStatus.RE_READING))
        assertFalse(state.isSelected(FollowStatus.COMPLETED))
        assertFalse(state.isSelected(FollowStatus.ON_HOLD))
        assertFalse(state.isSelected(FollowStatus.PLAN_TO_READ))
        assertFalse(state.isSelected(FollowStatus.DROPPED))
        assertTrue(state.canConfirm)
    }

    @Test
    fun isSelectedReflectsCustomSelectedStatuses() {
        val state =
            PullMangaDexFollowDialogState(
                selectedStatuses = setOf(FollowStatus.COMPLETED, FollowStatus.PLAN_TO_READ),
            )

        assertTrue(state.isSelected(FollowStatus.COMPLETED))
        assertTrue(state.isSelected(FollowStatus.PLAN_TO_READ))
        assertFalse(state.isSelected(FollowStatus.READING))
        assertFalse(state.isSelected(FollowStatus.RE_READING))
        assertTrue(state.canConfirm)
    }

    @Test
    fun canConfirmIsFalseWhenSelectedStatusesIsEmpty() {
        val state = PullMangaDexFollowDialogState(selectedStatuses = emptySet())

        assertFalse(state.canConfirm)
    }

    @Test
    fun saverPreservesStateAcrossSerialization() {
        val originalState =
            PullMangaDexFollowDialogState(
                followStatusOptions = setOf(FollowStatus.READING, FollowStatus.DROPPED),
                selectedStatuses = setOf(FollowStatus.DROPPED),
            )

        val saved =
            with(PullMangaDexFollowDialogState.Saver) { dummySaverScope.save(originalState) }
        assertNotNull(saved)

        val restored = PullMangaDexFollowDialogState.Saver.restore(saved!!)
        assertEquals(originalState, restored)
    }

    @Test
    fun saverSafelyIgnoresUnknownOrObsoleteEnumStrings() {
        val savedWithUnknownValues =
            listOf(
                listOf("READING", "OBSOLETE_STATUS_1", "DROPPED"),
                listOf("DROPPED", "UNKNOWN_STATUS_2"),
            )

        val restored = PullMangaDexFollowDialogState.Saver.restore(savedWithUnknownValues)
        assertNotNull(restored)
        assertEquals(
            setOf(FollowStatus.READING, FollowStatus.DROPPED),
            restored!!.followStatusOptions,
        )
        assertEquals(setOf(FollowStatus.DROPPED), restored.selectedStatuses)
    }
}
