package org.nekomanga.domain.reader

enum class OrientationType(
    val prefValue: Int,
    val flagValue: Int = prefValue shl OrientationType.SHIFT,
) {
    DEFAULT(0),
    FREE(1),
    PORTRAIT(2),
    LANDSCAPE(3),
    LOCKED_PORTRAIT(4),
    LOCKED_LANDSCAPE(5);

    companion object {
        private const val SHIFT = 0x00000003
        const val MASK = 7 shl SHIFT

        fun fromPreference(preference: Int): OrientationType =
            entries.find { it.flagValue == preference } ?: FREE

        fun fromSpinner(position: Int?) =
            entries.find { value -> value.prefValue == position } ?: DEFAULT
    }
}
