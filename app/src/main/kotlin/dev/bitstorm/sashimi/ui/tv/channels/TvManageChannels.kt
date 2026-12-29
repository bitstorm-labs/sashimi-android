package dev.bitstorm.sashimi.ui.tv.channels

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelChoice
import dev.bitstorm.sashimi.core.channels.ChannelEditorState
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.channels.ManagedChannel
import dev.bitstorm.sashimi.core.channels.ManagedTitle
import dev.bitstorm.sashimi.core.channels.logoName
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.ChannelEditorActions
import dev.bitstorm.sashimi.ui.channels.ChannelEditorViewModel
import dev.bitstorm.sashimi.ui.channels.ChannelLogoMark
import dev.bitstorm.sashimi.ui.channels.ChannelQuestion
import dev.bitstorm.sashimi.ui.channels.facts
import dev.bitstorm.sashimi.ui.channels.note
import dev.bitstorm.sashimi.ui.channels.questionAbout
import dev.bitstorm.sashimi.ui.channels.schedule
import dev.bitstorm.sashimi.ui.channels.summary
import dev.bitstorm.sashimi.ui.channels.via
import dev.bitstorm.sashimi.ui.channels.whyNotChanged
import dev.bitstorm.sashimi.ui.channels.whyNotLoaded
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.TvTryAgain
import dev.bitstorm.sashimi.ui.tv.focus.DestructiveColor
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.tv.lists.TvListNamePanel
import dev.bitstorm.sashimi.ui.util.asString

/**
 * The server's channels, for its administrators; with [title], which of them it is on. In a side panel, a
 * page of it at a time. [onDone] closes it; the caller moves focus back.
 */
@Composable
internal fun TvChannelsPanel(
    title: ChannelTitle? = null,
    onDone: () -> Unit,
) {
    val vm: ChannelEditorViewModel =
        viewModel(key = "channels-${title?.id.orEmpty()}", factory = ChannelEditorViewModel.Factory(title))
    val state by vm.state.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.open() }
    TvChannels(title, state, vm.actions, use24Hour, onDone)
}

/** A page of the panel. */
private sealed interface Place {
    data object Channels : Place

    data class Channel(
        val id: String,
    ) : Place

    data class Name(
        val id: String,
    ) : Place

    data class Logo(
        val id: String,
    ) : Place

    /** A scheduled channel, to pick the part of its day for the title. */
    data class Dayparts(
        val id: String,
    ) : Place

    data object New : Place

    data object NewName : Place

    data object NewLogo : Place
}

/** Where the viewer was on a page, to come back to; the row can be gone by then. */
private class Spot(
    val key: String,
    val index: Int,
)

