package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.data.track.TrackManager
import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.nekomanga.data.database.repository.TrackRepository
import org.nekomanga.domain.track.TrackItem
import org.nekomanga.domain.track.TrackServiceItem
import org.nekomanga.domain.track.toDbTrack
import org.nekomanga.domain.track.toTrackItem
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class UpdateTrackingService(
    private val trackRepository: TrackRepository = Injekt.get(),
    private val trackManager: TrackManager = Injekt.get(),
) {
    /**
     * Runs [send] with the saved copy of [track], one edit at a time. A tracking dialog keeps the
     * track it opened with, so an edit built on that copy would send the old values of fields that
     * another edit changed since.
     */
    suspend fun edit(
        track: TrackItem,
        send: suspend (saved: TrackItem) -> TrackingUpdate,
    ): TrackingUpdate = editLock.withLock {
        val saved =
            try {
                trackRepository.getTrackByMangaIdAndTrackServiceId(
                    track.mangaId,
                    track.trackServiceId,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withLock TrackingUpdate.Error("Error updating tracker", e)
            }
        // The track was removed after the dialog opened
        if (saved == null) return@withLock TrackingUpdate.Success
        send(saved.toTrackItem())
    }

    suspend fun await(
        track: TrackItem,
        service: TrackServiceItem,
        setToRead: Boolean = false,
    ): TrackingUpdate {
        return try {
            val trackService =
                trackManager.getService(service.id)
                    ?: throw IllegalStateException("Service not found")
            val updatedTrack = trackService.update(track.toDbTrack(), setToRead = setToRead)
            trackRepository.insertTrack(updatedTrack)
            TrackingUpdate.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Throwable, since MangaBaka's Track.toApiStatus() throws NotImplementedError for an
            // unknown status
            TrackingUpdate.Error("Error updating tracker", e)
        }
    }

    private companion object {
        /** Shared by every instance, since each tracking use case builds its own. */
        val editLock = Mutex()
    }
}
