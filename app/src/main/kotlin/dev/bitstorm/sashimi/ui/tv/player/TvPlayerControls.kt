package dev.bitstorm.sashimi.ui.tv.player

import android.content.res.Resources
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.playback.Chapters
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.PlayerControlsLevel
import dev.bitstorm.sashimi.core.playback.PlayerMenu
import dev.bitstorm.sashimi.core.playback.SkipCountdown
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.ui.detail.LogoImage
import dev.bitstorm.sashimi.ui.player.EpisodeButtons
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.player.PlayingLine
import dev.bitstorm.sashimi.ui.player.chapterMarks
import dev.bitstorm.sashimi.ui.player.labelRes
import dev.bitstorm.sashimi.ui.player.skipLabelRes
import dev.bitstorm.sashimi.ui.player.skipSpoken
import dev.bitstorm.sashimi.ui.player.text
import dev.bitstorm.sashimi.ui.theme.SashimiAccentUnderWhite
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiSuccess
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiWarning
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvPanelColor
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusScale
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

private const val POLL_MS = 500L
private const val SKIP_POLL_MS = 200L
private val Digits = TextStyle(fontFeatureSettings = "tnum")

internal val PlayerMenu.titleRes: Int
    get() =
        when (this) {
            PlayerMenu.INFO -> R.string.player_menu_info
            PlayerMenu.CHAPTERS -> R.string.player_menu_chapters
            PlayerMenu.SPEED -> R.string.player_menu_speed
            PlayerMenu.SUBTITLES -> R.string.player_menu_subtitles
            PlayerMenu.QUALITY -> R.string.player_menu_quality
            PlayerMenu.VIEW_MODE -> R.string.player_menu_view_mode
            PlayerMenu.AUDIO -> R.string.player_menu_audio
        }

private val PlayerMenu.icon: ImageVector
    get() =
        when (this) {
            PlayerMenu.INFO -> Icons.Outlined.Info
            PlayerMenu.CHAPTERS -> Icons.AutoMirrored.Filled.FormatListBulleted
            PlayerMenu.SPEED -> Icons.Filled.Speed
            PlayerMenu.SUBTITLES -> Icons.Filled.Subtitles
            PlayerMenu.QUALITY -> Icons.Filled.Settings
            PlayerMenu.VIEW_MODE -> Icons.Filled.AspectRatio
            PlayerMenu.AUDIO -> Icons.AutoMirrored.Filled.VolumeUp
        }

/** The title above, the buttons and progress bar below. */
@Composable
internal fun TvPlayerControls(
    state: PlayerUiState,
    item: BaseItemDto?,
    chapters: List<PlayerChapter>,
    episodes: EpisodeButtons?,
    actions: TvPlayerActions,
    level: PlayerControlsLevel,
    clock: TvPlayerClock,
    use24Hour: Boolean,
    buttonsFocus: FocusRequester,
    onMenu: (PlayerMenu) -> Unit,
    scrubPicture: @Composable BoxScope.(positionMs: Long) -> Unit,
) {
    var positionMs by remember { mutableLongStateOf(clock.positionMs()) }
    var durationMs by remember { mutableLongStateOf(clock.durationMs()) }
    LaunchedEffect(clock) {
        while (true) {
            positionMs = clock.positionMs()
            durationMs = clock.durationMs()
            delay(POLL_MS)
        }
    }
    val scrub = level as? PlayerControlsLevel.Scrubbing
    Box(Modifier.fillMaxSize()) {
        TitleBar(state, item, positionMs, durationMs, use24Hour)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(210.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))),
        )
        if (scrub == null) {
            val menus = PlayerMenu.entries.filter { it != PlayerMenu.CHAPTERS || chapters.isNotEmpty() }
            val open = (level as? PlayerControlsLevel.Buttons)?.open
            // After the menus: going up to the row must not land on what leaves the episode.
            val menuNames = menus.associateWith { stringResource(it.titleRes) }
            val previous = stringResource(R.string.player_previous_episode)
            val next = stringResource(R.string.player_next_episode)
            val buttons =
                menus.map { RowButton(it.name, menuNames.getValue(it), it.icon, isOpen = it == open) { onMenu(it) } } +
                    if (episodes == null) {
                        emptyList()
                    } else {
                        listOf(
                            RowButton(
                                "previous",
                                previous,
                                Icons.Filled.SkipPrevious,
                                isEnabled = episodes.canPlayPrevious,
                                onClick = actions.onPreviousEpisode,
                            ),
                            RowButton(
                                "next",
                                next,
                                Icons.Filled.SkipNext,
                                isEnabled = episodes.canPlayNext,
                                onClick = actions.onNextEpisode,
                            ),
                        )
                    }
            ButtonsRow(buttons, buttonsFocus)
        }
        ProgressBar(scrub?.headMs ?: positionMs, durationMs, chapters, hasFocus = level !is PlayerControlsLevel.Buttons)
        if (scrub != null) {
            ScrubPreview(scrub.headMs, durationMs, scrubPicture)
            val resources = LocalContext.current.resources
            Chapters.nameAt(chapters, scrub.headMs)?.let { ChapterName(it.text(resources)) }
        } else {
            Times(positionMs, durationMs, isPaused = state.showPlayButton)
        }
    }
}

