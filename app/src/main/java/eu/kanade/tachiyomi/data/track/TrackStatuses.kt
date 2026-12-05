package eu.kanade.tachiyomi.data.track

/**
 * The status values one tracker uses for completed, reading and re-reading. [rereading] is null for
 * a tracker without a re-reading status.
 */
data class TrackStatuses(val completed: Int, val reading: Int, val rereading: Int? = null) {
    /**
     * The status of tracks folded into the one with status [own]: re-reading when [own] is, else
     * completed when any of [statuses] is, else re-reading when any is, else reading when any is,
     * else [own].
     */
    fun combinedStatus(statuses: List<Int>, own: Int): Int =
        when {
            own == rereading -> own
            completed in statuses -> completed
            rereading != null && rereading in statuses -> rereading
            reading in statuses -> reading
            else -> own
        }
}

/** The values this tracker uses for completed, reading and re-reading. */
fun TrackService.trackStatuses(): TrackStatuses =
    TrackStatuses(completedStatus(), readingStatus(), rereadingStatus())
