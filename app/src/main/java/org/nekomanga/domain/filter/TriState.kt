package org.nekomanga.domain.filter

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Three-state selection for domain filters without Compose UI state dependencies. */
@Serializable
enum class TriState {
    @SerialName("Off") OFF,
    @SerialName("On") ON,
    @SerialName("Indeterminate") INDETERMINATE,
}
