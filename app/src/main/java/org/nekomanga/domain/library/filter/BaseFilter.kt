package org.nekomanga.domain.library.filter

abstract class BaseFilter(val value: Int) : LibraryFilterType {

    override fun toInt(): Int = value
}
