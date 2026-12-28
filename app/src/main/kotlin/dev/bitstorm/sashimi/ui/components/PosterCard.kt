package dev.bitstorm.sashimi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

internal val WatchedGreen = Color(red = 0.29f, green = 0.73f, blue = 0.47f)
internal val NewBadgeBlue = Color(red = 0.29f, green = 0.55f, blue = 0.73f)

/** Between a card's picture and its title, and the smallest and largest that title gets. */
internal val CARD_TITLE_GAP = 4.dp
internal val MIN_TITLE_SIZE = 13.sp
internal val MAX_TITLE_SIZE = 16.sp

/**
 * Poster card shared by Recently Added, See All, Library grid, and Search. Port
 * of MobileRecentlyAddedCard: portrait (or circular for YouTube series) cover
 * with a watched check, optional "X new" badge, quality badge (gated by
 * showQualityBadges), and a single-line title that scales with cover size.
 */
@Composable
fun PosterCard(
    item: BaseItemDto,
    width: Dp,
    modifier: Modifier = Modifier,
    libraryName: String? = null,
    isCircular: Boolean = false,
    /** A 16:9 picture instead of the cover. */
    isWide: Boolean = false,
    badgeCount: Int? = null,
    /** On a list: added since the viewer last opened it. */
    isNew: Boolean = false,
) {
    val showQualityBadges = LocalShowQualityBadges.current
    val showReviewRatings = LocalShowReviewRatings.current
    val useEpisodeRatings = LocalUseEpisodeRatings.current
    val shape = if (isCircular) CircleShape else RoundedCornerShape(8.dp)
    // Title font grows with the cover so bigger grids read better (Swift: 13–16).
    val titleSize = (width.value * 0.095f).coerceIn(MIN_TITLE_SIZE.value, MAX_TITLE_SIZE.value)

    Column(
        modifier = modifier.width(width),
        horizontalAlignment = if (isCircular) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        // The cover art is clipped to [shape]; badges live in this OUTER, unclipped
        // Box so a circular card's checkmark/"X new" badge at the corner isn't cut
        // off by the circle mask (matches the iOS ZStack, which clips only the art).
        Box(
            modifier =
                Modifier
                    .width(width)
                    .aspectRatio(
                        when {
                            isWide -> 16f / 9f
                            isCircular -> 1f
                            else -> 2f / 3f
                        },
                    ),
        ) {
            val pixels = rememberImageWidth(width)
            AsyncImage(
                model = LocalImageUrls.current.let { if (isWide) it.wide(item, pixels) else it.cardPoster(item, pixels) },
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(shape).background(SashimiCard),
            )

            if (item.userData?.played == true) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = stringResource(R.string.detail_watched),
                    tint = WatchedGreen,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp),
                )
            } else if (isNew || (badgeCount != null && badgeCount >= 1)) {
                Text(
                    text =
                        if (isNew) {
                            stringResource(R.string.detail_badge_new)
                        } else {
                            val count = badgeCount ?: 0
                            pluralStringResource(R.plurals.detail_badge_new_count, count, count)
                        },
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(NewBadgeBlue)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }

            val quality = item.qualityBadge
            if (showQualityBadges && !isCircular && quality != null) {
                QualityBadge(
                    label = quality,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                )
            }

            // Series/movie cards carry the overall rating in communityRating, so the
            // pill is correct as-is. An EPISODE's communityRating is that episode's
            // score (not the show's), and the card has no series-level rating to fall
            // back on — so by default (useEpisodeRatings off) we suppress the pill on
            // episode cards. In practice the badge only ever renders on series/movie
            // cards anyway: Continue Watching / Next Up use ContinueWatchingCard (no
            // pill), TV Recently Added / browse / search return Series items, and the
            // only episode cards (YouTube) are circular (excluded by !isCircular).
            val isEpisode = item.type == ItemType.EPISODE && item.seriesId != null
            val rating = item.communityRating ?: 0.0
            if (showReviewRatings && !isCircular && rating > 0 && (!isEpisode || useEpisodeRatings)) {
                ReviewRatingBadge(
                    rating = rating,
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp),
                )
            }
        }

        Text(
            text = cardTitle(item),
            color = SashimiTextPrimary,
            fontSize = titleSize.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(width).padding(top = CARD_TITLE_GAP),
        )
    }
}

internal fun cardTitle(item: BaseItemDto): String =
    when (item.type) {
        ItemType.MOVIE -> item.name
        ItemType.SERIES -> item.name.cleanedYouTubeTitle()
        ItemType.EPISODE -> (item.seriesName ?: item.name).cleanedYouTubeTitle()
        else -> item.name
    }
