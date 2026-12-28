package dev.bitstorm.sashimi.ui.tv.detail

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.ui.components.WatchedGreen
import dev.bitstorm.sashimi.ui.person.roleLine
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiSelected
import dev.bitstorm.sashimi.ui.tv.components.TvProgressBar
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusScale
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

private val EpisodeSize = DpSize(120.dp, 67.5.dp)
private val FaceSize = DpSize(52.dp, 52.dp)
private val CaptionColor = Color(0xFFA2A2A2)

/** One season. The selected one stays filled while focus is elsewhere. */
@Composable
internal fun TvSeasonTab(
    name: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val openSeason = stringResource(R.string.detail_open_season)
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .tvFocusScale(highlighted)
            .tvFocusRing(highlighted, shape)
            .background(if (isSelected) SashimiSelected else SashimiCard, shape)
            .tvClickable(interaction, onLongClick, openSeason, onClick)
            .semantics {
                role = Role.Tab
                selected = isSelected
            }.height(28.dp)
            .padding(horizontal = 12.dp),
        Alignment.Center,
    ) {
        Text(name, fontSize = 13.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun TvEpisodeCard(
    episode: BaseItemDto,
    isYouTube: Boolean,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) = TvCard(
    onClick = onClick,
    artSize = EpisodeSize,
    modifier = modifier,
    shape = RoundedCornerShape(4.dp),
    onLongClick = onLongClick,
    onLongClickLabel = stringResource(R.string.detail_more_options),
    isMarked = isCurrent,
    art = {
        AsyncImage(
            model = LocalImageUrls.current.primary(episode, rememberImageWidth(EpisodeSize.width)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (episode.userData?.played == true) {
            Icon(
                Icons.Filled.CheckCircle,
                stringResource(R.string.detail_watched),
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.5.dp)
                    .background(Color.Black, CircleShape)
                    .size(16.dp),
                tint = WatchedGreen,
            )
        }
        if (episode.progressPercent > 0) {
            TvProgressBar(episode.progressPercent.toFloat(), Modifier.align(Alignment.BottomStart).fillMaxWidth())
        }
    },
    caption = {
        Text(
            episode.name,
            Modifier.fillMaxWidth().padding(top = 6.dp),
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            tvEpisodeCaption(episode, isYouTube, LocalContext.current.resources),
            Modifier.fillMaxWidth().padding(top = 1.dp),
            color = CaptionColor,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    },
)

/** "S2:E4 • 52 min", or a video's date in place of numbers nobody uses. */
internal fun tvEpisodeCaption(
    episode: BaseItemDto,
    isYouTube: Boolean,
    resources: Resources,
): String {
    val season = episode.parentIndexNumber
    val number = episode.indexNumber
    val lead =
        when {
            isYouTube -> Formatting.shortAirDate(episode.premiereDate)
            season != null && number != null -> resources.episodeLetters().code(season, number, ":")
            else -> null
        }
    return listOfNotNull(lead, episode.runTimeTicks?.let { Formatting.runtimeMinutes(it).resolve(resources) }).joinToString(" • ")
}

@Composable
internal fun TvPersonCard(
    person: PersonInfo,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = TvCard(
    onClick = onClick,
    artSize = FaceSize,
    modifier = modifier,
    shape = CircleShape,
    width = 75.dp,
    art = {
        if (person.primaryImageTag != null) {
            AsyncImage(
                model = LocalImageUrls.current.person(person, rememberImageWidth(FaceSize.width)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    },
    caption = {
        PersonLine(person.name, Color.White, isName = true)
        person.roleLine?.asString()?.let { PersonLine(it, CaptionColor, isName = false) }
    },
)

@Composable
private fun PersonLine(
    text: String,
    color: Color,
    isName: Boolean,
) = Text(
    text,
    Modifier.fillMaxWidth().padding(top = if (isName) 5.dp else 0.dp),
    color = color,
    fontSize = if (isName) 12.sp else 11.sp,
    lineHeight = if (isName) 14.5.sp else 13.5.sp,
    fontWeight = if (isName) FontWeight.Medium else FontWeight.Normal,
    textAlign = TextAlign.Center,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)
