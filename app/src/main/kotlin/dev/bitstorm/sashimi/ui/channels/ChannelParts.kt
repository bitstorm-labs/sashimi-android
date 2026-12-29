package dev.bitstorm.sashimi.ui.channels

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.channels.programmeDetail
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

private const val MS_PER_MINUTE = 60_000L
internal const val SECONDS_PER_MINUTE = 60L
internal val LiveRed = Color(0xFFFF453A)
internal val NewRed = Color(0xFFD32F2F)

/** The time by the server's clock, which the programmes go by, again every [everyMs]. */
@Composable
internal fun rememberNow(everyMs: Long): Instant =
    produceState(ServiceLocator.serverClock.now(), everyMs) {
        while (true) {
            delay(everyMs)
            value = ServiceLocator.serverClock.now()
        }
    }.value

internal fun clockTime(
    time: Instant,
    use24Hour: Boolean,
): String = ClockFormat.time(time.atZone(ZoneId.systemDefault()), use24Hour)

/** Begun minutes count, so the last one doesn't read as none. */
internal fun minutesLeft(
    until: Instant,
    now: Instant,
): Int = ((Duration.between(now, until).toMillis() + MS_PER_MINUTE - 1) / MS_PER_MINUTE).toInt().coerceAtLeast(0)

/** [minutesLeft] for a screen reader: "1 hour 51 minutes left". */
internal fun timeLeftSpoken(
    until: Instant,
    now: Instant,
    resources: Resources,
): String = Formatting.leftSpoken(minutesLeft(until, now).toLong()).resolve(resources)

/** "S2 E5 · Pilot · 2019 · ★ 8.1 · TV-14 · 45 min", without what the server doesn't know. */
internal fun ChannelCard.facts(resources: Resources): String {
    val letters = resources.episodeLetters()
    val item = item ?: return current?.detail?.words(letters).orEmpty()
    val line = item.programmeDetail?.words(letters)
    return listOfNotNull(
        line,
        // A film's detail already is its year.
        item.productionYear?.toString()?.takeIf { it != line },
        item.communityRating?.takeIf { it > 0 }?.let { "★ " + String.format(Locale.getDefault(), "%.1f", it) },
        item.officialRating,
        item.runTimeTicks?.takeIf { it >= Ticks.PER_SECOND * 60 }?.let { Formatting.runtime(it).resolve(resources) },
    ).joinToString(" · ")
}

/** "12 min left · Next: The Long Way Down". */
internal fun ChannelCard.schedule(
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
): String =
    if (isOffAir) {
        next?.let { resources.getString(R.string.player_card_back_at, clockTime(it.start, use24Hour)) }
            ?: channel.description?.ifBlank { null }
            ?: resources.getString(R.string.player_card_back_later)
    } else {
        listOfNotNull(
            current?.let { resources.getString(R.string.player_card_minutes_left, minutesLeft(it.end, now)) },
            next?.let { resources.getString(R.string.player_channel_next, it.title) },
        ).joinToString(" · ")
    }

/** All of a card in words, in the order that matters. */
internal fun ChannelCard.spoken(
    now: Instant,
    use24Hour: Boolean,
    resources: Resources,
): String {
    val on: Programme? = current
    if (on == null) return resources.getString(R.string.player_card_off_air_spoken, channel.name, schedule(now, use24Hour, resources))
    return listOfNotNull(
        resources.getString(R.string.player_card_now_spoken, channel.name, on.title),
        timeLeftSpoken(on.end, now, resources),
        next?.let { resources.getString(R.string.player_channel_next, it.title) },
    ).joinToString(". ")
}

@Composable
internal fun ChannelLogo(
    channel: VirtualChannel,
    size: Dp,
    modifier: Modifier = Modifier,
    inWhite: Boolean = false,
) {
    val url = LocalImageUrls.current.channelLogo(channel, inWhite) ?: return
    AsyncImage(url, contentDescription = null, modifier.size(size), contentScale = ContentScale.Fit)
}

/** The picture of a channel's card: what is on, whose channel it is, and how far in it is. */
@Composable
internal fun ChannelArt(
    card: ChannelCard,
    width: Dp,
    now: Instant,
    textSize: TextUnit,
) = Box(Modifier.fillMaxSize().background(Color(0xFF15141A))) {
    card.item?.let {
        AsyncImage(
            LocalImageUrls.current.continueWatching(it, rememberImageWidth(width)),
            contentDescription = null,
            Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f)),
        ),
    )
    Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Pill(Modifier.weight(1f, fill = false)) {
            ChannelLogo(card.channel, 13.dp, inWhite = true)
            Text(
                "${card.channel.number}  ${card.channel.name.uppercase()}",
                color = Color.White,
                fontSize = textSize,
                lineHeight = textSize * LINE_HEIGHT,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!card.isOffAir) {
            Pill(Modifier.padding(start = 8.dp)) {
                Box(Modifier.size(5.dp).background(LiveRed, CircleShape))
                Text(
                    stringResource(R.string.player_card_live),
                    color = Color.White,
                    fontSize = textSize,
                    lineHeight =
                        textSize * LINE_HEIGHT,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (card.isOffAir) {
        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, Modifier.size(14.dp), tint = SashimiTextSecondary)
            Text(
                stringResource(R.string.player_card_off_air),
                color = SashimiTextSecondary,
                fontSize = textSize,
                fontWeight = FontWeight.SemiBold,
            )
        }
    } else {
        ProgrammeBar(card.progress(now), 3.dp, Modifier.align(Alignment.BottomCenter).padding(8.dp))
    }
}

private const val LINE_HEIGHT = 1.25f

@Composable
private fun Pill(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = Row(
    modifier
        .clip(CircleShape)
        .background(Color.Black.copy(alpha = 0.6f))
        .border(0.5.dp, Color.White.copy(alpha = 0.28f), CircleShape)
        .padding(horizontal = 8.dp, vertical = 3.dp),
    Arrangement.spacedBy(4.dp),
    Alignment.CenterVertically,
) { content() }

/** How much of a programme is over. */
@Composable
internal fun ProgrammeBar(
    fraction: Float,
    height: Dp,
    modifier: Modifier = Modifier,
) = Box(
    modifier
        .fillMaxWidth()
        .height(height)
        .clip(CircleShape)
        .background(Color.White.copy(alpha = 0.28f)),
) {
    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(SashimiAccent, RoundedCornerShape(50)))
}

/** "NOW", "NEW": a word on a colour. */
@Composable
internal fun ChannelTag(
    text: String,
    color: Color,
    fontSize: TextUnit,
) = Text(
    text,
    Modifier.background(color, CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
    color = Color.White,
    fontSize = fontSize,
    lineHeight = fontSize * LINE_HEIGHT,
    fontWeight = FontWeight.ExtraBold,
    letterSpacing = 0.5.sp,
)
