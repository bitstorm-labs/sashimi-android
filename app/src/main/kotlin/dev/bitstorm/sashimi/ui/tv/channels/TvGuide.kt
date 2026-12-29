package dev.bitstorm.sashimi.ui.tv.channels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelGuide
import dev.bitstorm.sashimi.core.channels.GuideJump
import dev.bitstorm.sashimi.core.channels.GuidePage
import dev.bitstorm.sashimi.core.channels.GuideState
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.CARD_CLOCK_MS
import dev.bitstorm.sashimi.ui.channels.ChannelLogo
import dev.bitstorm.sashimi.ui.channels.ChannelTag
import dev.bitstorm.sashimi.ui.channels.NewRed
import dev.bitstorm.sashimi.ui.channels.PickedProgramme
import dev.bitstorm.sashimi.ui.channels.ReminderUi
import dev.bitstorm.sashimi.ui.channels.airs
import dev.bitstorm.sashimi.ui.channels.airsSpoken
import dev.bitstorm.sashimi.ui.channels.dateAndTime
import dev.bitstorm.sashimi.ui.channels.label
import dev.bitstorm.sashimi.ui.channels.railColor
import dev.bitstorm.sashimi.ui.channels.rememberGuide
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.channels.rememberReminderUi
import dev.bitstorm.sashimi.ui.channels.spoken
import dev.bitstorm.sashimi.ui.channels.times
import dev.bitstorm.sashimi.ui.channels.timesSpoken
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvCannotLoad
import dev.bitstorm.sashimi.ui.tv.components.TvPage
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvLostFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvPanelLine
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import kotlinx.coroutines.launch
import java.time.Instant

private const val CARDS = 3
private val RowHeight = 62.dp
private val NameWidth = 168.dp
private val Gap = 6.dp
private val TurnWidth = 24.dp

/**
 * Where a row's first card is. The days begin there too: further left they would be what Left from
 * a first card finds, before the side menu.
 */
private val CardsStart = NameWidth + Gap + TurnWidth + Gap
private val CardShape = RoundedCornerShape(6.dp)

/** What the guide can do, so it can be tested without a server. */
internal class TvGuideActions(
    val onJump: (GuideJump) -> Unit = {},
    val onTurn: (channelId: String, to: Instant) -> Unit = { _, _ -> },
    val onWatch: (ChannelGuide) -> Unit = {},
    val onRetry: () -> Unit = {},
    val loadItem: suspend (itemId: String) -> BaseItemDto? = { null },
    val reminders: ReminderUi = ReminderUi(),
    /** Opens the channels, to change them; null for who may not. The panel calls `onDone` to close. */
    val manage: (@Composable (onDone: () -> Unit) -> Unit)? = null,
)

/** The week's guide: a section of its own, or over a channel being watched ([onClose]). */
@Composable
internal fun TvGuideScreen(
    use24Hour: Boolean,
    onWatch: (ChannelGuide) -> Unit,
    /** The channel to start at. */
    startsAt: String? = null,
    onClose: (() -> Unit)? = null,
) {
    val vm = rememberGuide()
    val state by vm.guide.state.collectAsStateWithLifecycle()
    val tick = rememberNow(CARD_CLOCK_MS)
    val mayManage by ServiceLocator.channelManagement.isOffered.collectAsStateWithLifecycle()
    TvGuide(
        state = state,
        time = remember(tick, state) { vm.guide.time() },
        use24Hour = use24Hour,
        jump = vm.jump,
        turnedTo = vm.turnedTo,
        actions =
            TvGuideActions(
                vm::jumpTo,
                { id, to -> vm.turnedTo[id] = to },
                onWatch,
                vm::load,
                vm::item,
                rememberReminderUi(ServiceLocator.reminders),
                // Not over a channel somebody is watching.
                manage = if (mayManage && onClose == null) ({ onDone -> TvChannelsPanel(onDone = onDone) }) else null,
            ),
        startsAt = startsAt,
        onClose = onClose,
    )
}

/**
 * Channels down, and three programmes of each across: what is on, then what follows. A row turns its own
 * pages. The cards stay where they are, so Up and Down keep the viewer in the same place of the next row.
 */
