package dev.bitstorm.sashimi.ui.tv.detail

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.SeriesStatusBadge
import dev.bitstorm.sashimi.core.model.cleanedYouTubeTitle
import dev.bitstorm.sashimi.core.playback.AudioLanguageSummary
import dev.bitstorm.sashimi.ui.detail.AudioBadge
import dev.bitstorm.sashimi.ui.detail.DetailUiState
import dev.bitstorm.sashimi.ui.detail.LogoImage
import dev.bitstorm.sashimi.ui.detail.MediaBadge
import dev.bitstorm.sashimi.ui.detail.StatusBadge
import dev.bitstorm.sashimi.ui.detail.seasonSummary
import dev.bitstorm.sashimi.ui.detail.seasonTitle
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.accentShade
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import dev.bitstorm.sashimi.ui.util.uiPlural

/** The viewer's settings that change how a title's facts read. */
data class TvDetailSettings(
    val preferredAudio: String = "",
    val use24Hour: Boolean = false,
)

private val HeaderWidth = 500.dp
private val EndsColor get() = accentShade(Color(0xFFB28EDE))

/** Title, facts and overview, over the dark left side of the picture. */
@Composable
internal fun TvDetailHeader(
    state: DetailUiState,
    item: BaseItemDto,
    isYouTube: Boolean,
    settings: TvDetailSettings,
    modifier: Modifier = Modifier,
) = Column(modifier.width(HeaderWidth)) {
    val overview = Formatting.stripUrls(item.overview.orEmpty())
    when (item.type) {
        ItemType.SEASON -> SeasonWords(state, item)
        else -> {
            TitleWords(item, isYouTube, overview)
            Facts(state, item, settings)
            CertificateAndGenres(item)
        }
    }
    if (overview.isNotEmpty() && item.type != ItemType.SEASON) {
        Text(
            overview,
            Modifier.padding(top = 10.dp),
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 14.sp,
            lineHeight = 18.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TitleWords(
    item: BaseItemDto,
    isYouTube: Boolean,
    overview: String,
) {
    val title = tvTitle(item, isYouTube, episodeLetters())
    val images = LocalImageUrls.current
    val logoWidth = rememberImageWidth(300.dp)
    // Channels have no logos.
    val logo =
        when {
            isYouTube -> null
            item.type == ItemType.EPISODE -> images.seriesLogo(item, logoWidth)
            else -> images.logo(item, logoWidth)
        }
    LogoImage(logo, fallback = {}, Modifier.heightIn(max = 77.dp).widthIn(max = 300.dp).padding(bottom = 11.dp))
    if (item.type == ItemType.EPISODE) {
        item.seriesName?.let {
            Text(it.cleanedYouTubeTitle(), color = SashimiTextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
    Text(
        title,
        // The focus starts on Play, and never gets to these words.
        Modifier.announced(title, overview),
        fontSize = 20.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** An episode leads with its number, "S2:E4 · Dead Air After Midnight". */
internal fun tvTitle(
    item: BaseItemDto,
    isYouTube: Boolean,
    letters: EpisodeLetters,
): String {
    val season = item.parentIndexNumber
    val episode = item.indexNumber
    return when {
        item.type != ItemType.EPISODE -> item.name.cleanedYouTubeTitle()
        isYouTube || season == null || episode == null -> item.name
        else -> "${letters.code(season, episode, ":")} · ${item.name}"
    }
}

@Composable
private fun Facts(
    state: DetailUiState,
    item: BaseItemDto,
    settings: TvDetailSettings,
) {
    val isSeries = item.type == ItemType.SERIES
    FactRow(Modifier.padding(top = 6.dp)) {
        val context = LocalContext.current
        // Read so that a change of language composes this again.
        LocalConfiguration.current
        Fact(tvFacts(state, item).joinToString(" • ") { it.resolve(context.resources) })
        if (isSeries) {
            Ratings(state, item, separator = true)
            Status(state, item)
        } else {
            item.runTimeTicks?.let { Formatting.endsAt(it, settings.use24Hour) }?.let {
                Dot()
                Fact(it.asString(), EndsColor)
            }
        }
    }
    if (isSeries) return
    FactRow(Modifier.padding(top = 7.dp)) { Ratings(state, item, separator = false) }
    val info = state.mediaInfo
    val status = SeriesStatusBadge.from(item, state.seriesStatus)
    if (info == null && status == null) return
    FactRow(Modifier.padding(top = 7.dp)) {
        info?.videoResolution?.let { MediaBadge(it) }
        info?.videoCodec?.let { MediaBadge(Formatting.codec(it)) }
        val codec = info?.audioCodec
        val channels = info?.audioChannels
        if (codec != null && channels != null) AudioBadge(codec, channels)
        info?.let { AudioLanguageSummary.of(it.audioStreams, settings.preferredAudio) }?.let { MediaBadge(it.label()) }
        Status(state, item)
    }
}

/** "2023 • 3 Seasons" for a series; year or air date and runtime for the rest. */
internal fun tvFacts(
    state: DetailUiState,
    item: BaseItemDto,
): List<UiText> {
    if (item.type != ItemType.SERIES) return Formatting.detailMetadata(item)
    // Specials aren't a season anyone counts.
    val count = state.seasons.count { it.indexNumber != 0 }.takeIf { it > 0 } ?: item.childCount
    val seasons = count?.takeIf { it > 0 }?.let { uiPlural(R.plurals.detail_seasons, it) }
    return listOfNotNull(item.productionYear?.toString()?.let(UiText::Raw), seasons)
}

@Composable
private fun RowScope.Ratings(
    state: DetailUiState,
    item: BaseItemDto,
    separator: Boolean,
) {
    (item.communityRating ?: state.seriesCommunityRating)?.takeIf { it > 0 }?.let { rating ->
        if (separator) Dot()
        Image(painterResource(R.drawable.tmdb_logo), "TMDb", Modifier.height(13.dp))
        Rating("%.1f".format(rating))
    }
    (item.criticRating ?: state.seriesCriticRating)?.let {
        if (separator) Dot()
        val spoken = stringResource(R.string.detail_rotten_tomatoes, it)
        Rating("🍅 ${stringResource(R.string.downloads_percent, it)}", Modifier.semantics { contentDescription = spoken })
    }
}

@Composable
private fun Status(
    state: DetailUiState,
    item: BaseItemDto,
) {
    SeriesStatusBadge.from(item, state.seriesStatus)?.let { StatusBadge(it) }
}

@Composable
private fun CertificateAndGenres(item: BaseItemDto) {
    val genres = item.genres?.take(3).orEmpty()
    if (item.officialRating == null && genres.isEmpty()) return
    FactRow(Modifier.padding(top = 7.dp)) {
        item.officialRating?.let { Certificate(it) }
        if (genres.isNotEmpty()) {
            Text(
                genres.joinToString(" • "),
                color = SashimiTextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SeasonWords(
    state: DetailUiState,
    season: BaseItemDto,
) {
    Text(
        season.seriesName ?: seasonTitle(season).asString(),
        Modifier.announced(season.seriesName, seasonTitle(season).asString()),
        fontSize = 23.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        if (state.episodes.isEmpty()) seasonTitle(season).asString() else seasonSummary(season, state.episodes).asString(),
        Modifier.padding(top = 8.dp),
        color = SashimiTextSecondary,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
    )
    FactRow(Modifier.padding(top = 7.dp)) {
        (season.productionYear ?: season.premiereDate?.take(4)?.toIntOrNull())?.let { Fact("$it") }
        (season.officialRating ?: state.seriesOfficialRating)?.let { Certificate(it) }
        Status(state, season)
    }
}

@Composable
private fun FactRow(
    modifier: Modifier,
    content: @Composable RowScope.() -> Unit,
) = Row(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically, content)

/** Between two facts. */
@Composable
private fun Dot() = Fact("•", modifier = Modifier.notSpoken())

@Composable
private fun Fact(
    text: String,
    color: Color = SashimiTextSecondary,
    modifier: Modifier = Modifier,
) = Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1)

@Composable
private fun Rating(
    text: String,
    modifier: Modifier = Modifier,
) = Text(text, modifier, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)

@Composable
private fun Certificate(text: String) =
    Text(
        text,
        Modifier.border(1.dp, SashimiTextSecondary, RoundedCornerShape(2.5.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
        color = SashimiTextSecondary,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
