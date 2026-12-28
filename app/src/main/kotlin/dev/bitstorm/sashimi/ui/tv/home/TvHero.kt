package dev.bitstorm.sashimi.ui.tv.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.home.HeroTitles
import dev.bitstorm.sashimi.core.model.BackdropFade
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.ui.channels.CARD_CLOCK_MS
import dev.bitstorm.sashimi.ui.channels.ChannelLogo
import dev.bitstorm.sashimi.ui.channels.ChannelTag
import dev.bitstorm.sashimi.ui.channels.LiveRed
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.channels.timeLeft
import dev.bitstorm.sashimi.ui.components.displayTitle
import dev.bitstorm.sashimi.ui.components.isYouTubeItem
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import kotlinx.coroutines.delay
import java.time.Instant

internal val HeroHeight = 246.5.dp
private val PictureWidth = 438.dp
private const val CROSSFADE_MS = 600

/** The recent titles taking turns behind the first row. Only a picture: it never takes focus. */
@Composable
internal fun TvHero(
    titles: List<HeroTitle>,
    modifier: Modifier = Modifier,
) {
    if (titles.isEmpty()) return
    // By id, so a refresh that adds or drops titles doesn't jump to another one.
    var shownId by rememberSaveable { mutableStateOf("") }
    val index = titles.indexOfFirst { it.id == shownId }.coerceAtLeast(0)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(titles, index) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(HeroTitles.SLIDE_MS)
            shownId = titles[(index + 1) % titles.size].id
        }
    }
    Crossfade(titles[index], modifier.fillMaxWidth().height(HeroHeight), tween(CROSSFADE_MS), label = "hero") { title ->
        Box(Modifier.fillMaxWidth().height(HeroHeight)) {
            Picture(title.item, Modifier.align(Alignment.TopEnd))
            Words(title, Modifier.align(Alignment.TopStart))
        }
    }
}

@Composable
private fun Picture(
    item: BaseItemDto,
    modifier: Modifier,
) = AsyncImage(
    model = LocalImageUrls.current.continueWatching(item, rememberImageWidth(PictureWidth)),
    contentDescription = null,
    contentScale = ContentScale.Crop,
    modifier = modifier.size(PictureWidth, HeroHeight).backdropFade(),
)

/** The left and bottom edges fade into the page, by the app's shared [BackdropFade]. */
private fun Modifier.backdropFade(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(
            Brush.horizontalGradient(0f to Color.Transparent, BackdropFade.LEFT_FADE_END to Color.Black),
            blendMode = BlendMode.DstIn,
        )
        val stops = BackdropFade.verticalStops(fadeTop = false).map { (at, opaque) -> at to if (opaque) Color.Black else Color.Transparent }
        drawRect(Brush.verticalGradient(*stops.toTypedArray()), blendMode = BlendMode.DstIn)
    }

@Composable
private fun Words(
    title: HeroTitle,
    modifier: Modifier,
) {
    val item = title.item
    val isYouTube = isYouTubeItem(item, title.libraryName)
    Column(
        modifier.height(222.dp).widthIn(max = 430.dp).padding(start = 20.dp, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterVertically),
    ) {
        title.onAir?.let { OnAir(it) }
        Text(
            displayTitle(item),
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 20f)),
            fontSize = 32.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        heroEpisodeLine(item, isYouTube, episodeLetters())?.let {
            Text(
                it,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Facts(item, isYouTube)
        title.onAir?.current?.let { TimeLeft(it.end) }
        item.overview?.takeIf { it.isNotBlank() }?.let {
            Text(
                Formatting.stripUrls(it),
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 13.sp,
                lineHeight = 17.5.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Whose channel it is on, now. */
@Composable
private fun OnAir(card: ChannelCard) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ChannelTag(stringResource(R.string.home_live), LiveRed, 9.5.sp)
        ChannelLogo(card.channel, 18.dp, inWhite = true)
        Text(
            card.channel.name.uppercase(),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

@Composable
private fun TimeLeft(end: Instant) =
    Text(
        timeLeft(end, rememberNow(CARD_CLOCK_MS), LocalContext.current.resources),
        color = SashimiLink,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
    )

/** "S2 E4 • Dead Air After Midnight", or a video's own title on a channel. */
internal fun heroEpisodeLine(
    item: BaseItemDto,
    isYouTube: Boolean,
    letters: EpisodeLetters,
): String? {
    if (item.type != ItemType.EPISODE) return null
    val season = item.parentIndexNumber
    val episode = item.indexNumber
    if (isYouTube || season == null || episode == null) return item.name
    return "${letters.code(season, episode, " ")} • ${item.name}"
}

@Composable
private fun Facts(
    item: BaseItemDto,
    isYouTube: Boolean,
) = Row(horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
    item.communityRating?.takeIf { it > 0 }?.let { rating ->
        Row(horizontalArrangement = Arrangement.spacedBy(4.5.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.tmdb_logo), "TMDb", Modifier.height(13.dp))
            Fact("%.1f".format(rating), bold = true)
        }
    }
    item.criticRating?.let { Fact("🍅 $it%", bold = true, Modifier.semantics { contentDescription = "Rotten Tomatoes $it%" }) }
    if (isYouTube) {
        Formatting.shortAirDate(item.premiereDate)?.let { Fact(it) }
    } else {
        item.productionYear?.let { Fact("$it") }
        item.runTimeTicks?.let { Fact(Formatting.runtime(it).asString()) }
    }
}

@Composable
private fun Fact(
    text: String,
    bold: Boolean = false,
    modifier: Modifier = Modifier,
) = Text(
    text,
    modifier,
    color = Color.White.copy(alpha = 0.85f),
    fontSize = 13.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
)