@Composable
internal fun TvGuide(
    state: GuideState,
    time: Instant,
    use24Hour: Boolean,
    jump: GuideJump?,
    turnedTo: Map<String, Instant>,
    actions: TvGuideActions,
    startsAt: String? = null,
    onClose: (() -> Unit)? = null,
) {
    var picked by remember { mutableStateOf<PickedProgramme?>(null) }
    var showsReminders by remember { mutableStateOf(false) }
    var isManaging by remember { mutableStateOf(false) }
    val isOverPicture = onClose != null
    if (onClose != null) {
        BackHandler(onBack = onClose)
        // Opened over a channel it is about what is on, not about the day somebody looked at last.
        DisposableEffect(Unit) { onDispose { actions.onJump(GuideJump.all(time).first()) } }
    }
    Box(Modifier.fillMaxSize().then(if (isOverPicture) Modifier.background(Color.Black.copy(alpha = 0.8f)) else Modifier)) {
        val sides = PaddingValues(start = if (isOverPicture) TvMargins.Side else 20.dp, end = TvMargins.Side)
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(sides).padding(top = TvMargins.Vertical, bottom = 10.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.player_guide), color = SashimiTextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    dateAndTime(time, use24Hour, LocalContext.current.resources),
                    color = SashimiTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            val failure = state.failure
            when {
                state.rows.isNotEmpty() ->
                    Week(
                        state.rows,
                        time,
                        use24Hour,
                        jump,
                        turnedTo,
                        actions,
                        startsAt,
                        sides,
                        isPaused = picked != null || showsReminders || isManaging,
                        onReminders = { showsReminders = true },
                        onManage = actions.manage?.let { { isManaging = true } },
                    ) { picked = it }
                failure != null ->
                    TvCannotLoad(failure, TvPage.GUIDE, isTrying = state.isLoading, actions.onRetry, onBack = onClose)
                state.isLoading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                else ->
                    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.player_guide_no_channels),
                            Modifier.announced(),
                            color = SashimiTextSecondary,
                            fontSize = 16.sp,
                        )
                        if (actions.manage != null) {
                            val button = remember { FocusRequester() }
                            TvFirstFocus(button)
                            LaunchedEffect(isManaging) { if (!isManaging) button.requestFocusWhenPlaced() }
                            TvButton(stringResource(R.string.channels_manage), { isManaging = true }, Modifier.focusRequester(button))
                        }
                    }
            }
        }
        picked?.let { ProgrammePanel(it, use24Hour, actions.loadItem, actions.reminders) { picked = null } }
        if (isManaging) actions.manage?.invoke { isManaging = false }
        if (showsReminders) TvRemindersPanel(actions.reminders, use24Hour) { showsReminders = false }
    }
}

