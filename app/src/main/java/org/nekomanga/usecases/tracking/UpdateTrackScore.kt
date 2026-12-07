package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.ui.manga.TrackingConstants
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import kotlinx.coroutines.CancellationException
import org.nekomanga.domain.track.toDbTrack
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class UpdateTrackScore(
    private val updateTrackingService: UpdateTrackingService = UpdateTrackingService(),
    private val trackManager: TrackManager = Injekt.get(),
) {
    suspend fun await(
        scoreIndex: Int,
        trackAndService: TrackingConstants.TrackAndService,
    ): TrackingUpdate {
        val score = trackAndService.service.indexToScore(scoreIndex)

        return updateTrackingService.edit(trackAndService.track) { saved ->
            val trackItem = saved.copy(score = score)
            if (trackAndService.service.isMdList) {
                try {
                    trackManager.mdList.updateScore(trackItem.toDbTrack())
                    TrackingUpdate.Success
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    TrackingUpdate.Error("Error updating MangaDex Score", e)
                }
            } else {
                updateTrackingService.await(trackItem, trackAndService.service)
            }
        }
    }
}
