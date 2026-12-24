package dev.bitstorm.sashimi.core.admin

/**
 * Keeps streams where they were on the last poll, with new ones at the end. The
 * server lists whoever reported last first, so its own order changes every few
 * seconds and the cards would swap places under whoever is about to choose one.
 */
class StreamOrder {
    private var known = emptyList<String>()

    fun apply(sessions: List<SessionInfoDto>): List<SessionInfoDto> {
        val streams = ServerSummary.playing(sessions)
        val ordered = streams.sortedBy { s -> known.indexOf(s.id).takeIf { it >= 0 } ?: known.size }
        known = ordered.map { it.id }
        return ordered + (sessions - streams.toSet())
    }
}
