package org.nekomanga.domain.navigation

sealed class SideNavMode {
    object Default : SideNavMode()

    object Never : SideNavMode()

    object Always : SideNavMode()

    fun toInt(): Int {
        return when (this) {
            Always -> 2
            Never -> 1
            Default -> 0
        }
    }

    companion object {
        fun fromInt(type: Int): SideNavMode {
            return when (type) {
                2 -> Always
                1 -> Never
                else -> Default
            }
        }
    }
}
