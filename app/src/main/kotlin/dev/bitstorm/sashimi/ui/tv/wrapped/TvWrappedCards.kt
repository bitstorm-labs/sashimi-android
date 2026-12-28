package dev.bitstorm.sashimi.ui.tv.wrapped

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedCard
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.wrapped.LocalWrappedColors
import dev.bitstorm.sashimi.ui.wrapped.WrappedFormat
import dev.bitstorm.sashimi.ui.wrapped.WrappedPoster
import dev.bitstorm.sashimi.ui.wrapped.fitHeight
import dev.bitstorm.sashimi.ui.wrapped.wrappedHomeTitle

/** One card of the story: the phone's words, laid out for a wide screen across the room. */
@Composable
internal fun TvWrappedCardContent(
    card: WrappedCard,
    wrapped: Wrapped,
    posterUrl: (String?, Int) -> String?,
) = Row(
    Modifier
        .fillMaxSize()
        .padding(start = TvMargins.Side, top = 70.dp, end = TvMargins.Side, bottom = 40.dp)
        // Long names at a large text size: smaller rather than cut off.
        .fitHeight(),
    Arrangement.spacedBy(42.dp),
    Alignment.CenterVertically,
) {
    when (card) {
        WrappedCard.INTRO ->
            Words {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, Modifier.size(44.dp), tint = LocalWrappedColors.current.secondary)
                Lead("Sashimi", Modifier.padding(top = 10.dp))
                Big(wrappedHomeTitle(wrapped.year), 68.sp)
                WrappedFormat.since(wrapped.since)?.let { Line(it.asString()) }
            }
        WrappedCard.TIME ->
            Words {
                Lead(stringResource(R.string.wrapped_you_watched_for))
                Big(WrappedFormat.hours(wrapped.totalSeconds).asString(), 95.sp)
                WrappedFormat.days(wrapped.totalSeconds)?.let { Line(it.asString()) }
            }
        WrappedCard.COUNT ->
            Words {
                val (count, more) = WrappedFormat.count(wrapped.episodes, wrapped.movies)
                Lead(stringResource(R.string.wrapped_you_watched))
                Big(count.asString(), 85.sp)
                more?.let { Line(it.asString()) }
            }
        WrappedCard.SHOW_OF_YEAR ->
            wrapped.showOfYear?.let { show ->
                WrappedPoster(show.id, show.name, 250.dp, posterUrl, Modifier.shadow(24.dp, RoundedCornerShape(12.dp)), corner = 12.dp)
                Words {
                    Lead(stringResource(R.string.wrapped_show_of_year_lead))
                    Big(show.name, 52.sp, maxLines = 3)
                    Line(WrappedFormat.showLine(show.seconds, show.episodes).asString())
                }
            }
        WrappedCard.TOP_SHOWS -> TopShows(wrapped, posterUrl)
        WrappedCard.MOVIES -> Movies(wrapped, posterUrl)
        WrappedCard.HABITS -> Habits(wrapped)
        WrappedCard.SUMMARY -> Summary(wrapped)
    }
}

@Composable
private fun RowScope.Words(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.weight(1f), content = content)

@Composable
private fun Lead(
    text: String,
    modifier: Modifier = Modifier,
) = Text(
    text,
    modifier,
    color = LocalWrappedColors.current.secondary,
    fontSize = 18.sp,
    lineHeight = 22.sp,
    fontWeight = FontWeight.SemiBold,
)

/** Shrinks before it would be cut off. */
@Composable
private fun Big(
    text: String,
    size: TextUnit,
    maxLines: Int = 1,
) = BasicText(
    text,
    Modifier.padding(top = 7.dp, bottom = 9.dp).widthIn(max = 750.dp),
    style =
        TextStyle(
            color = LocalWrappedColors.current.text,
            fontSize = size,
            lineHeight = 1.08.em,
            letterSpacing = (-0.5).sp,
            fontWeight = FontWeight.ExtraBold,
        ),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = size),
)