@Composable
private fun BoxScope.TitleBar(
    state: PlayerUiState,
    item: BaseItemDto?,
    positionMs: Long,
    durationMs: Long,
    use24Hour: Boolean,
) = Column(
    Modifier
        .align(Alignment.TopCenter)
        .fillMaxWidth()
        .background(Color.Black.copy(alpha = 0.45f))
        .padding(start = TvMargins.Side, end = TvMargins.Side, top = TvMargins.Vertical, bottom = 12.dp),
    Arrangement.spacedBy(6.dp),
) {
    val isEpisode = item?.type == ItemType.EPISODE
    Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 24.dp), Arrangement.spacedBy(6.dp)) {
            val images = LocalImageUrls.current
            val width = rememberImageWidth(220.dp)
            val logo = item?.let { if (isEpisode) images.seriesLogo(it, width) else images.logo(it, width) }
            LogoImage(logo, fallback = { Title(state.title) }, Modifier.heightIn(max = 48.dp).widthIn(max = 220.dp))
            // A film's year is with the other facts.
            if (isEpisode) state.subtitle?.let { Title(it.asString()) }
        }
        Text(
            ClockFormat.time(Instant.now().atZone(ZoneId.systemDefault()), use24Hour),
            fontSize = 21.sp,
            fontWeight = FontWeight.SemiBold,
            style = Digits,
        )
    }
    // Under the clock, and on the facts' line: beside the title it would take the title's room.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.padding(end = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val facts = tvPlayerFacts(LocalContext.current.resources, state, item, positionMs, durationMs, use24Hour)
            Fact(facts.joinToString(" · "))
            state.streamInfo?.let { stream ->
                if (facts.isNotEmpty()) Fact("·")
                Box(Modifier.size(6.5.dp).background(stream.method.color, CircleShape))
                Fact(stringResource(stream.labelRes))
            }
        }
        PlayingLine(state, Modifier.weight(1f))
    }
}

/** "October 14, 2025", "Finishes at 9:28 PM". */
internal fun tvPlayerFacts(
    resources: Resources,
    state: PlayerUiState,
    item: BaseItemDto?,
    positionMs: Long,
    durationMs: Long,
    use24Hour: Boolean,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): List<String> {
    // Played at 1.5x, what is left takes less time.
    val leftMs = ((durationMs - positionMs) / state.speed).toLong()
    return listOfNotNull(
        if (item?.type == ItemType.EPISODE) Formatting.premiereDateLong(item.premiereDate) else item?.productionYear?.toString(),
        ClockFormat
            .endTime(leftMs * Ticks.PER_MS, use24Hour, now, zone)
            ?.takeIf {
                durationMs > 0
            }?.let { resources.getString(R.string.player_tv_finishes_at, it) },
    )
}

private val StreamMethod.color: Color
    get() =
        when (this) {
            StreamMethod.DIRECT_PLAY -> SashimiSuccess
            StreamMethod.DIRECT_STREAM -> SashimiCaution
            StreamMethod.TRANSCODE -> SashimiWarning
        }