@Composable
private fun Week(
    rows: List<ChannelGuide>,
    time: Instant,
    use24Hour: Boolean,
    jump: GuideJump?,
    turnedTo: Map<String, Instant>,
    actions: TvGuideActions,
    startsAt: String?,
    sides: PaddingValues,
    /** Something has been opened over it. */
    isPaused: Boolean,
    onReminders: () -> Unit,
    onManage: (() -> Unit)?,
    onPick: (PickedProgramme) -> Unit,
) {
    val resources = LocalContext.current.resources
    val pages = rows.map { GuidePage(it.programmes, turnedTo[it.id] ?: jump?.target, time, CARDS) }
    // Where to begin: the channel that plays, else the first that has anything planned.
    val startRow =
        remember {
            rows
                .indexOfFirst { startsAt != null && it.channel.isSameAs(startsAt) && it.programmes.isNotEmpty() }
                .takeIf { it >= 0 }
                ?: pages.indexOfFirst { it.shown.isNotEmpty() }
        }
    // The card the viewer was on last, also after watching from it.
    var lastRow by rememberSaveable { mutableStateOf("") }
    var lastSlot by rememberSaveable { mutableIntStateOf(0) }
    val knownRow = rows.indexOfFirst { it.id == lastRow }.takeIf { it >= 0 && pages[it].shown.isNotEmpty() }
    val targetRow = knownRow ?: startRow
    val targetSlot = if (knownRow == null) 0 else lastSlot.coerceAtMost(pages[knownRow].shown.lastIndex)
    val target = remember { FocusRequester() }
    val page = remember { FocusRequester() }
    val remindersButton = remember { FocusRequester() }
    val manageButton = remember { FocusRequester() }
    // Where the viewer was when something opened over the guide.
    var cameFrom by remember { mutableStateOf<FocusRequester?>(null) }
    val list = rememberLazyListState(startRow.coerceAtLeast(0))
    val scope = rememberCoroutineScope()
    var hasFocus by remember { mutableStateOf(false) }

    fun isInList() = targetRow < 0 || list.layoutInfo.visibleItemsInfo.any { it.index == targetRow }
    TvFirstFocus(target)
    TvLostFocus(page, { hasFocus }, isPaused)
    LaunchedEffect(isPaused) {
        val back = cameFrom ?: return@LaunchedEffect
        if (isPaused) return@LaunchedEffect
        val isBack = back.requestFocusWhenPlaced()
        cameFrom = null
        // With the last reminder its button goes as well.
        if (!isBack) target.requestFocusWhenPlaced()
    }
    LaunchedEffect(Unit) {
        // Laid out first, wherever it was left.
        withFrameNanos {}
        if (!isInList()) list.scrollToItem(targetRow)
    }

    Column(
        Modifier
            .fillMaxSize()
            .onFocusChanged { hasFocus = it.hasFocus }
            // OK in the side menu leads to the programmes, not to the days above them. An arrow goes straight across.
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Enter) {
                        val back = cameFrom
                        if (back != null) {
                            back.requestFocus()
                        } else if (isInList()) {
                            target.requestFocus()
                        } else {
                            scope.launch {
                                list.scrollToItem(targetRow)
                                target.requestFocusWhenPlaced()
                            }
                        }
                    }
                }
            }.focusGroup(),
    ) {
        Row(Modifier.padding(sides).padding(start = CardsStart), Arrangement.spacedBy(7.dp)) {
            Jumps(GuideJump.all(time), jump, actions.onJump, target.takeIf { targetRow < 0 })
            if (actions.reminders.all.isNotEmpty()) {
                val count = actions.reminders.all.size
                val shown = stringResource(R.string.player_reminders_count, count)
                val spoken = stringResource(R.string.player_reminders_count_spoken, count)
                Chip(shown, spoken, Modifier.focusRequester(remindersButton), Icons.Filled.Notifications) {
                    cameFrom = remindersButton
                    onReminders()
                }
            }
            if (onManage != null) {
                // Only its icon: with the days and the reminders there is no room for the words in every language.
                Chip(null, stringResource(R.string.channels_manage), Modifier.focusRequester(manageButton), Icons.Filled.Edit) {
                    cameFrom = manageButton
                    onManage()
                }
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().focusRequester(page).focusGroup(),
            state = list,
            contentPadding = PaddingValues(top = 12.dp, bottom = TvMargins.Vertical),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                ChannelRow(
                    row,
                    index,
                    pages[index],
                    // What it has been turned to: the focus stays on the arrow, and nothing else says so.
                    // Without the time left, or TalkBack would say it again every minute.
                    pages[index].shown.firstOrNull()?.let {
                        val on =
                            if (it.isOnAt(time)) {
                                resources.getString(R.string.player_guide_from_now)
                            } else {
                                it.airsSpoken(time, use24Hour, resources)
                            }
                        resources.getString(R.string.player_guide_from, it.title, on)
                    },
                    Modifier.padding(sides),
                    { actions.onTurn(row.id, it) },
                ) { slot, programme ->
                    ProgrammeCard(
                        programme.spoken(row.channel, time, use24Hour, resources),
                        programme,
                        programme.airs(time, use24Hour, resources),
                        isOn = programme.isOnAt(time),
                        onClick = {
                            if (programme.isOnAt(time)) {
                                actions.onWatch(row)
                            } else {
                                cameFrom = target
                                onPick(PickedProgramme(row.channel, programme))
                            }
                        },
                        Modifier
                            .then(if (index == targetRow && slot == targetSlot) Modifier.focusRequester(target) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    lastRow = row.id
                                    lastSlot = slot
                                }
                            },
                    )
                }
            }
        }
    }
}

