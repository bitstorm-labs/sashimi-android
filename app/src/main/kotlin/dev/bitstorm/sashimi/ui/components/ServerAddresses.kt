package dev.bitstorm.sashimi.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

/** An address as there is room for it. */
data class ShownAddress(
    val whole: String,
    /** [whole], or its start and its end. */
    val shown: String,
)

/**
 * What tells the [servers] in a menu apart that would look the same, by their id, for lines [room] wide.
 * Shortened in the middle: the start and the end are what two addresses differ in. Two that would be
 * shortened to the same are left whole, over as many lines as that takes.
 */
@Composable
fun rememberServerAddresses(
    servers: List<ServerConfig>,
    style: TextStyle,
    room: Dp,
): Map<String, ShownAddress> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val measured = LocalTextStyle.current.merge(style)
    return remember(servers, measured, room, density, measurer) {
        val roomPx = with(density) { room.toPx() }
        shownAddresses(servers) { measurer.measure(it, measured, softWrap = false, maxLines = 1).size.width <= roomPx }
    }
}

internal fun shownAddresses(
    servers: List<ServerConfig>,
    fits: (String) -> Boolean,
): Map<String, ShownAddress> {
    val alike = servers.mapNotNull { server -> server.addressAmong(servers)?.let { Triple(server, it, it.cutInMiddle(fits)) } }
    return alike.associate { (server, whole, cut) ->
        val isUnique = alike.count { (other, _, otherCut) -> other.label == server.label && otherCut == cut } == 1
        server.id to ShownAddress(whole, if (isUnique) cut else whole)
    }
}

private fun String.cutInMiddle(fits: (String) -> Boolean): String {
    if (fits(this)) return this

    // Of an odd number, the start gets one more.
    fun keeping(count: Int) = take((count + 1) / 2) + "…" + takeLast(count / 2)
    // The most that fits, found by halving: a longer one is never narrower.
    var fitting = 2
    var tooMany = length
    while (tooMany - fitting > 1) {
        val middle = (fitting + tooMany) / 2
        if (fits(keeping(middle))) fitting = middle else tooMany = middle
    }
    return keeping(fitting)
}

/** The second line of an entry in a menu of servers. A screen reader gets all of the address. */
@Composable
fun ServerAddress(
    address: ShownAddress,
    style: TextStyle,
    modifier: Modifier = Modifier,
) = Text(
    address.shown,
    modifier.semantics { contentDescription = address.whole },
    color = SashimiTextSecondary,
    fontWeight = FontWeight.Normal,
    maxLines = if (address.shown == address.whole) Int.MAX_VALUE else 1,
    overflow = TextOverflow.MiddleEllipsis,
    style = LocalTextStyle.current.merge(style),
)