@Composable
internal fun TvChannels(
    title: ChannelTitle?,
    state: ChannelEditorState,
    actions: ChannelEditorActions,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
) {
    val way = remember { mutableStateListOf<Place>(Place.Channels) }
    val spots = remember { mutableMapOf<Place, Spot>() }
    var question by remember { mutableStateOf<ChannelQuestion?>(null) }
    var newName by remember { mutableStateOf("") }
    var newLogo by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val resources = context.resources
    LaunchedEffect(state.failure) {
        state.failure?.let {
            TvToast.show(context, it.whyNotChanged().resolve(resources), isFailure = true)
            actions.onFailureSeen()
        }
    }

    fun back() {
        if (way.size > 1) way.removeAt(way.lastIndex) else onDismiss()
    }

    fun ask(
        asked: ChannelQuestion?,
        act: () -> Unit,
    ) {
        question = asked
        if (asked == null) act()
    }

    fun startNew() {
        newName = ""
        newLogo = null
        way += Place.New
        way += Place.NewName
    }

    // A channel that is deleted, here or by somebody else, takes its pages with it.
    val place = way.last { it.channelId == null || state.channel(it.channelId.orEmpty()) != null }
    LaunchedEffect(place) { while (way.last() != place) way.removeAt(way.lastIndex) }
    val channel = place.channelId?.let(state::channel)

    val page: @Composable (String, String?, List<Line>) -> Unit = { heading, note, lines ->
        key(place) {
            Lines(
                heading,
                note,
                lines,
                state,
                spots[place],
                isCovered = question != null,
                onSpot = { spots[place] = it },
                onRetry = actions.onRetry,
                onBack = ::back,
            )
        }
    }
    when (place) {
        Place.Channels -> {
            val addLabel = stringResource(if (title == null) R.string.channels_new else R.string.channels_new_ellipsis)
            val newLine = Line(NEW, addLabel, icon = Icons.Filled.Add, onClick = ::startNew)
            if (title == null) {
                val lines =
                    state.channels.map {
                        Line(it.id, it.name, it.summary().asString(), channel = it) { way += Place.Channel(it.id) }
                    }
                page(stringResource(R.string.channels_manage), stringResource(R.string.channels_rules_elsewhere), lines + newLine)
            } else {
                val lines =
                    state.choices.map { row ->
                        val single = row.single
                        if (single == null) {
                            Line(row.channel.id, row.channel.name, row.note()?.asString(), channel = row.channel) {
                                way += Place.Dayparts(row.channel.id)
                            }
                        } else {
                            choiceLine(single, row.channel) {
                                ask(state.questionAbout(single, title) { actions.onToggle(single) }) { actions.onToggle(single) }
                            }
                        }
                    }
                page(stringResource(R.string.channels_add_title), title.name, lines + newLine)
            }
        }

        is Place.Channel ->
            if (channel != null) {
                page(
                    channel.name,
                    null,
                    channelLines(
                        channel,
                        use24Hour,
                        hasLogos = state.logos.isNotEmpty(),
                        onName = { way += Place.Name(channel.id) },
                        onLogo = { way += Place.Logo(channel.id) },
                        onRemove = { added, part ->
                            val remove = { actions.onRemove(channel.id, added, part) }
                            ask(channel.questionAbout(added, part, remove), remove)
                        },
                        onDelete = { question = ChannelQuestion.Delete(channel) },
                    ),
                )
            }

        is Place.Dayparts -> {
            val row = state.choices.firstOrNull { it.channel.isSameAs(place.id) }
            if (row != null && title != null) {
                val lines =
                    row.choices.map { choice ->
                        choiceLine(choice, null) {
                            ask(state.questionAbout(choice, title) { actions.onToggle(choice) }) { actions.onToggle(choice) }
                        }
                    }
                page(row.channel.name, stringResource(R.string.channels_which_daypart, title.name), lines)
            }
        }

        is Place.Logo ->
            if (channel != null) {
                page(
                    stringResource(R.string.channels_logo),
                    channel.name,
                    logoLines(state.logos, channel.logo, channel.name) {
                        actions.onLogo(channel.id, it)
                        back()
                    },
                )
            }

        Place.NewLogo ->
            page(
                stringResource(R.string.channels_logo),
                newName,
                logoLines(state.logos, newLogo, newName) {
                    newLogo = it
                    back()
                },
            )

        is Place.Name ->
            if (channel != null) {
                NamePanel(stringResource(R.string.lists_rename), channel.name, ::back) {
                    actions.onRename(channel.id, it)
                    back()
                }
            }

        Place.NewName ->
            NamePanel(
                stringResource(R.string.channels_new),
                newName,
                onDismiss = {
                    back()
                    // Without a name there is nothing to do on the page behind it.
                    if (newName.isEmpty()) back()
                },
            ) {
                newName = it
                spots[Place.New] = Spot(CREATE, 0)
                back()
            }

        Place.New -> {
            val create = {
                actions.onCreate(newName, newLogo) {
                    while (way.size > 1) way.removeAt(way.lastIndex)
                }
            }
            page(
                stringResource(R.string.channels_new),
                stringResource(R.string.channels_rules_later),
                listOfNotNull(
                    Line(NAME, stringResource(R.string.channels_name), newName, icon = Icons.Filled.Edit) { way += Place.NewName },
                    logoLine(newLogo) { way += Place.NewLogo }.takeIf { state.logos.isNotEmpty() },
                    title?.let {
                        Line(STARTS_WITH, stringResource(R.string.channels_starts_with), it.name, use = Use.Read)
                    },
                    Line(CREATE, stringResource(R.string.lists_create), icon = Icons.Filled.Add, onClick = create),
                ),
            )
        }
    }
    question?.let {
        TvDialog(
            it.title.asString(),
            it.text.asString(),
            stringResource(R.string.common_cancel),
            onDismiss = { question = null },
            confirmLabel = stringResource(it.confirmRes),
        ) {
            question = null
            when (it) {
                is ChannelQuestion.Delete -> actions.onDelete(it.channel.id)
                is ChannelQuestion.OffAir -> it.onConfirm()
            }
        }
    }
}

