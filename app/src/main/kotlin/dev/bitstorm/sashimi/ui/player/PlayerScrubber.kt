package dev.bitstorm.sashimi.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.playback.Chapters
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.math.abs

/**
 * The bar on a phone or tablet: marks where chapters start and, between the times, the chapter
 * playing now or under the finger, which opens the list of them. Times are the title's own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerScrubber(
    chapters: List<PlayerChapter>,
    currentMs: () -> Long,
    totalMs: () -> Long,
    onSeek: (Long) -> Unit,
    /** True while a finger is on the bar or the list is open: the controls have to stay. */
    onHeld: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable (positionMs: Long, durationMs: Long) -> Unit = { _, _ -> },
) {
    var positionMs by remember { mutableLongStateOf(currentMs()) }
    var durationMs by remember { mutableLongStateOf(totalMs()) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isTouched by remember { mutableStateOf(false) }
    var isListOpen by remember { mutableStateOf(false) }
    var scrubbedTo by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            if (!isScrubbing) {
                positionMs = currentMs()
                durationMs = totalMs()
            }
            delay(POLL_MS)
        }
    }
    val held by rememberUpdatedState(onHeld)
    // A finger that rests on the bar holds them too: it only scrubs once it moves.
    val isHeld = isTouched || isScrubbing || isListOpen
    LaunchedEffect(isHeld) { held(isHeld) }
    DisposableEffect(Unit) { onDispose { held(false) } }

    fun seek(toMs: Long) {
        onSeek(toMs)
        positionMs = toMs
    }

    val shownMs = if (isScrubbing) scrubbedTo.toLong() else positionMs
    val marks = remember(chapters, durationMs) { Chapters.marks(chapters, durationMs) }
    val colors =
        SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = SashimiAccent,
            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
        )
    val slider = remember(durationMs) { SliderState(trackRange = 0f..durationMs.toFloat().coerceAtLeast(1f)) }
    slider.value = shownMs.toFloat()
    Column(modifier) {
        if (isScrubbing) preview(shownMs, durationMs)
        Slider(
            state = slider,
            modifier = Modifier.onTouch { isTouched = it },
            onValueChange = {
                isScrubbing = true
                scrubbedTo = it
            },
            onValueChangeFinished = {
                seek(scrubbedTo.toLong())
                isScrubbing = false
            },
            colors = colors,
            track = {
                SliderDefaults.Track(
                    it,
                    // The bar has a gap round the thumb.
                    Modifier.chapterMarks(marks, 2.dp, clearOf = shownMs.toFloat() / durationMs.coerceAtLeast(1)),
                    colors = colors,
                )
            },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(elapsed(shownMs), color = Color.White, fontSize = 12.sp)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp), Alignment.Center) {
                if (chapters.isNotEmpty()) {
                    val current = Chapters.indexAt(chapters, shownMs)
                    // The list opens from what is around it.
                    Box { ChapterList(chapters, current, isListOpen, onOpen = { isListOpen = it }, onPick = ::seek) }
                }
            }
            Text(elapsed(durationMs), color = Color.White, fontSize = 12.sp)
        }
    }
}

/** Tells of a finger from when it is put down until it is lifted, and leaves what it does to others. */
private fun Modifier.onTouch(tell: (Boolean) -> Unit) =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            tell(true)
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                tell(false)
            }
        }
    }

/** Where chapters start on a bar, [width] wide each and none within a thumb's reach of [clearOf]. */
internal fun Modifier.chapterMarks(
    marks: List<Float>,
    width: Dp,
    clearOf: Float? = null,
) = drawWithContent {
    drawContent()
    val width = width.toPx()
    for (mark in Chapters.apart(marks, least = 3 * width / size.width)) {
        if (clearOf != null && abs(mark - clearOf) * size.width < ThumbGap.toPx()) continue
        val at = if (layoutDirection == LayoutDirection.Rtl) 1 - mark else mark
        drawRect(Color.Black.copy(alpha = 0.6f), Offset(size.width * at - width / 2, 0f), Size(width, size.height))
    }
}

@Composable
private fun ChapterList(
    chapters: List<PlayerChapter>,
    /** Null before the first. */
    current: Int?,
    isOpen: Boolean,
    onOpen: (Boolean) -> Unit,
    onPick: (Long) -> Unit,
) {
    val resources = LocalContext.current.resources
    val name = current?.let { Chapters.name(chapters, it).text(resources) }
    val heading = stringResource(R.string.player_menu_chapters)
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button) { onOpen(true) }
            .semantics {
                contentDescription = heading
                name?.let { stateDescription = it }
            }.heightIn(min = ChapterRowHeight)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name ?: heading,
            Modifier.weight(1f, fill = false).clearAndSetSemantics {},
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(Icons.Filled.UnfoldMore, contentDescription = null, Modifier.size(16.dp), tint = Color.White)
    }
    val scroll = rememberScrollState()
    // Where the one playing is in the list, once it is laid out: names can take several lines.
    var currentRow by remember { mutableStateOf<IntRange?>(null) }
    LaunchedEffect(isOpen) {
        if (!isOpen) {
            currentRow = null
            return@LaunchedEffect
        }
        // Opens with the one playing in the middle.
        val row = snapshotFlow { currentRow.takeIf { scroll.viewportSize > 0 } }.filterNotNull().first()
        scroll.scrollTo((row.first + row.last - scroll.viewportSize) / 2)
    }
    DropdownMenu(isOpen, onDismissRequest = { onOpen(false) }, scrollState = scroll) {
        chapters.forEachIndexed { index, chapter ->
            DropdownMenuItem(
                modifier =
                    if (index == current) {
                        Modifier.onPlaced {
                            val top = it.positionInParent().y.toInt()
                            currentRow = top..top + it.size.height
                        }
                    } else {
                        Modifier
                    },
                text = {
                    Column {
                        Text(Chapters.name(chapters, index).text(resources))
                        Text(elapsed(chapter.startMs), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                    }
                },
                onClick = {
                    onOpen(false)
                    onPick(chapter.startMs)
                },
                leadingIcon = {
                    if (index == current) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.player_chapter_playing_now))
                    } else {
                        Box(Modifier.size(24.dp))
                    }
                },
            )
        }
    }
}

/** In the device's own digits. */
private fun elapsed(ms: Long): String = ClockFormat.elapsed(ms / 1_000, Locale.getDefault())

private val ThumbGap = 9.dp

/** A finger's worth. */
internal val ChapterRowHeight = 48.dp
private const val POLL_MS = 500L
