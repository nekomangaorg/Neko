package org.nekomanga.domain.navigation

sealed class SideNavAlignment {
    object Top : SideNavAlignment()

    object Center : SideNavAlignment()

    object Bottom : SideNavAlignment()

    fun toInt(): Int {
        return when (this) {
            Bottom -> 2
            Center -> 1
            Top -> 0
        }
    }

    companion object {
        fun fromInt(type: Int): SideNavAlignment {
            return when (type) {
                2 -> Bottom
                0 -> Top
                else -> Center
            }
        }
    }
}