@Composable
private fun Title(text: String) =
    Text(text, fontSize = 18.5.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Fact(text: String) =
    Text(text, color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)

private class RowButton(
    /** Stays put when the language changes, unlike the title. */
    val id: String,
    val title: String,
    val icon: ImageVector,
    val isOpen: Boolean = false,
    /** Dimmed, and passed over by the remote, when not. */
    val isEnabled: Boolean = true,
    val onClick: () -> Unit,
)

@Composable
private fun BoxScope.ButtonsRow(
    buttons: List<RowButton>,
    focusRequester: FocusRequester,
) = Box(
    Modifier.align(Alignment.BottomEnd).padding(end = TvMargins.Side - 6.dp, bottom = 97.dp).width(
        (38 * buttons.size + 9 * (buttons.size - 1) + 12).dp,
    ),
) {
    TvRow(
        items = buttons,
        key = { it.id },
        focusRequester = focusRequester,
        contentPadding = PaddingValues(6.dp),
        spacing = 9.dp,
    ) { button, modifier ->
        val interaction = remember { TvInteractionSource() }
        val highlighted = interaction.isHighlighted() && button.isEnabled
        Box(
            modifier
                .tvFocusScale(highlighted)
                .tvFocusRing(highlighted, CircleShape)
                .size(38.dp)
                .alpha(if (button.isEnabled) 1f else 0.4f)
                .background(if (button.isOpen) OpenButton else ClosedButton, CircleShape)
                .then(
                    if (button.isEnabled) {
                        Modifier.tvClickable(
                            interaction,
                            onClick = button.onClick,
                        )
                    } else {
                        Modifier.semantics(mergeDescendants = true) { disabled() }
                    },
                ),
            Alignment.Center,
        ) { Icon(button.icon, contentDescription = button.title, Modifier.size(19.dp), tint = Color.White) }
    }
}

private val ClosedButton = Color(0xB83C3C44)
private val OpenButton = Color(0x9EB4B4BE)

@Composable
private fun BoxScope.ProgressBar(
    positionMs: Long,
    durationMs: Long,
    chapters: List<PlayerChapter>,
    hasFocus: Boolean,
) {
    val fraction = fraction(positionMs, durationMs)
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = TvMargins.Side)
            .padding(bottom = 81.dp)
            .fillMaxWidth()
            .height(16.dp),
        Alignment.CenterStart,
    ) {
        val shape = RoundedCornerShape(3.dp)
        val marks = remember(chapters, durationMs) { Chapters.marks(chapters, durationMs) }
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (hasFocus) 6.dp else 4.dp)
                .background(Color.White.copy(alpha = 0.3f), shape)
                .chapterMarks(marks, 1.5.dp),
        ) { Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Color.White, shape)) }
        if (hasFocus) {
            Box(
                Modifier
                    .centredAt(fraction, keepInside = false)
                    .tvFocusRing(true, CircleShape)
                    .size(16.dp)
                    .background(Color.White, CircleShape),
            )
        }
    }
}

@Composable
private fun BoxScope.Times(
    positionMs: Long,
    durationMs: Long,
    isPaused: Boolean,
) = Box(
    Modifier
        .align(Alignment.BottomCenter)
        .padding(horizontal = TvMargins.Side)
        .padding(bottom = 58.dp)
        .fillMaxWidth(),
) {
    Row(
        Modifier.centredAt(fraction(positionMs, durationMs), keepInside = true),
        Arrangement.spacedBy(5.dp),
        Alignment.CenterVertically,
    ) {
        Time(ClockFormat.elapsed(positionMs / 1_000))
        val icon = if (isPaused) Icons.Outlined.PlayCircle else Icons.Outlined.PauseCircle
        Icon(
            icon,
            contentDescription = stringResource(if (isPaused) R.string.player_tv_state_paused else R.string.player_tv_state_playing),
            Modifier.size(16.dp),
        )
    }
    if (durationMs > 0) {
        Box(Modifier.align(Alignment.CenterEnd)) { Time("−" + ClockFormat.elapsed((durationMs - positionMs) / 1_000)) }
    }
}

/** Where the times are otherwise: the scrubbed one is in the picture. */
@Composable
private fun BoxScope.ChapterName(name: String) =
    Text(
        name,
        Modifier
            .align(Alignment.BottomStart)
            .padding(horizontal = TvMargins.Side)
            .padding(bottom = 58.dp),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )

@Composable
private fun Time(text: String) = Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, style = Digits, maxLines = 1)

