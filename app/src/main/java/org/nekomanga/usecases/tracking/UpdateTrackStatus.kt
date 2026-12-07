package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.source.online.utils.FollowStatus
import eu.kanade.tachiyomi.ui.manga.TrackingConstants
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import kotlinx.coroutines.CancellationException
import org.nekomanga.domain.track.toDbTrack
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class UpdateTrackStatus(
    private val updateTrackingService: UpdateTrackingService = UpdateTrackingService(),
    private val trackManager: TrackManager = Injekt.get(),
) {
    suspend fun await(
        statusIndex: Int,
        trackAndService: TrackingConstants.TrackAndService,
    ): TrackingUpdate {
        val status = trackAndService.service.statusList[statusIndex]

        return updateTrackingService.edit(trackAndService.track) { saved ->
            val track = saved.copy(status = status)
            // MdList.update does not send Unfollowed to MangaDex, see MdList.unfollow
            if (trackAndService.service.isMdList && FollowStatus.isUnfollowed(track.status)) {
                try {
                    trackManager.mdList.unfollow(track.toDbTrack())
                    TrackingUpdate.Success
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    TrackingUpdate.Error("Error updating tracker", e)
                }
            } else {
                updateTrackingService.await(track, trackAndService.service)
            }
        }
    }
}
