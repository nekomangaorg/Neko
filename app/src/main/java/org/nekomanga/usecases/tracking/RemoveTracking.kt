package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.database.models.Track
import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.data.track.TrackService
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import eu.kanade.tachiyomi.util.system.withNonCancellableContext
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.logging.TimberKt
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class RemoveTracking(
    private val trackRepository: TrackRepository = Injekt.get(),
    private val trackManager: TrackManager = Injekt.get(),
) {
    suspend fun await(
        alsoRemoveFromTracker: Boolean,
        serviceItem: TrackServiceItem,
        mangaId: Long,
    ): TrackingUpdate {
        val service =
            trackManager.getService(serviceItem.id)
                ?: return TrackingUpdate.Error(
                    "Service not found",
                    IllegalStateException("Service not found"),
                )
        val tracks = trackRepository.getTracksForManga(mangaId).filter { it.sync_id == service.id }
        trackRepository.deleteTrackByMangaIdAndTrackServiceId(mangaId, service.id)
        val isAsked = alsoRemoveFromTracker && service.canRemoveFromService()
        return if (isAsked && !removeFromTracker(service, tracks)) {
            TrackingUpdate.NotRemoved(serviceItem.nameRes)
        } else {
            TrackingUpdate.Success
        }
    }

    /** Returns false when the tracker did not remove all of the [tracks]. */
    private suspend fun removeFromTracker(service: TrackService, tracks: List<Track>): Boolean {
        val removed = withNonCancellableContext {
            tracks.map { track ->
                runCatching { service.removeFromService(track) }
                    .onFailure { TimberKt.e(it) { "Unable to remove from service" } }
                    .getOrDefault(false)
            }
        }
        return false !in removed
    }
}
