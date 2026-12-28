package dev.bitstorm.sashimi.ui.detail

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.SeriesStatusBadge
import dev.bitstorm.sashimi.core.playback.AudioLanguageSummary
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.asString

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MetadataRow(item: BaseItemDto) {
    val context = LocalContext.current
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    val parts = Formatting.detailMetadata(item).map { it.resolve(context.resources) }
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val endsAt = item.runTimeTicks?.let { Formatting.endsAt(it, use24Hour) }?.asString()

    if (parts.isNotEmpty() || endsAt != null) {
        // FlowRow: at a large font scale a plain Row squeezed "Ends at" into a
        // one-word-per-line column at the right edge; now it drops to its own line.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (parts.isNotEmpty()) {
                Text(parts.joinToString(" • "), color = SashimiTextSecondary, fontSize = 13.sp)
            }
            if (endsAt != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (parts.isNotEmpty()) Text("•", color = SashimiTextSecondary, fontSize = 13.sp)
                    Text(endsAt, color = SashimiAccent, fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RatingsAndMedia(
    state: DetailUiState,
    item: BaseItemDto,
) {
    // FlowRow so the chips wrap on a narrow phone instead of squeezing the last one.
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val community = item.communityRating ?: state.seriesCommunityRating
        val critic = item.criticRating ?: state.seriesCriticRating
        // TMDb community rating: the brand logo (colored, untinted) + score. Port
        // of PhoneDetailView.ratingsRow.
        if (community != null && community > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.tmdb_logo),
                    contentDescription = "TMDb",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.height(16.dp),
                )
                Text("%.1f".format(community), color = SashimiTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (critic != null) {
            Text(
                "🍅 ${stringResource(R.string.downloads_percent, critic)}",
                color = SashimiTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (!state.isSeries) {
            state.mediaInfo?.let { info ->
                info.videoResolution?.let { MediaBadge(it) }
                info.videoCodec?.let { MediaBadge(Formatting.codec(it)) }
                val ac = info.audioCodec
                val ch = info.audioChannels
                if (ac != null && ch != null) AudioBadge(codec = ac, channels = ch)
                // The language that will play, "+N" other languages (#219).
                val preferredAudio by ServiceLocator.appSettings.preferredAudioLanguage.collectAsStateWithLifecycle()
                AudioLanguageSummary.of(info.audioStreams, preferredAudio)?.let { MediaBadge(it.label()) }
            }
        }
        SeriesStatusBadge.from(item, state.seriesStatus)?.let { StatusBadge(it) }
    }
}

private val StatusContinuing = Color(0xFF3FBF7F)
private val StatusEnded = Color(0xFFB8B6C4)
private val StatusUpcoming = Color(0xFF5CADE6)

/**
 * Show-status badge at the end of the info row (series, season, episode): the word
 * in the status colour on that colour at 14% alpha. A rounded rectangle with the
 * same shape, text size/weight, padding and 1dp white (30%) border as the
 * neighbouring MediaBadge (#195, #222).
 */
@Composable
internal fun StatusBadge(badge: SeriesStatusBadge) {
    val color =
        when (badge.kind) {
            SeriesStatusBadge.Kind.CONTINUING -> StatusContinuing
            SeriesStatusBadge.Kind.ENDED -> StatusEnded
            SeriesStatusBadge.Kind.UPCOMING -> StatusUpcoming
        }
    Text(
        stringResource(badge.kind.labelRes),
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier =
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(color.copy(alpha = 0.14f))
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** Maps an audio codec to its Dolby/DTS wordmark drawable. Port of audioCodecLogoName. */
private fun audioLogoRes(codec: String): Int? =
    when (codec.uppercase(java.util.Locale.US)) {
        "AC3" -> R.drawable.dolby_digital
        "EAC3" -> R.drawable.dolby_digital_plus
        "TRUEHD" -> R.drawable.dolby_truehd
        "DTS", "DCA" -> R.drawable.dts
        else -> null
    }

/**
 * Audio pill: the real Dolby/DTS wordmark + channel string where the codec maps,
 * else a plain text badge. Port of PhoneDetailView.audioInfoBadge. The wordmarks
 * are forced white so the black-on-transparent Dolby TrueHD art stays visible on
 * the dark card (iOS renders it untinted and so shows it dark).
 */
@Composable
internal fun AudioBadge(
    codec: String,
    channels: Int,
) {
    val logo = audioLogoRes(codec)
    if (logo == null) {
        MediaBadge("${Formatting.codec(codec)} ${Formatting.channels(channels).asString()}")
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SashimiCard)
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Image(
            painter = painterResource(logo),
            contentDescription = codec,
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.height(10.dp),
        )
        Text(Formatting.channels(channels).asString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun MediaBadge(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier =
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(SashimiCard)
                .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
internal fun GenresCert(item: BaseItemDto) {
    val cert = item.officialRating
    val genres = item.genres?.take(3)?.joinToString(" • ")
    if (cert != null || !genres.isNullOrEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (cert != null) {
                Text(
                    cert,
                    color = SashimiTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(SashimiCard).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (!genres.isNullOrEmpty()) {
                Text(genres, color = SashimiTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "2026 · TV-MA · [Continuing]" for the season page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SeasonInfoRow(
    state: DetailUiState,
    season: BaseItemDto,
) {
    val parts =
        listOfNotNull(
            (season.productionYear ?: season.premiereDate?.take(4)?.toIntOrNull())?.toString(),
            season.officialRating ?: state.seriesOfficialRating,
        )
    val badge = SeriesStatusBadge.from(season, state.seriesStatus)
    if (parts.isEmpty() && badge == null) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = SashimiTextSecondary, fontSize = 13.sp)
        badge?.let { StatusBadge(it) }
    }
}
