package dev.bitstorm.sashimi.ui.channels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.downloads.rememberNotificationPermissionGate
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import java.time.Instant

/** The channels' week on a phone or tablet. */
@Composable
fun GuideScreen(
    onWatch: (channelId: String) -> Unit,
    modifier: Modifier = Modifier,
    /** Null where the side menu leads here. */
    onBack: (() -> Unit)? = null,
    onManage: () -> Unit = {},
) {
    val vm = rememberGuide()
    val mayManage by ServiceLocator.channelManagement.isOffered.collectAsStateWithLifecycle()
    val state by vm.guide.state.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    val tick = rememberNow(CARD_CLOCK_MS)
    Guide(
        state = state,
        time = remember(tick, state) { vm.guide.time() },
        use24Hour = use24Hour,
        jump = vm.jump,
        jumps = vm.jumps,
        onJump = vm::jumpTo,
        onWatch = onWatch,
        onRetry = vm::load,
        loadItem = vm::item,
        reminders = rememberReminderUi(ServiceLocator.reminders, before = rememberNotificationPermissionGate()),
        onBack = onBack,
        modifier = modifier,
        onManage = onManage.takeIf { mayManage },
    )
}

/** Each channel under its name with a row of programmes, which starts at what is on or at the evening chosen above. */
@Composable
internal fun Guide(
    state: GuideState,
    time: Instant,
    use24Hour: Boolean,
    jump: GuideJump?,
    /** A row stays where the viewer scrolls it until this changes. */
    jumps: Int,
    onJump: (GuideJump) -> Unit,
    onWatch: (channelId: String) -> Unit,
    onRetry: () -> Unit,
    loadItem: suspend (itemId: String) -> BaseItemDto?,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    reminders: ReminderUi = ReminderUi(),
    /** Null for who can't change the channels. */
    onManage: (() -> Unit)? = null,
) {
    var showsReminders by remember { mutableStateOf(false) }
    val buttons = @Composable {
        if (reminders.all.isNotEmpty()) {
            TextButton({ showsReminders = true }) {
                Text(stringResource(R.string.player_reminders_count, reminders.all.size), color = SashimiLink)
            }
        }
        if (onManage != null) {
            IconButton(onManage) { Icon(Icons.Filled.Edit, stringResource(R.string.channels_manage), tint = SashimiTextPrimary) }
        }
    }
    var picked by remember { mutableStateOf<PickedProgramme?>(null) }
    val guideWord = stringResource(R.string.player_guide)
    Column(modifier.fillMaxSize()) {
        if (onBack != null) {
            BackTopBar(title = guideWord, onBack = onBack, actions = { buttons() })
        } else {
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(guideWord, color = SashimiTextPrimary, style = MaterialTheme.typography.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically) { buttons() }
            }
        }
        if (state.rows.isEmpty()) {
            val failure = state.failure
            when {
                state.isLoading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                failure != null -> CannotLoad(failure.after(R.string.channels_guide_load_failed).asString(), onRetry)
                else ->
                    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.player_guide_no_channels), color = SashimiTextSecondary)
                        if (onManage != null) TextButton(onManage) { Text(stringResource(R.string.channels_manage), color = SashimiLink) }
                    }
            }
            return@Column
        }
        val places = GuideJump.all(time)
        val selected = places.firstOrNull { jump != null && it.isSameAs(jump) } ?: places.first()
        val resources = LocalContext.current.resources
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(places, key = { if (it.kind == GuideJump.Kind.NOW) it.kind.name else it.target.toEpochMilli() }) { place ->
                FilterChip(selected = place == selected, onClick = { onJump(place) }, label = { Text(place.label(resources)) })
            }
        }
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            itemsIndexed(state.rows, key = { _, row -> row.id }) { index, row ->
                ChannelWeek(row, index, time, use24Hour, jump, jumps) { programme ->
                    if (programme.isOnAt(time)) onWatch(row.id) else picked = PickedProgramme(row.channel, programme)
                }
            }
        }
    }
    picked?.let { ProgrammeSheet(it, use24Hour, loadItem, reminders) { picked = null } }
    if (showsReminders) RemindersSheet(reminders, use24Hour) { showsReminders = false }
}

