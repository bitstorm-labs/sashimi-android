package dev.bitstorm.sashimi.ui.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedCard
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/** The colours of the card being drawn; the story screen provides them. */
internal val LocalWrappedColors = staticCompositionLocalOf { WrappedPurple }

private val HERO_MAX = 60.sp
private val TITLE_MAX = 44.sp
private val HERO_MIN = 20.sp
private val HERO_LINE_HEIGHT = 1.1.em
private val HORIZONTAL_PADDING = 24.dp
private val VERTICAL_PADDING = 56.dp
private val TOP_CLEARANCE = 72.dp // below the progress bars and the X
private const val FEATURE_POSTER_HEIGHT_SHARE = 0.35f
private val BOTTOM_CLEARANCE = 96.dp // keeps the summary clear of the Share button
private val POSTER_CORNER = 8.dp
private const val POSTER_ASPECT = 2f / 3f
private const val TILE_ALPHA = 0.18f
private const val TILE_MAX_LINES = 4
private val SMALL_TILE = 80.dp // below this a tile shows a monogram instead of the name
private val TILE_MIN_TEXT = 12.sp
private val FEATURE_POSTER = 168.dp
private val MOVIE_POSTER = 120.dp
private val ROW_POSTER = 40.dp
private val SUMMARY_POSTER = 64.dp
private val RANK_WIDTH = 32.dp

/**
 * One story card, laid out from the fixed copy. [posterUrl] gives a poster URL for an item id
 * at a pixel width, or null (unmatched title, no server) for a name tile.
 */
@Composable
fun WrappedCardContent(
    card: WrappedCard,
    wrapped: Wrapped,
    posterUrl: (itemId: String?, widthPx: Int) -> String?,
) {
    when (card) {
        WrappedCard.INTRO -> IntroCard(wrapped)
        WrappedCard.TIME -> TimeCard(wrapped)
        WrappedCard.COUNT -> CountCard(wrapped)
        WrappedCard.SHOW_OF_YEAR -> ShowOfYearCard(wrapped, posterUrl)
        WrappedCard.TOP_SHOWS -> TopShowsCard(wrapped, posterUrl)
        WrappedCard.MOVIES -> MoviesCard(wrapped, posterUrl)
        WrappedCard.HABITS -> HabitsCard(wrapped)
        WrappedCard.SUMMARY -> SummaryCard(wrapped, posterUrl)
    }
}

// --- building blocks ---

/**
 * A card's column, centred in the space between the progress bars and X ([TOP_CLEARANCE]) and
 * [bottom]. It never scrolls (that would fight drag-to-close): content taller than the space,
 * on a landscape phone or at a large font scale, is scaled down uniformly to fit. The lambda
 * gets the column's available height, for sizing posters.
 */
@Composable
private fun CardColumn(
    bottom: Dp = VERTICAL_PADDING,
    content: @Composable ColumnScope.(availableHeight: Dp) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .padding(start = HORIZONTAL_PADDING, end = HORIZONTAL_PADDING, top = TOP_CLEARANCE, bottom = bottom),
        contentAlignment = Alignment.Center,
    ) {
        val available = maxHeight
        Column(Modifier.fillMaxWidth().fitHeight()) { content(available) }
    }
}

/** Measures at natural height and, when that overflows the bounds, scales down about the centre. */
internal fun Modifier.fitHeight(): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val bounded = constraints.hasBoundedHeight
        val height = if (bounded) constraints.maxHeight else placeable.height
        val scale = if (height <= 0) 1f else fitScale(placeable.height, height)
        layout(placeable.width, height) {
            placeable.placeWithLayer(0, (height - placeable.height) / 2) {
                scaleX = scale
                scaleY = scale
            }
        }
    }

/** The uniform scale that fits [content] px into [available] px; 1 when it already fits. */
internal fun fitScale(
    content: Int,
    available: Int,
): Float = if (content <= available || content <= 0 || available <= 0) 1f else available.toFloat() / content

@Composable
private fun Eyebrow(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, color = LocalWrappedColors.current.secondary)
}

/** Big bold type that shrinks (down to [HERO_MIN]) before it would clip. */
@Composable
private fun Hero(
    text: String,
    maxSize: TextUnit = HERO_MAX,
    maxLines: Int = 3,
) {
    BasicText(
        text,
        style =
            TextStyle(
                color = LocalWrappedColors.current.text,
                fontSize = maxSize,
                fontWeight = FontWeight.Bold,
                lineHeight = HERO_LINE_HEIGHT,
            ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = HERO_MIN, maxFontSize = maxSize),
    )
}