private val Place.channelId: String?
    get() =
        when (this) {
            is Place.Channel -> id
            is Place.Name -> id
            is Place.Logo -> id
            is Place.Dayparts -> id
            Place.Channels, Place.New, Place.NewName, Place.NewLogo -> null
        }

@Composable
private fun NamePanel(
    title: String,
    current: String,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) = TvListNamePanel(
    title,
    stringResource(R.string.common_save),
    onDismiss,
    { name, _ -> onDone(name) },
    current,
    asksWhoSees = false,
    label = stringResource(R.string.channels_name),
    longest = ManagedChannel.LONGEST_NAME,
)

private const val NEW = "new"
private const val NAME = "name"
private const val LOGO = "logo"
private const val STARTS_WITH = "starts_with"
private const val CREATE = "create"
private const val DELETE = "delete"

/** What OK does on a line, for TalkBack and for how it ends. */
private sealed interface Use {
    data object Open : Use

    /** Only to read, but it takes focus: a page must scroll to it. */
    data object Read : Use

    data object Remove : Use

    data object Destroy : Use

    /** One of several. */
    data class Pick(
        val isCurrent: Boolean,
    ) : Use

    data class Tick(
        val isOn: Boolean,
        val canChange: Boolean,
    ) : Use
}

private class Line(
    val key: String,
    val label: String,
    val note: String? = null,
    val icon: ImageVector? = null,
    /** Shows its logo. */
    val channel: ManagedChannel? = null,
    /** Shows this logo, or the letters in its place. */
    val logo: String? = null,
    /** Shows this logo instead of [icon]. */
    val shownLogo: String? = null,
    val use: Use = Use.Open,
    /** Read out instead of the words. */
    val spoken: String? = null,
    /** Above it, for what begins here. */
    val heading: String? = null,
    val headingNote: String? = null,
    val onClick: () -> Unit = {},
)

@Composable
private fun choiceLine(
    choice: ChannelChoice,
    channel: ManagedChannel?,
    onToggle: () -> Unit,
) = Line(
    "${choice.channelId}/${choice.daypart}",
    choice.name,
    choice.via()?.asString(),
    channel = channel,
    use = Use.Tick(choice.isChecked, choice.canChange),
    onClick = { if (choice.canChange) onToggle() },
)

@Composable
private fun logoLine(
    current: String?,
    onClick: () -> Unit,
) = Line(
    LOGO,
    stringResource(R.string.channels_logo),
    current?.ifEmpty { null }?.let(::logoName) ?: stringResource(R.string.channels_no_logo),
    icon = Icons.Filled.Image,
    shownLogo = current?.ifEmpty { null },
    onClick = onClick,
)

@Composable
private fun logoLines(
    logos: List<String>,
    current: String?,
    channelName: String,
    onPick: (String?) -> Unit,
): List<Line> =
    (listOf(null) + logos).map { logo ->
        Line(
            logo.orEmpty(),
            logo?.let(::logoName) ?: stringResource(R.string.channels_no_logo),
            // Without a logo it is known by its name.
            note = channelName.takeIf { logo == null },
            logo = logo.orEmpty(),
            use = Use.Pick(logo.orEmpty() == current.orEmpty()),
        ) { onPick(logo) }
    }

