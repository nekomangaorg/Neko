package eu.kanade.tachiyomi.ui.manga.controller

import eu.kanade.tachiyomi.ui.manga.MangaConstants
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackAndService
import eu.kanade.tachiyomi.ui.manga.TrackingConstants.TrackDateChange
import java.text.DateFormat
import kotlinx.coroutines.flow.StateFlow
import org.nekomanga.domain.chapter.ChapterItem
import org.nekomanga.domain.manga.MangaItem
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.presentation.components.sheets.TrackingUiAction

/** Manages tracker state, tracker search, sync, and sheet actions for a manga. */
interface MangaTrackingController {
    val state: StateFlow<MangaConstants.MangaScreenTrackState>

    /** Processes a user action from the tracking sheet. */
    fun onTrackingUiAction(action: TrackingUiAction)

    /** Updates the tracker reading status. */
    fun updateTrackStatus(statusIndex: Int, trackAndService: TrackAndService)

    /** Updates the tracker score. */
    fun updateTrackScore(scoreIndex: Int, trackAndService: TrackAndService)

    /** Updates the last read chapter number on the tracker. */
    fun updateTrackChapter(newChapterNumber: Int, trackAndService: TrackAndService)

    /** Updates the start or finish date on the tracker. */
    fun updateTrackDate(trackDateChange: TrackDateChange)

    /** Searches [service] for matching entries using [title]. */
    fun searchTracker(title: String, service: TrackServiceItem)

    /** Registers a tracker binding for this manga. */
    fun registerTracking(trackAndService: TrackAndService)

    /** Removes a tracker binding and optionally deletes it from the remote service. */
    fun removeTracking(alsoRemoveFromTracker: Boolean, service: TrackServiceItem)

    /** Automatically binds configured trackers to [mangaItem]. */
    fun autoAddTrackers(
        mangaItem: MangaItem,
        loggedInTrackerService: List<TrackServiceItem>? = null,
        tracks: List<TrackItem>? = null,
    )

    /** Refreshes remote tracker data when the device is online. */
    fun refreshTracking(
        isOnline: suspend () -> Boolean,
        onChaptersToMarkRead: (List<ChapterItem>) -> Unit,
    )

    /** Returns the user's configured date format. */
    fun getDateFormat(): DateFormat
}
