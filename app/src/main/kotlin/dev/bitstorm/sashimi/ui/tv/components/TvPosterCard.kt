package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.ui.components.LocalShowQualityBadges
import dev.bitstorm.sashimi.ui.components.LocalShowReviewRatings
import dev.bitstorm.sashimi.ui.components.LocalUseEpisodeRatings
import dev.bitstorm.sashimi.ui.components.NewBadgeBlue
import dev.bitstorm.sashimi.ui.components.QualityBadge
import dev.bitstorm.sashimi.ui.components.ReviewRatingBadge
import dev.bitstorm.sashimi.ui.components.WatchedGreen
import dev.bitstorm.sashimi.ui.components.cardTitle
import dev.bitstorm.sashimi.ui.components.displayTitle
import dev.bitstorm.sashimi.ui.components.episodeInfo
import dev.bitstorm.sashimi.ui.components.isYouTubeItem
import dev.bitstorm.sashimi.ui.components.yearText
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.accentShade
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

internal val PosterSize = DpSize(110.dp, 165.dp)
internal val WideSize = DpSize(220.dp, 124.dp)

/** What a card shows beside the title's own facts. */
data class TvCardItem(
    val item: BaseItemDto,
    val libraryName: String? = null,
    /** Unwatched episodes, for a series. */
    val newCount: Int? = null,
    /** On a list: added since the viewer last opened it. */
    val isNew: Boolean = false,
    /** A YouTube channel. */
    val isCircular: Boolean = false,
)

/** The phone's PosterCard at TV size, with focus. */
@Composable
fun TvPosterCard(
    card: TvCardItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    isHeld: Boolean = false,
    /** A second line under the title. */
    note: String? = null,
    width: Dp = PosterSize.width,
    /** A 16:9 picture instead of the cover. */
    isWide: Boolean = false,
) {
    val item = card.item
    val height =
        when {
            isWide -> width * 9 / 16
            card.isCircular -> width
            else -> width * 3 / 2
        }
    TvCard(
        onClick = onClick,
        artSize = DpSize(width, height),
        modifier = modifier,
        shape = if (card.isCircular) CircleShape else RoundedCornerShape(6.dp),
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.detail_more_options),
        isHeld = isHeld,
        art = {
            val pixels = rememberImageWidth(width)
            AsyncImage(
                model = LocalImageUrls.current.let { if (isWide) it.wide(item, pixels) else it.cardPoster(item, pixels) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        },
        overlay = { PosterBadges(card) },
        caption = {
            TvPosterTitle(cardTitle(item))
            if (note != null) {
                Text(
                    note,
                    Modifier.fillMaxWidth().padding(top = 1.dp),
                    color = SashimiTextSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 14.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

/** The name under a poster. */
@Composable
internal fun TvPosterTitle(title: String) =
    Text(
        title,
        Modifier.fillMaxWidth().padding(top = 6.dp),
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )

@Composable
private fun PosterBadges(card: TvCardItem) =
    Box(Modifier.fillMaxSize().padding(4.5.dp)) {
        val item = card.item
        val newCount = card.newCount ?: 0
        if (item.userData?.played == true) {
            Icon(
                Icons.Filled.CheckCircle,
                stringResource(R.string.detail_watched),
                Modifier.align(Alignment.TopEnd).size(17.dp),
                tint = WatchedGreen,
            )
        } else if (card.isNew || newCount > 0) {
            Text(
                if (card.isNew) {
                    stringResource(R.string.detail_badge_new)
                } else {
                    pluralStringResource(R.plurals.detail_badge_new_count, newCount, newCount)
                },
                Modifier
                    .align(Alignment.TopEnd)
                    .background(NewBadgeBlue, RoundedCornerShape(50))
                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
                fontSize = 11.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        val quality = item.qualityBadge
        if (LocalShowQualityBadges.current && !card.isCircular && quality != null) {
            QualityBadge(quality, Modifier.align(Alignment.BottomEnd))
        }
        // As on the phone's poster: an episode's rating is not its show's.
        val isEpisode = item.type == ItemType.EPISODE && item.seriesId != null
        val rating = item.communityRating ?: 0.0
        val showsRating = LocalShowReviewRatings.current && (!isEpisode || LocalUseEpisodeRatings.current)
        if (showsRating && !card.isCircular && rating > 0) ReviewRatingBadge(rating, Modifier.align(Alignment.BottomStart))
    }

/** The phone's Continue Watching card at TV size, with focus. */
@Composable
fun TvContinueWatchingCard(
    card: TvCardItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    isHeld: Boolean = false,
) {
    val item = card.item
    TvCard(
        onClick = onClick,
        artSize = WideSize,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        onLongClick = onLongClick,
        onLongClickLabel = stringResource(R.string.detail_more_options),
        isHeld = isHeld,
        art = {
            AsyncImage(
                model = LocalImageUrls.current.continueWatching(item, rememberImageWidth(WideSize.width)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.88f))))
            Progress(item, Modifier.align(Alignment.BottomStart))
        },
        caption = {
            Text(
                displayTitle(item),
                Modifier.fillMaxWidth().padding(top = 7.dp),
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                episodeInfo(item, isYouTubeItem(item, card.libraryName), episodeLetters()) ?: yearText(item).orEmpty(),
                Modifier.fillMaxWidth().padding(top = 2.dp),
                color = SashimiTextSecondary,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

@Composable
private fun Progress(
    item: BaseItemDto,
    modifier: Modifier,
) = Column(modifier.padding(8.dp)) {
    Row(
        Modifier.padding(bottom = 4.5.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, Modifier.size(14.dp), tint = SashimiLink)
        item.runTimeTicks?.let {
            val played = item.userData?.playbackPositionTicks ?: 0L
            val spoken = Formatting.remainingSpoken(it, played).asString()
            Text(
                Formatting.remaining(it, played).asString(),
                Modifier.semantics { text = AnnotatedString(spoken) },
                color = RemainingColor,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
    TvProgressBar(item.progressPercent.toFloat(), Modifier.fillMaxWidth())
}

/** How far a title has been watched, or with another [fill] downloaded. */
@Composable
fun TvProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    fill: Brush = WatchedFill,
) = Box(modifier.height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.28f))) {
    Box(
        Modifier
            .fillMaxHeight()
            .fillMaxWidth(fraction.coerceIn(0f, 1f))
            .background(fill, RoundedCornerShape(50)),
    )
}

private val RemainingColor = Color(0xFFE4E4E4)
private val WatchedFill get() = Brush.horizontalGradient(listOf(SashimiAccent, accentShade(Color(0xFFB07BE8))))