@Composable
private fun channelLines(
    channel: ManagedChannel,
    use24Hour: Boolean,
    hasLogos: Boolean,
    onName: () -> Unit,
    onLogo: () -> Unit,
    onRemove: (ManagedTitle, daypart: Int) -> Unit,
    onDelete: () -> Unit,
): List<Line> {
    val resources = LocalContext.current.resources
    return buildList {
        add(Line(NAME, stringResource(R.string.channels_name), channel.name, icon = Icons.Filled.Edit, onClick = onName))
        if (hasLogos) add(logoLine(channel.logo, onLogo))
        channel.dayparts.forEach { part ->
            // What it is about above the lines: nothing below the last one would scroll into sight.
            val heading = if (channel.isScheduled) part.name else stringResource(R.string.channels_added_here)
            val note =
                listOfNotNull(
                    part.schedule(use24Hour, resources).takeIf { channel.isScheduled },
                    part.rule?.let { stringResource(R.string.channels_also_airs, it) },
                ).joinToString("\n").ifEmpty { null }
            if (part.added.isEmpty()) {
                add(
                    Line(
                        "part/${part.index}",
                        stringResource(R.string.channels_nothing_added),
                        use = Use.Read,
                        heading = heading,
                        headingNote = note,
                    ),
                )
            }
            part.added.forEachIndexed { index, title ->
                add(
                    Line(
                        "part/${part.index}/${title.id}",
                        title.name,
                        title.facts(resources),
                        use = Use.Remove,
                        spoken = stringResource(R.string.channels_remove_title, title.name),
                        heading = heading.takeIf { index == 0 },
                        headingNote = note.takeIf { index == 0 },
                    ) { onRemove(title, part.index) },
                )
            }
        }
        add(Line(DELETE, stringResource(R.string.channels_delete), icon = Icons.Filled.Delete, use = Use.Destroy, onClick = onDelete))
    }
}

/** A page of the panel. Focus starts where the viewer was, or on what is chosen, and stays near a line that goes. */
@Composable
private fun Lines(
    title: String,
    note: String?,
    lines: List<Line>,
    state: ChannelEditorState,
    spot: Spot?,
    /** A question has been put over it. */
    isCovered: Boolean,
    onSpot: (Spot) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) = TvSidePanel(onBack) {
    val trouble = state.cannotLoad
    val isWaiting = trouble != null || (state.isLoading && state.channels.isEmpty())
    val shown = if (isWaiting) emptyList() else lines
    val target = remember { FocusRequester() }
    val waiting = remember { FocusRequester() }
    val keys = shown.map { it.key }
    val last = remember { mutableStateOf(spot) }
    // Settled before the line in use, or the question, goes: Android then puts the focus on the first line.
    val targetIndex =
        remember(keys, isCovered) {
            val was = last.value
            keys.indexOf(was?.key).takeIf { it >= 0 }
                ?: was?.index?.coerceAtMost(keys.lastIndex)
                ?: shown.indexOfFirst { (it.use as? Use.Pick)?.isCurrent == true }.coerceAtLeast(0)
        }
    LaunchedEffect(keys, isCovered, trouble == null) {
        when {
            isCovered -> Unit
            keys.isEmpty() -> waiting.requestFocusWhenPlaced()
            else -> target.requestFocusWhenPlaced()
        }
    }
    Row(Modifier.padding(top = 27.dp, bottom = 5.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
        Text(
            title,
            Modifier.weight(1f).announced(),
            fontSize = 19.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.isWorking) {
            Text(stringResource(R.string.common_saving), Modifier.announced(), color = SashimiTextSecondary, fontSize = 13.sp)
        }
    }
    if (note != null) {
        Text(
            note,
            Modifier.padding(bottom = 5.dp),
            color = SashimiTextSecondary,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(top = 5.dp, bottom = TvMargins.Vertical).focusGroup(),
        Arrangement.spacedBy(6.dp),
    ) {
        shown.forEachIndexed { index, line ->
            key(line.key) {
                LineRow(
                    line,
                    (if (index == targetIndex) Modifier.focusRequester(target) else Modifier).onFocusChanged {
                        if (it.isFocused) last.value = Spot(line.key, index).also(onSpot)
                    },
                )
            }
        }
        if (trouble != null) {
            Text(trouble.whyNotLoaded().asString(), Modifier.announced(), color = SashimiTextSecondary, fontSize = 14.sp)
            Row(Modifier.padding(top = 13.dp), Arrangement.spacedBy(14.dp)) {
                TvTryAgain(state.isLoading, onRetry, Modifier.focusRequester(waiting), TvButtonStyle.Submit)
                TvButton(stringResource(R.string.common_cancel), onBack, style = TvButtonStyle.Submit)
            }
        } else if (isWaiting) {
            Box(Modifier.fillMaxWidth().height(80.dp), Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), color = SashimiAccent)
            }
            TvButton(stringResource(R.string.common_cancel), onBack, Modifier.focusRequester(waiting), style = TvButtonStyle.Submit)
        }
    }
}

