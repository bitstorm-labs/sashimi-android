package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.lists.StubServer
import java.time.Instant

internal val Noon: Instant = Instant.parse("2025-01-01T12:00:00Z")

internal fun Instant.plusMinutes(minutes: Long): Instant = plusSeconds(minutes * 60)

internal fun playing(
    itemId: String,
    start: Instant,
    minutes: Long,
    offsetSeconds: Double = 0.0,
    isBreak: Boolean = false,
) = 200 to
    """{"ItemId":"$itemId","StartPositionSeconds":$offsetSeconds,"StartUtc":"$start","EndUtc":"${start.plusMinutes(minutes)}",""" +
    """"IsBreak":$isBreak}"""

internal val OffAir = 204 to ""

internal fun programme(
    itemId: String,
    start: Instant,
    minutes: Long,
    name: String = itemId,
    offsetSeconds: Double = 0.0,
) = """{"ItemId":"$itemId","StartUtc":"$start","EndUtc":"${start.plusMinutes(minutes)}","StartPositionSeconds":$offsetSeconds,""" +
    """"Name":"$name","Type":"Movie","ProductionYear":1999}"""

internal fun channel(
    id: String,
    vararg programmes: String,
) = """{"Id":"$id","Name":"Channel $id","Number":${id.hashCode() % 90},"Programs":[${programmes.joinToString()}]}"""

internal fun StubServer.lists(vararg ids: String) {
    routes["GET /VirtualChannels"] = 200 to ids.joinToString(prefix = "[", postfix = "]") { channel(it) }
}

internal fun StubServer.airs(
    channel: String,
    vararg answers: Pair<Int, String>,
) {
    queued["GET /VirtualChannels/$channel/NowPlaying"] = ArrayDeque(answers.toList())
}

internal fun StubServer.has(vararg items: String) =
    items.forEach { routes["GET /Users/me/Items/$it"] = 200 to """{"Id":"$it","Name":"Film $it","Type":"Movie","ProductionYear":1999}""" }
