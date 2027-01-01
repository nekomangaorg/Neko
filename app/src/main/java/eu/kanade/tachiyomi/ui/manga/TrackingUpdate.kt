package eu.kanade.tachiyomi.ui.manga

import androidx.annotation.StringRes

sealed class TrackingUpdate {
    object Success : TrackingUpdate()

    data class Error(val message: String, val exception: Throwable) : TrackingUpdate()

    /** Neko deleted the track, but the tracker still has the title. */
    data class NotRemoved(@param:StringRes val trackerNameRes: Int) : TrackingUpdate()
}
