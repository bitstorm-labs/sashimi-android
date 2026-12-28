package dev.bitstorm.sashimi.core.wrapped

import java.time.LocalDate
import java.time.format.DateTimeParseException

/** When somebody does most of their watching, as the server names it. */
enum class ViewerType(
    val wire: String,
) {
    EARLY_BIRD("early_bird"),
    DAYTIME("daytime"),
    PRIME_TIME("prime_time"),
    NIGHT_OWL("night_owl"),
    ;

    companion object {
        /** Null for a type this app doesn't know. */
        fun of(wire: String?): ViewerType? = entries.firstOrNull { it.wire == wire }
    }
}

/** A `2026-03-20` date from the server; null when absent or malformed. */
fun wrappedDate(iso: String?): LocalDate? =
    try {
        iso?.let { LocalDate.parse(it) }
    } catch (_: DateTimeParseException) {
        null
    }