/** Where the viewer would land: a picture when there is one, and the time either way. */
@Composable
private fun BoxScope.ScrubPreview(
    headMs: Long,
    durationMs: Long,
    picture: @Composable BoxScope.(positionMs: Long) -> Unit,
) = Box(
    Modifier
        .align(Alignment.BottomCenter)
        .padding(horizontal = TvMargins.Side)
        .padding(bottom = 105.dp)
        .fillMaxWidth(),
) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        Modifier
            .centredAt(fraction(headMs, durationMs), keepInside = true)
            .size(224.dp, 126.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.6f))
            .border(1.5.dp, Color.White, shape),
        Alignment.BottomCenter,
    ) {
        picture(headMs)
        Box(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))),
        )
        Text(
            ClockFormat.elapsed(headMs / 1_000),
            Modifier.padding(bottom = 6.dp),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            style = Digits,
        )
    }
}

private fun fraction(
    positionMs: Long,
    durationMs: Long,
): Float = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

/** Centred on a point along the bar; [keepInside] stops it running past the ends. */
private fun Modifier.centredAt(
    fraction: Float,
    keepInside: Boolean,
): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, placeable.height) {
            val centred = (constraints.maxWidth * fraction - placeable.width / 2f).roundToInt()
            val last = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
            placeable.placeRelative(if (keepInside) centred.coerceIn(0, last) else centred, 0)
        }
    }

/** What the picture is and what it is about. Nothing to choose, so focus stays on its button. */
@Composable
internal fun TvPlayerInfo(
    state: PlayerUiState,
    item: BaseItemDto?,
    modifier: Modifier,
) = Column(
    modifier.background(TvPanelColor, RoundedCornerShape(12.dp)).padding(16.dp),
    Arrangement.spacedBy(8.dp),
) {
    Text(state.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    item?.overview?.let(Formatting::stripUrls)?.takeIf { it.isNotBlank() }?.let {
        Text(it, color = SashimiTextSecondary, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
    }
    val stream = state.streamInfo?.let { info -> listOfNotNull(stringResource(info.labelRes), info.detail).joinToString(" · ") }
    listOfNotNull(stream, state.activeQuality?.asString()).forEach { Text(it, color = SashimiTextSecondary, fontSize = 12.sp) }
}

/**
 * Skip Intro or Skip Credits, filling up as the segment plays. It has no focus
 * of its own: OK reaches it through the state machine, so it can never take
 * focus from an open menu. The white ring says when OK would press it.
 */
@Composable
internal fun BoxScope.TvSkipButton(
    segment: MediaSegmentDto,
    positionMs: () -> Long,
    hasFocus: Boolean,
    isLifted: Boolean,
    /** From a pointer or a screen reader. */
    onClick: () -> Unit,
) {
    var nowMs by remember(segment.id) { mutableLongStateOf(positionMs()) }
    LaunchedEffect(segment.id) {
        while (true) {
            nowMs = positionMs()
            delay(SKIP_POLL_MS)
        }
    }
    // Clear of the buttons row and the times while the controls show.
    val lift: Dp by animateDpAsState(if (isLifted) 96.dp else 0.dp, label = "skipLift")
    val seconds = nowMs / 1_000.0
    val left = SkipCountdown.secondsLeft(segment, seconds)
    val fraction = SkipCountdown.fraction(segment, seconds)
    val description = skipSpoken(segment.type, left).asString()
    val click by rememberUpdatedState(onClick)
    val interaction = remember { TvInteractionSource() }
    val highlighted = hasFocus || interaction.isHighlighted()
    Row(
        Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 55.dp, bottom = 55.dp)
            .offset(y = -lift)
            .scale(if (highlighted) 1.05f else 1f)
            .clip(CircleShape)
            .background(SkipBackground)
            .drawBehind { drawRect(SashimiAccentUnderWhite, size = Size(size.width * fraction, size.height)) }
            .border(if (highlighted) 2.dp else 0.5.dp, Color.White.copy(alpha = if (highlighted) 1f else 0.3f), CircleShape)
            // Not clickable(): that would let the arrows focus it.
            .hoverable(interaction)
            .pointerInput(Unit) { detectTapGestures { click() } }
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                onClick { true.also { click() } }
            }.height(38.dp)
            .padding(horizontal = 17.dp),
        Arrangement.spacedBy(7.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.SkipNext, contentDescription = null, Modifier.size(20.dp))
        Text(stringResource(skipLabelRes(segment.type)), Modifier.notSpoken(), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(SkipCountdown.clock(left), Modifier.notSpoken(), color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, style = Digits)
    }
}

private val SkipBackground = Color(0xD914121C)
