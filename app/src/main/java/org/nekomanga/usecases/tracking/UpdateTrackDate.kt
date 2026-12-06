package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.ui.manga.TrackingConstants
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import java.time.ZoneId

class UpdateTrackDate(
    private val updateTrackingService: UpdateTrackingService = UpdateTrackingService(),
) {
    suspend fun await(trackDateChange: TrackingConstants.TrackDateChange): TrackingUpdate {
        val date =
            when (trackDateChange) {
                is TrackingConstants.TrackDateChange.EditTrackingDate -> {
                    trackDateChange.newDate
                        .atStartOfDay(ZoneId.systemDefault())
                        .toInstant()
                        .toEpochMilli()
                }
                else -> 0L
            }
        val trackAndService = trackDateChange.trackAndService

        return updateTrackingService.edit(trackAndService.track) { saved ->
            val track =
                when (trackDateChange.readingDate) {
                    TrackingConstants.ReadingDate.Start -> saved.copy(startedReadingDate = date)
                    TrackingConstants.ReadingDate.Finish -> saved.copy(finishedReadingDate = date)
                }
            updateTrackingService.await(track, trackAndService.service)
        }
    }
}