@Composable
private fun Line(text: String) =
    Text(
        text,
        color = LocalWrappedColors.current.secondary,
        fontSize = 20.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )

@Composable
private fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 24.sp,
) = Column(modifier, Arrangement.spacedBy(3.dp)) {
    val colors = LocalWrappedColors.current
    Text(label, color = colors.secondary, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    Text(
        value,
        color = colors.text,
        fontSize = size,
        lineHeight = 1.2.em,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowScope.TopShows(
    wrapped: Wrapped,
    posterUrl: (String?, Int) -> String?,
) = Words {
    val colors = LocalWrappedColors.current
    Lead(WrappedFormat.topShows(wrapped.topShows.size).asString(), Modifier.padding(bottom = 13.dp))
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        wrapped.topShows.forEachIndexed { i, show ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.width(42.dp), color = colors.secondary, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                WrappedPoster(show.id, show.name, 42.dp, posterUrl, corner = 5.dp)
                Text(
                    show.name,
                    Modifier.padding(horizontal = 16.dp).weight(1f),
                    color = colors.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    WrappedFormat.shortHours(show.seconds).asString(),
                    color = colors.secondary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun RowScope.Movies(
    wrapped: Wrapped,
    posterUrl: (String?, Int) -> String?,
) {
    val movie = wrapped.movieOfYear
    val genre = wrapped.topGenre?.takeIf { it.isNotBlank() }
    if (movie == null) {
        Words {
            Lead(stringResource(R.string.wrapped_top_genre_lead))
            Big(genre.orEmpty(), 85.sp)
        }
        return
    }
    WrappedPoster(movie.id, movie.name, 250.dp, posterUrl, Modifier.shadow(24.dp, RoundedCornerShape(12.dp)), corner = 12.dp)
    Words {
        Lead(stringResource(R.string.wrapped_movie_of_year_lead))
        Big(movie.name, 52.sp, maxLines = 3)
        Line(WrappedFormat.plays(movie.plays).asString())
        genre?.let { Stat(stringResource(R.string.wrapped_top_genre_lead), it, Modifier.padding(top = 28.dp), size = 28.sp) }
    }
}

@Composable
private fun RowScope.Habits(wrapped: Wrapped) =
    Words {
        val type = WrappedFormat.viewerType(wrapped.viewerType)
        type?.let { (lead, name) ->
            Lead(lead.asString())
            Big(name.asString(), 85.sp)
            WrappedFormat.peakHour(wrapped.peakHour)?.let { Line(it.asString()) }
            Spacer(Modifier.height(32.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(60.dp)) {
            // The whole card when there is nothing above them.
            val size = if (type == null) 52.sp else 28.sp
            WrappedFormat
                .biggestDay(
                    wrapped.biggestDay,
                )?.let { Stat(stringResource(R.string.wrapped_biggest_day), it.asString(), size = size) }
            if (wrapped.longestStreakDays >=
                2
            ) {
                Stat(
                    stringResource(R.string.wrapped_longest_streak),
                    WrappedFormat.dayCount(wrapped.longestStreakDays).asString(),
                    size = size,
                )
            }
        }
    }

private const val STATS_IN_ROW = 3

@Composable
private fun RowScope.Summary(wrapped: Wrapped) =
    Words {
        Lead("Sashimi")
        Big(stringResource(R.string.wrapped_your_year, wrapped.year), 52.sp)
        Spacer(Modifier.height(22.dp))
        val favourite = WrappedFormat.summaryFavourite(wrapped)?.let { it.label to UiText.Raw(it.name) }
        Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
            (listOfNotNull(favourite) + WrappedFormat.summaryStats(wrapped)).chunked(STATS_IN_ROW).forEach { stats ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(30.dp)) {
                    stats.forEach { (label, value) -> Stat(label.asString(), value.asString(), Modifier.weight(1f)) }
                    repeat(STATS_IN_ROW - stats.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
