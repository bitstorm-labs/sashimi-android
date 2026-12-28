package dev.bitstorm.sashimi.ui.tv.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.admin.PlayModes
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.core.admin.SessionTitles
import dev.bitstorm.sashimi.core.admin.StreamCards
import dev.bitstorm.sashimi.core.admin.StreamState
import dev.bitstorm.sashimi.ui.admin.StreamPill
import dev.bitstorm.sashimi.ui.admin.asString
import dev.bitstorm.sashimi.ui.admin.stateColor
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.components.TvProgressBar
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

private val CardWidth = 260.dp
internal val StreamCardHeight = 235.dp
private val EpisodeColor = Color(0xFFB28EDE)

/** One stream, with the same words and colours as the phone's and Roku's card ([StreamCards]). */
@Composable
internal fun TvStreamCard(
    session: SessionInfoDto,
    /** Its panel is open: it stays highlighted though the panel has the focus. */
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val item = session.nowPlayingItem
    Column(
        modifier
            .tvRowHighlight(interaction.isHighlighted() || isOpen, shape = RoundedCornerShape(12.dp))
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .size(CardWidth, StreamCardHeight)
            .padding(13.dp),
    ) {
        Row(Modifier.height(90.dp), Arrangement.spacedBy(10.dp)) {
            Box {
                StreamPoster(session, DpSize(60.dp, 90.dp))
                StateDot(StreamCards.state(session), Modifier.align(Alignment.TopEnd).padding(4.dp))
            }
            About(session)
        }
        TvProgressBar(
            SessionTitles.progress(session.playState?.positionTicks, item?.runTimeTicks) ?: 0f,
            Modifier.fillMaxWidth().padding(top = 7.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 7.dp), Arrangement.SpaceBetween) {
            SmallText(SessionTitles.position(session.playState?.positionTicks, item?.runTimeTicks).orEmpty())
            SmallText(StreamCards.percentText(session).asString())
        }
        StreamPills(session)
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.18f)))
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), Arrangement.spacedBy(8.dp)) {
            SmallText(StreamCards.footerReason(session).asString(), Modifier.weight(1f), SashimiTextTertiary)
            SmallText(StreamCards.whereLabel(session).asString(), color = SashimiTextTertiary)
        }
    }
}

@Composable
private fun About(session: SessionInfoDto) {
    val title = StreamCards.title(session.nowPlayingItem, episodeLetters())
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            title.title,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallText(title.sub.asString(), Modifier.weight(1f, fill = false))
            if (title.ep.isNotEmpty()) {
                Text(
                    title.ep,
                    Modifier.background(EpisodeColor.copy(alpha = 0.22f), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp),
                    color = EpisodeColor,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).background(Color.White.copy(alpha = 0.24f), CircleShape), Alignment.Center) {
                Text(
                    StreamCards.initialOf(session.userName),
                    // The name is beside it.
                    Modifier.notSpoken(),
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                session.userName ?: stringResource(R.string.admin_unknown_viewer),
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        SmallText(StreamCards.deviceLine(session))
    }
}

@Composable
private fun SmallText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = SashimiTextSecondary,
) = Text(text, modifier, color = color, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun StateDot(
    state: StreamState,
    modifier: Modifier,
) {
    val spoken =
        when (state) {
            StreamState.PLAYING -> stringResource(R.string.admin_playing)
            StreamState.PAUSED -> stringResource(R.string.admin_paused)
            StreamState.OTHER -> null
        }
    Box(
        modifier
            .size(9.dp)
            .background(stateColor(state), CircleShape)
            .border(1.dp, Color.Black.copy(alpha = 0.6f), CircleShape)
            .semantics { if (spoken != null) contentDescription = spoken },
    )
}

@Composable
internal fun StreamPoster(
    session: SessionInfoDto,
    size: DpSize,
) = Box(Modifier.size(size).clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = 0.08f))) {
    session.nowPlayingItem?.let {
        AsyncImage(
            model = LocalImageUrls.current.cardPoster(it, rememberImageWidth(size.width)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StreamPills(session: SessionInfoDto) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), maxLines = 3) {
        val style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp)
        val mode = PlayModes.of(session.transcodingInfo)
        StreamCards.pills(session).forEach { StreamPill(it, mode, style) }
    }