@Composable
private fun Secondary(
    text: String,
    style: TextStyle = MaterialTheme.typography.titleLarge,
    maxLines: Int = 3,
) {
    Text(
        text,
        // Heading line breaking balances the lines instead of leaving one word alone on the last.
        style = style.copy(lineBreak = LineBreak.Heading),
        color = LocalWrappedColors.current.secondary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun LabeledValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Secondary(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        Text(
            value,
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = LocalWrappedColors.current.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A 2:3 poster, or the title's name on a tile when there is no poster or it fails to load. */
@Composable
internal fun WrappedPoster(
    itemId: String?,
    name: String,
    width: Dp,
    posterUrl: (String?, Int) -> String?,
    modifier: Modifier = Modifier,
    corner: Dp = POSTER_CORNER,
) {
    val url = posterUrl(itemId, rememberImageWidth(width))
    val poster = modifier.width(width).aspectRatio(POSTER_ASPECT).clip(RoundedCornerShape(corner))
    if (url == null) {
        NameTile(name, width, poster)
    } else {
        SubcomposeAsyncImage(
            model = url,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = poster,
            loading = { Box(Modifier.fillMaxSize().background(LocalWrappedColors.current.secondary.copy(alpha = TILE_ALPHA))) },
            error = { NameTile(name, width, Modifier.fillMaxSize()) },
        )
    }
}

@Composable
private fun NameTile(
    name: String,
    width: Dp,
    modifier: Modifier,
) {
    val colors = LocalWrappedColors.current
    val titleMedium = MaterialTheme.typography.titleMedium
    val tile = modifier.background(colors.secondary.copy(alpha = TILE_ALPHA)).padding(6.dp)
    if (width < SMALL_TILE) {
        // Too narrow for a name without breaking it mid-word: show a monogram. The full name is
        // printed beside every small tile, so the tile is hidden from accessibility.
        Box(tile.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
            BasicText(
                monogram(name),
                style = titleMedium.copy(color = colors.text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = TILE_MIN_TEXT, maxFontSize = titleMedium.fontSize),
            )
        }
    } else {
        Box(tile, contentAlignment = Alignment.Center) {
            // Long words shrink to fit rather than breaking mid-word.
            BasicText(
                name,
                style = titleMedium.copy(color = colors.text, textAlign = TextAlign.Center, lineBreak = LineBreak.Heading),
                maxLines = TILE_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = TILE_MIN_TEXT, maxFontSize = titleMedium.fontSize),
            )
        }
    }
}

/** The first letter or digit of [name], uppercased; the first character when there is none. */
internal fun monogram(name: String): String {
    val trimmed = name.trim()
    val first = trimmed.firstOrNull { it.isLetterOrDigit() } ?: trimmed.firstOrNull() ?: return ""
    return first.uppercase()
}

/** A 2:3 poster at most [max] wide and at most [FEATURE_POSTER_HEIGHT_SHARE] of [availableHeight] tall. */
private fun posterWidth(
    max: Dp,
    availableHeight: Dp,
): Dp = minOf(max, availableHeight * FEATURE_POSTER_HEIGHT_SHARE * POSTER_ASPECT)

// --- cards ---

@Composable
private fun IntroCard(w: Wrapped) {
    CardColumn {
        Eyebrow("Sashimi")
        Spacer(Modifier.height(12.dp))
        Hero(stringResource(R.string.wrapped_intro, w.year))
        WrappedFormat.since(w.since)?.let {
            Spacer(Modifier.height(16.dp))
            Secondary(it.asString())
        }
    }
}

@Composable
private fun TimeCard(w: Wrapped) {
    CardColumn {
        Eyebrow(stringResource(R.string.wrapped_you_watched_for))
        Spacer(Modifier.height(12.dp))
        Hero(WrappedFormat.hours(w.totalSeconds).asString())
        WrappedFormat.days(w.totalSeconds)?.let {
            Spacer(Modifier.height(16.dp))
            Secondary(it.asString())
        }
    }
}

@Composable
private fun CountCard(w: Wrapped) {
    val (hero, more) = WrappedFormat.count(w.episodes, w.movies)
    CardColumn {
        Eyebrow(stringResource(R.string.wrapped_you_watched))
        Spacer(Modifier.height(12.dp))
        Hero(hero.asString())
        more?.let {
            Spacer(Modifier.height(16.dp))
            Secondary(it.asString())
        }
    }
}

@Composable
private fun ShowOfYearCard(
    w: Wrapped,
    posterUrl: (String?, Int) -> String?,
) {
    val show = w.showOfYear ?: return
    CardColumn {
        Eyebrow(stringResource(R.string.wrapped_show_of_year_lead))
        Spacer(Modifier.height(20.dp))
        WrappedPoster(show.id, show.name, posterWidth(FEATURE_POSTER, it), posterUrl)
        Spacer(Modifier.height(20.dp))
        Hero(show.name, maxSize = TITLE_MAX)
        Spacer(Modifier.height(8.dp))
        Secondary(WrappedFormat.showLine(show.seconds, show.episodes).asString())
    }
}

@Composable
private fun TopShowsCard(
    w: Wrapped,
    posterUrl: (String?, Int) -> String?,
) {
    val colors = LocalWrappedColors.current
    CardColumn {
        Eyebrow(WrappedFormat.topShows(w.topShows.size).asString())
        Spacer(Modifier.height(16.dp))
        w.topShows.forEachIndexed { i, show ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    "${i + 1}",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.secondary,
                    modifier = Modifier.width(RANK_WIDTH),
                )
                WrappedPoster(show.id, show.name, ROW_POSTER, posterUrl)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        show.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Secondary(WrappedFormat.shortHours(show.seconds).asString(), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun MoviesCard(
    w: Wrapped,
    posterUrl: (String?, Int) -> String?,
) {
    val movie = w.movieOfYear
    val genre = w.topGenre?.takeIf { it.isNotBlank() }
    CardColumn {
        if (movie != null) {
            Eyebrow(stringResource(R.string.wrapped_movie_of_year_lead))
            Spacer(Modifier.height(16.dp))
            WrappedPoster(movie.id, movie.name, posterWidth(MOVIE_POSTER, it), posterUrl)
            Spacer(Modifier.height(16.dp))
            Hero(movie.name, maxSize = TITLE_MAX, maxLines = 2)
            Spacer(Modifier.height(8.dp))
            Secondary(WrappedFormat.plays(movie.plays).asString())
        }
        if (movie != null && genre != null) Spacer(Modifier.height(32.dp))
        if (genre != null) {
            Eyebrow(stringResource(R.string.wrapped_top_genre_lead))
            Spacer(Modifier.height(8.dp))
            Hero(genre, maxSize = TITLE_MAX, maxLines = 2)
        }
    }
}

@Composable
private fun HabitsCard(w: Wrapped) {
    val type = WrappedFormat.viewerType(w.viewerType)
    val day = WrappedFormat.biggestDay(w.biggestDay)
    CardColumn {
        if (type != null) {
            Eyebrow(type.first.asString())
            Spacer(Modifier.height(12.dp))
            Hero(type.second.asString())
            WrappedFormat.peakHour(w.peakHour)?.let {
                Spacer(Modifier.height(8.dp))
                Secondary(it.asString())
            }
            Spacer(Modifier.height(32.dp))
        }
        day?.let {
            LabeledValue(stringResource(R.string.wrapped_biggest_day), it.asString())
            Spacer(Modifier.height(20.dp))
        }
        if (w.longestStreakDays >=
            2
        ) {
            LabeledValue(stringResource(R.string.wrapped_longest_streak), WrappedFormat.dayCount(w.longestStreakDays).asString())
        }
    }
}

@Composable
private fun SummaryCard(
    w: Wrapped,
    posterUrl: (String?, Int) -> String?,
) {
    val favourite = WrappedFormat.summaryFavourite(w)
    CardColumn(bottom = BOTTOM_CLEARANCE) {
        Eyebrow("Sashimi")
        Hero(stringResource(R.string.wrapped_your_year, w.year), maxSize = TITLE_MAX, maxLines = 1)
        Spacer(Modifier.height(20.dp))
        if (favourite != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WrappedPoster(favourite.itemId, favourite.name, SUMMARY_POSTER, posterUrl)
                Spacer(Modifier.width(16.dp))
                LabeledValue(favourite.label.asString(), favourite.name, Modifier.weight(1f))
            }
            Spacer(Modifier.height(20.dp))
        }
        WrappedFormat.summaryStats(w).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                row.forEach { (label, value) -> LabeledValue(label.asString(), value.asString(), Modifier.weight(1f).padding(end = 8.dp)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