@Composable
private fun LineRow(
    line: Line,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val use = line.use
    val isOff = use == Use.Read || (use as? Use.Tick)?.canChange == false
    val color =
        when {
            use == Use.Destroy -> DestructiveColor
            isOff -> SashimiTextTertiary
            else -> SashimiTextPrimary
        }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (line.heading != null) {
            Column(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) { heading() }) {
                Text(line.heading, color = SashimiTextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                line.headingNote?.let { Text(it, color = SashimiTextSecondary, fontSize = 12.sp, lineHeight = 15.sp) }
            }
        }
        Row(
            modifier
                .padding(top = if (use == Use.Destroy) 16.dp else 0.dp)
                .tvRowHighlight(interaction.isHighlighted())
                .tvClickable(interaction, onClick = line.onClick)
                .semantics(mergeDescendants = true) {
                    line.spoken?.let { contentDescription = listOfNotNull(it, line.note?.ifEmpty { null }).joinToString(", ") }
                    when (use) {
                        Use.Read -> Unit
                        is Use.Tick -> {
                            role = Role.Checkbox
                            toggleableState = ToggleableState(use.isOn)
                            if (!use.canChange) disabled()
                        }
                        is Use.Pick -> {
                            role = Role.RadioButton
                            selected = use.isCurrent
                        }
                        else -> role = Role.Button
                    }
                }.fillMaxWidth()
                .heightIn(min = 40.dp)
                .padding(PaddingValues(horizontal = 13.dp, vertical = 6.dp)),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            when {
                line.channel != null -> ChannelLogoMark(line.channel.logo, line.channel.name, 26.dp)
                line.logo != null -> ChannelLogoMark(line.logo, line.note.orEmpty(), 26.dp)
                line.shownLogo != null -> ChannelLogoMark(line.shownLogo, "", 26.dp)
                line.icon != null ->
                    Box(
                        Modifier.size(26.dp),
                        Alignment.Center,
                    ) { Icon(line.icon, contentDescription = null, Modifier.size(17.dp), tint = color) }
            }
            Column(Modifier.weight(1f)) {
                val words = if (line.spoken == null) Modifier else Modifier.notSpoken()
                Text(
                    line.label,
                    words,
                    color = color,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // A logo's note is only for the letters in its place.
                if (!line.note.isNullOrEmpty() && line.logo == null) {
                    Text(line.note, words, color = SashimiTextSecondary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2)
                }
            }
            val isOn = (use as? Use.Tick)?.isOn == true || (use as? Use.Pick)?.isCurrent == true
            when {
                use == Use.Remove -> Icon(Icons.Filled.Close, contentDescription = null, Modifier.size(16.dp), tint = SashimiTextSecondary)
                isOn ->
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        Modifier.size(18.dp),
                        tint = if (isOff) SashimiTextTertiary else Color.White,
                    )
            }
        }
    }
}