@Composable
private fun ChannelWeek(
    row: ChannelGuide,
    index: Int,
    time: Instant,
    use24Hour: Boolean,
    jump: GuideJump?,
    jumps: Int,
    onOpen: (Programme) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(34.dp).background(railColor(index), CircleShape))
        ChannelLogo(row.channel, 30.dp)
        Column {
            Text(
                row.name.uppercase(),
                color = SashimiTextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.description?.takeIf { it.isNotBlank() }?.let { Quiet(it) }
        }
    }
    val page = GuidePage(row.programmes, jump?.target, time, size = 1)
    if (page.ahead.isEmpty()) {
        Text(
            stringResource(R.string.player_guide_nothing_planned),
            Modifier.padding(horizontal = 16.dp),
            color = SashimiTextSecondary,
            fontSize = 14.sp,
        )
        return@Column
    }
    // A row that was out of sight during a jump goes there too, and doesn't come back where it was left.
    val place = key(jumps) { rememberLazyListState(page.firstIndex) }
    LazyRow(state = place, horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        items(page.ahead, key = { it.start.toEpochMilli() }) { programme ->
            val isOn = programme.isOnAt(time)
            val resources = LocalContext.current.resources
            val spoken = programme.spoken(row.channel, time, use24Hour, resources)
            val action = stringResource(if (isOn) R.string.player_guide_watch else R.string.player_guide_details)
            Column(
                Modifier
                    .width(230.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SashimiCard)
                    .background(if (isOn) SashimiAccent.copy(alpha = 0.34f) else Color.Transparent)
                    .clickable(onClickLabel = action) { onOpen(programme) }
                    .semantics(mergeDescendants = true) { contentDescription = spoken }
                    .padding(horizontal = 12.dp),
                Arrangement.Center,
            ) {
                Column(Modifier.clearAndSetSemantics {}) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            programme.title,
                            Modifier.weight(1f, fill = false),
                            color = SashimiTextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (programme.isNew) ChannelTag(stringResource(R.string.player_channel_tag_new), NewRed, 9.sp)
                    }
                    programme.detail?.let { Quiet(it.words(episodeLetters())) }
                    Quiet(programme.airs(time, use24Hour, resources), if (isOn) SashimiLink else SashimiTextSecondary)
                }
            }
        }
    }
}

@Composable
private fun Quiet(
    text: String,
    color: Color = SashimiTextSecondary,
) = Text(text, color = color, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProgrammeSheet(
    picked: PickedProgramme,
    use24Hour: Boolean,
    loadItem: suspend (String) -> BaseItemDto?,
    reminders: ReminderUi,
    onDismiss: () -> Unit,
) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    // Half of it would leave out what can be done.
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = SashimiCard,
) {
    val (channel, programme) = picked
    val item by produceState<BaseItemDto?>(null, programme.itemId) { value = loadItem(programme.itemId) }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f)),
        ) {
            item?.let {
                AsyncImage(
                    LocalImageUrls.current.continueWatching(it, rememberImageWidth(420.dp)),
                    contentDescription = null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Text(channel.name.uppercase(), color = SashimiLink, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        Text(programme.title, color = SashimiTextPrimary, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        programme.detail?.let { Quiet(it.words(episodeLetters())) }
        Quiet(programme.times(use24Hour, LocalContext.current.resources))
        item?.overview?.takeIf { it.isNotBlank() }?.let { Text(it, color = SashimiTextSecondary, fontSize = 14.sp) }
        Text(stringResource(R.string.player_guide_not_yet), color = SashimiTextPrimary, fontSize = 14.sp)
        val isSet = reminders.isSet(channel, programme)
        FilledTonalButton({ reminders.onToggle(channel, programme) }, Modifier.fillMaxWidth()) {
            Icon(if (isSet) Icons.Filled.NotificationsOff else Icons.Filled.Notifications, contentDescription = null, Modifier.size(18.dp))
            Text(
                stringResource(if (isSet) R.string.player_reminder_cancel else R.string.player_reminder_set_action),
                Modifier.padding(start = 8.dp),
            )
        }
    }
}