/** Now, Tonight, and the next evenings: every row goes there at once. */
@Composable
private fun Jumps(
    places: List<GuideJump>,
    current: GuideJump?,
    onJump: (GuideJump) -> Unit,
    first: FocusRequester?,
) {
    val shown = places.firstOrNull { current != null && it.isSameAs(current) } ?: places.first()
    val entry = remember { FocusRequester() }
    val resources = LocalContext.current.resources
    Row(
        Modifier.focusProperties { onEnter = { entry.requestFocus() } }.focusGroup(),
        Arrangement.spacedBy(7.dp),
    ) {
        for (place in places) {
            val isSelected = place == shown
            Chip(
                place.label(resources),
                place.spoken(resources),
                Modifier
                    .then(if (isSelected) Modifier.focusRequester(entry) else Modifier)
                    .then(if (isSelected && first != null) Modifier.focusRequester(first) else Modifier),
                isSelected = isSelected,
            ) { onJump(place) }
        }
    }
}

@Composable
private fun Chip(
    /** Null for only the [icon]. */
    text: String?,
    spoken: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    /** Null for a button, which has nothing to be chosen from. */
    isSelected: Boolean? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { TvInteractionSource() }
    Row(
        modifier
            .tvFocusRing(interaction.isHighlighted(), CircleShape)
            .background(if (isSelected == true) SashimiAccent else SashimiCard, CircleShape)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
                if (isSelected != null) selected = isSelected
            }.height(27.dp)
            .padding(horizontal = 13.dp),
        Arrangement.spacedBy(5.dp),
        Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, contentDescription = null, Modifier.size(13.dp), tint = Color.White) }
        if (text != null) {
            Text(text, Modifier.notSpoken(), color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun ChannelRow(
    row: ChannelGuide,
    index: Int,
    page: GuidePage,
    pageSpoken: String?,
    modifier: Modifier,
    onTurn: (Instant) -> Unit,
    card: @Composable RowScope.(slot: Int, Programme) -> Unit,
) {
    var hasFocus by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(RowHeight).onFocusChanged { hasFocus = it.hasFocus },
        Arrangement.spacedBy(Gap),
        Alignment.CenterVertically,
    ) {
        ChannelName(row, index)
        // Reached only from the row's own cards: Left from a first card would otherwise find the one of another row.
        val earlier = stringResource(R.string.player_guide_earlier_on, row.name)
        Turn(Icons.AutoMirrored.Filled.KeyboardArrowLeft, earlier, pageSpoken, page.earlier, { hasFocus }, onTurn)
        if (page.shown.isEmpty()) {
            Text(stringResource(R.string.player_guide_nothing_planned), Modifier.weight(1f), color = SashimiTextSecondary, fontSize = 13.sp)
        }
        page.shown.forEachIndexed { slot, programme -> card(slot, programme) }
        // The last page's cards are as wide as any.
        if (page.shown.isNotEmpty()) repeat(CARDS - page.shown.size) { Spacer(Modifier.weight(1f)) }
        val later = stringResource(R.string.player_guide_later_on, row.name)
        Turn(Icons.AutoMirrored.Filled.KeyboardArrowRight, later, pageSpoken, page.later, { hasFocus }, onTurn)
    }
}

@Composable
private fun ChannelName(
    row: ChannelGuide,
    index: Int,
) = Row(Modifier.width(NameWidth).padding(end = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Box(
        Modifier
            .width(3.dp)
            .fillMaxHeight()
            .padding(vertical = 3.dp)
            .background(railColor(index), CircleShape),
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(row.channel, 18.dp)
            Line(row.name.uppercase(), 12.5.sp, SashimiTextPrimary, FontWeight.ExtraBold)
        }
        row.description?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = SashimiTextSecondary, fontSize = 10.sp, lineHeight = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Turns a row's page, by OK and never by coming past. It keeps its place and the focus where there is
 * nothing more to turn to: a focus that jumped off it would land where nobody was looking.
 */
@Composable
private fun Turn(
    icon: ImageVector,
    description: String,
    state: String?,
    to: Instant?,
    rowHasFocus: () -> Boolean,
    onTurn: (Instant) -> Unit,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    var isFocused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .focusProperties { canFocus = isFocused || (to != null && rowHasFocus()) }
            .onFocusChanged { isFocused = it.isFocused }
            .tvFocusRing(highlighted, CardShape)
            .background(SashimiCard.copy(alpha = if (highlighted) 1f else 0.6f), CardShape)
            .tvClickable(interaction) { if (to != null) onTurn(to) }
            .semantics {
                role = Role.Button
                contentDescription = description
                if (state != null) stateDescription = state
                if (to == null) disabled()
            }.width(TurnWidth)
            .fillMaxHeight(),
        Alignment.Center,
    ) { Icon(icon, contentDescription = null, Modifier.size(20.dp).alpha(if (to == null) 0.25f else 0.9f), tint = Color.White) }
}

@Composable
private fun RowScope.ProgrammeCard(
    spoken: String,
    programme: Programme,
    airs: String,
    isOn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    Column(
        modifier
            .weight(1f)
            .fillMaxHeight()
            .tvFocusRing(highlighted, CardShape)
            .background(SashimiCard, CardShape)
            .background(if (isOn) SashimiAccent.copy(alpha = 0.34f) else Color.Transparent, CardShape)
            .border(0.5.dp, Color.White.copy(alpha = 0.09f), CardShape)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
            }.padding(horizontal = 9.dp),
        Arrangement.Center,
    ) {
        Row(Modifier.notSpoken(), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Line(programme.title, 13.sp, SashimiTextPrimary, FontWeight.SemiBold, Modifier.weight(1f, fill = false))
            if (programme.isNew) ChannelTag(stringResource(R.string.player_channel_tag_new), NewRed, 8.sp)
        }
        programme.detail?.let { Line(it.words(episodeLetters()), 10.5.sp, SashimiTextSecondary, modifier = Modifier.notSpoken()) }
        Line(
            airs,
            10.5.sp,
            if (isOn) SashimiLink else SashimiTextSecondary,
            if (isOn) FontWeight.SemiBold else FontWeight.Normal,
            Modifier.notSpoken(),
        )
    }
}

/** What a programme still to come is. */
@Composable
private fun ProgrammePanel(
    picked: PickedProgramme,
    use24Hour: Boolean,
    loadItem: suspend (String) -> BaseItemDto?,
    reminders: ReminderUi,
    onDismiss: () -> Unit,
) = TvSidePanel(onDismiss) {
    val (channel, programme) = picked
    val item by produceState<BaseItemDto?>(null, programme.itemId) { value = loadItem(programme.itemId) }
    val remind = remember { FocusRequester() }
    LaunchedEffect(Unit) { remind.requestFocusWhenPlaced() }
    val resources = LocalContext.current.resources
    val notYet = stringResource(R.string.player_guide_not_yet)
    Column(
        Modifier.weight(1f).padding(top = TvMargins.Vertical),
        Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(CardShape)
                .background(SashimiCard),
        ) {
            item?.let {
                AsyncImage(
                    LocalImageUrls.current.continueWatching(it, rememberImageWidth(308.dp)),
                    contentDescription = null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Line(
            channel.name.uppercase(),
            11.5.sp,
            SashimiLink,
            FontWeight.ExtraBold,
            Modifier.announced(
                channel.name,
                programme.title,
                programme.detail?.words(episodeLetters()),
                programme.timesSpoken(use24Hour, resources),
                notYet,
            ),
        )
        Text(
            programme.title,
            fontSize = 19.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        programme.detail?.let { Line(it.words(episodeLetters()), 12.5.sp, SashimiTextSecondary) }
        Line(programme.times(use24Hour, resources), 12.5.sp, SashimiTextSecondary)
        item?.overview?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                Modifier.weight(1f, fill = false),
                color = SashimiTextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(notYet, color = SashimiTextPrimary, fontSize = 12.sp)
    }
    val isSet = reminders.isSet(channel, programme)
    val state = stringResource(if (isSet) R.string.player_reminder_is_set else R.string.player_reminder_not_set)
    TvPanelLine(
        stringResource(if (isSet) R.string.player_reminder_cancel else R.string.player_reminder_set_action),
        if (isSet) Icons.Filled.NotificationsOff else Icons.Filled.Notifications,
        { reminders.onToggle(channel, programme) },
        Modifier
            .padding(top = TvMargins.Vertical, bottom = 6.dp)
            .focusRequester(remind)
            // It changes under the focus, which alone isn't read out.
            .semantics { stateDescription = state },
    )
    TvPanelLine(stringResource(R.string.common_close), Icons.Filled.Close, onDismiss, Modifier.padding(bottom = TvMargins.Vertical))
}

@Composable
private fun Line(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
) = Text(
    text,
    modifier,
    color = color,
    fontSize = size,
    lineHeight = size * 1.25f,
    fontWeight = weight,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)
