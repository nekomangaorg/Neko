package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.ui.manga.TrackingConstants
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate

class UpdateTrackChapter(
    private val updateTrackingService: UpdateTrackingService = UpdateTrackingService(),
) {
    suspend fun await(
        newChapterNumber: Int,
        trackAndService: TrackingConstants.TrackAndService,
    ): TrackingUpdate {
        return updateTrackingService.edit(trackAndService.track) { saved ->
            val track = saved.copy(lastChapterRead = newChapterNumber.toFloat())
            updateTrackingService.await(track, trackAndService.service, setToRead = true)
        }
    }
}
