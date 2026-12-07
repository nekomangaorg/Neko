package org.nekomanga.usecases.tracking

import eu.kanade.tachiyomi.ui.manga.TrackingUpdate
import io.mockk.coEvery
import io.mockk.mockk
import org.nekomanga.domain.track.TrackItem

/**
 * A mocked [UpdateTrackingService] whose [UpdateTrackingService.edit] runs on the track it gets.
 */
internal fun passThroughUpdateTrackingService(): UpdateTrackingService = mockk {
    coEvery { edit(any(), any()) } coAnswers
        {
            secondArg<suspend (TrackItem) -> TrackingUpdate>().invoke(firstArg())
        }
}
