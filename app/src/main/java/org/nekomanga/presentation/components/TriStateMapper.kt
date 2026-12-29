package org.nekomanga.presentation.components

import androidx.compose.ui.state.ToggleableState
import org.nekomanga.domain.filter.TriState

/** Converts a domain [TriState] into a Compose [ToggleableState]. */
fun TriState.toToggleableState(): ToggleableState =
    when (this) {
        TriState.OFF -> ToggleableState.Off
        TriState.ON -> ToggleableState.On
        TriState.INDETERMINATE -> ToggleableState.Indeterminate
    }

/** Converts a Compose [ToggleableState] into a domain [TriState]. */
fun ToggleableState.toTriState(): TriState =
    when (this) {
        ToggleableState.Off -> TriState.OFF
        ToggleableState.On -> TriState.ON
        ToggleableState.Indeterminate -> TriState.INDETERMINATE
    }
