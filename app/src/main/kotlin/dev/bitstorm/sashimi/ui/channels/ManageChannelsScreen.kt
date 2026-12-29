package dev.bitstorm.sashimi.ui.channels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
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
import dev.bitstorm.sashimi.core.channels.ManagedDaypart
import dev.bitstorm.sashimi.core.channels.logoName
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.asString

/** The server's channels, for its administrators: all of them, one of them, or a new one. */
@Composable
fun ManageChannelsScreen(onClose: () -> Unit) {
    val vm: ChannelEditorViewModel = viewModel(factory = ChannelEditorViewModel.Factory(null))
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.open() }
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
    ManageChannels(state, vm.actions, use24Hour, onClose)
}

/** Which channels a title is on, to change that. */
@Composable
fun AddToChannelScreen(
    title: ChannelTitle,
    onClose: () -> Unit,
) {
    val vm: ChannelEditorViewModel = viewModel(factory = ChannelEditorViewModel.Factory(title))
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(vm) { vm.open() }
    AddToChannel(title, state, vm.actions, onClose)
}

@Composable
internal fun ManageChannels(
    state: ChannelEditorState,
    actions: ChannelEditorActions,
    use24Hour: Boolean,
    onClose: () -> Unit,
) {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var isNew by rememberSaveable { mutableStateOf(false) }
    // Gone once it is deleted, here or by somebody else.
    val open = openId?.let(state::channel)
    val back = {
        openId = null
        isNew = false
    }
    BackHandler(open != null || isNew, back)
    when {
        isNew -> NewChannel(state, actions, startsWith = null, onBack = back)
        open != null -> ChannelPage(open, state, actions, use24Hour, onBack = back)
        else ->
            EditorPage(stringResource(R.string.channels_manage), state, actions, onClose) {
                state.channels.forEach { channel ->
                    ChannelLine(channel, channel.summary().asString()) { openId = channel.id }
                }
                ActionLine(stringResource(R.string.channels_new), Icons.Filled.Add, enabled = !state.isWorking) { isNew = true }
                Note(stringResource(R.string.channels_rules_elsewhere))
            }
    }
}

/** A page about the channels, with why there is nothing on it, and why a change came to nothing. */
@Composable
private fun EditorPage(
    heading: String,
    state: ChannelEditorState,
    actions: ChannelEditorActions,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val resources = LocalContext.current.resources
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.failure) {
        state.failure?.let {
            snackbar.showSnackbar(it.whyNotChanged().resolve(resources))
            actions.onFailureSeen()
        }
    }
    Scaffold(
        topBar = { BackTopBar(heading, onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
            Alignment.TopCenter,
        ) {
            val trouble = state.cannotLoad
            when {
                state.channels.isEmpty() && state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                trouble != null -> CannotLoad(trouble.whyNotLoaded().asString(), actions.onRetry)
                else ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .wrapContentWidth()
                            .widthIn(max = 640.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 4.dp, bottom = 32.dp),
                        content = content,
                    )
            }
            if (state.isWorking) {
                val saving = stringResource(R.string.common_saving)
                LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = saving })
            }
        }
    }
}

@Composable
private fun ChannelLine(
    channel: ManagedChannel,
    note: String,
    onClick: () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .clip(LineShape)
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 64.dp)
        .padding(vertical = 10.dp),
    Arrangement.spacedBy(14.dp),
    Alignment.CenterVertically,
) {
    ChannelLogoMark(channel.logo, channel.name, 44.dp)
    Words(channel.name, note, Modifier.weight(1f))
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SashimiTextSecondary)
}

@Composable
private fun ActionLine(
    text: String,
    icon: ImageVector,
    enabled: Boolean,
    color: Color = SashimiTextPrimary,
    onClick: () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .clip(LineShape)
        .clickable(enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 64.dp)
        .padding(vertical = 10.dp),
    Arrangement.spacedBy(14.dp),
    Alignment.CenterVertically,
) {
    Box(Modifier.size(44.dp), Alignment.Center) { Icon(icon, contentDescription = null, tint = color) }
    Text(text, color = color, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
}

@Composable
private fun Words(
    name: String,
    note: String?,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    Text(name, color = SashimiTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    if (!note.isNullOrEmpty()) Text(note, color = SashimiTextSecondary, fontSize = 14.sp)
}

@Composable
private fun Note(text: String) =
    Text(text, Modifier.padding(top = 12.dp), color = SashimiTextSecondary, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
private fun Heading(text: String) =
    Text(
        text,
        Modifier.padding(top = 24.dp, bottom = 8.dp).semantics { heading() },
        color = SashimiTextPrimary,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
    )

@Composable
private fun ChannelPage(
    channel: ManagedChannel,
    state: ChannelEditorState,
    actions: ChannelEditorActions,
    use24Hour: Boolean,
    onBack: () -> Unit,
) {
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var question by remember { mutableStateOf<ChannelQuestion?>(null) }
    val isReady = !state.isWorking
    EditorPage(channel.name, state, actions, onBack) {
        Heading(stringResource(R.string.channels_name))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(LineShape)
                .clickable(isReady, onClickLabel = stringResource(R.string.lists_rename), role = Role.Button) { isRenaming = true }
                .heightIn(min = 48.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Text(channel.name, Modifier.weight(1f), color = SashimiTextPrimary, fontSize = 16.sp)
            Icon(Icons.Filled.Edit, contentDescription = null, tint = SashimiTextSecondary)
        }
        Logos(state.logos, channel.logo, channel.name, isReady) { actions.onLogo(channel.id, it) }
        Heading(stringResource(R.string.channels_added_here))
        channel.dayparts.forEach { part ->
            Daypart(channel, part, use24Hour, isReady) { index ->
                val title = part.added[index]
                val remove = { actions.onRemove(channel.id, title, part.index) }
                question = channel.questionAbout(title, part.index, remove)
                if (question == null) remove()
            }
        }
        Note(stringResource(R.string.channels_rules_elsewhere))
        ActionLine(
            stringResource(R.string.channels_delete),
            Icons.Filled.Delete,
            isReady,
            MaterialTheme.colorScheme.error,
        ) { question = ChannelQuestion.Delete(channel) }
    }
    if (isRenaming) {
        RenameDialog(channel.name, onDismiss = { isRenaming = false }) {
            isRenaming = false
            actions.onRename(channel.id, it)
        }
    }
    question?.let { asked ->
        Question(asked, onDismiss = { question = null }) {
            question = null
            when (asked) {
                is ChannelQuestion.Delete -> actions.onDelete(asked.channel.id)
                is ChannelQuestion.OffAir -> asked.onConfirm()
            }
        }
    }
}

@Composable
private fun Daypart(
    channel: ManagedChannel,
    part: ManagedDaypart,
    use24Hour: Boolean,
    isReady: Boolean,
    onRemove: (index: Int) -> Unit,
) {
    val resources = LocalContext.current.resources
    if (channel.isScheduled) {
        Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp).semantics(mergeDescendants = true) { heading() }) {
            Text(part.name, color = SashimiTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(part.schedule(use24Hour, resources), color = SashimiTextSecondary, fontSize = 14.sp)
        }
    }
    if (part.added.isEmpty()) Text(stringResource(R.string.channels_nothing_added), color = SashimiTextSecondary, fontSize = 14.sp)
    part.added.forEachIndexed { index, title ->
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Words(title.name, title.facts(resources), Modifier.weight(1f).semantics(mergeDescendants = true) {})
            IconButton({ onRemove(index) }, enabled = isReady) {
                Icon(Icons.Filled.Close, stringResource(R.string.channels_remove_title, title.name), tint = SashimiTextSecondary)
            }
        }
    }
    part.rule?.let { Note(stringResource(R.string.channels_also_airs, it)) }
}

/** None, or one of the server's. Not shown when there is nothing to choose from. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Logos(
    logos: List<String>,
    current: String?,
    /** For the letters that stand in for a logo. */
    channelName: String,
    isReady: Boolean,
    onPick: (String?) -> Unit,
) {
    if (logos.isEmpty()) return
    Heading(stringResource(R.string.channels_logo))
    // Wider with larger text, or it breaks words in two.
    val tile = 92.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.7f)
    FlowRow(
        Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        (listOf(null) + logos).forEach { logo ->
            val isCurrent = logo.orEmpty() == current.orEmpty()
            Column(
                Modifier
                    .width(tile)
                    .clip(LineShape)
                    .selectable(isCurrent, isReady, Role.RadioButton) { onPick(logo) }
                    .then(if (isCurrent) Modifier.border(2.dp, SashimiAccent, LineShape) else Modifier)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterHorizontally,
            ) {
                ChannelLogoMark(logo, channelName, 48.dp)
                Text(
                    logo?.let(::logoName) ?: stringResource(R.string.channels_no_logo),
                    color = if (isCurrent) SashimiTextPrimary else SashimiTextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun NewChannel(
    state: ChannelEditorState,
    actions: ChannelEditorActions,
    /** The title it is made for. */
    startsWith: String?,
    onBack: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var logo by rememberSaveable { mutableStateOf<String?>(null) }
    val isReady = name.isNotBlank() && !state.isWorking
    val create = { if (isReady) actions.onCreate(name, logo, onBack) }
    EditorPage(stringResource(R.string.channels_new), state, actions, onBack) {
        ChannelNameField(name, Modifier.fillMaxWidth().padding(top = 8.dp), create) { name = it }
        if (startsWith != null) {
            Heading(stringResource(R.string.channels_starts_with))
            Text(startsWith, color = SashimiTextPrimary, fontSize = 16.sp)
        }
        Logos(state.logos, logo, name, !state.isWorking) { logo = it }
        Note(stringResource(R.string.channels_rules_later))
        Button(create, Modifier.fillMaxWidth().padding(top = 20.dp), enabled = isReady) { Text(stringResource(R.string.lists_create)) }
    }
}

@Composable
private fun ChannelNameField(
    name: String,
    modifier: Modifier = Modifier,
    onDone: () -> Unit,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    name,
    { onChange(it.take(ManagedChannel.LONGEST_NAME)) },
    modifier,
    label = { Text(stringResource(R.string.channels_name)) },
    singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { onDone() }),
)

@Composable
private fun RenameDialog(
    current: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(current) }
    val save = { if (name.isNotBlank()) onSave(name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lists_rename)) },
        text = { ChannelNameField(name, onDone = save) { name = it } },
        confirmButton = { TextButton(save, enabled = name.isNotBlank()) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun Question(
    question: ChannelQuestion,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(question.title.asString()) },
    text = { Text(question.text.asString()) },
    confirmButton = {
        TextButton(onConfirm) { Text(stringResource(question.confirmRes), color = MaterialTheme.colorScheme.error) }
    },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.common_cancel)) } },
)

@Composable
internal fun AddToChannel(
    title: ChannelTitle,
    state: ChannelEditorState,
    actions: ChannelEditorActions,
    onClose: () -> Unit,
) {
    // A scheduled channel, to pick the part of its day.
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var isNew by rememberSaveable { mutableStateOf(false) }
    var question by remember { mutableStateOf<ChannelQuestion?>(null) }
    val open = state.choices.firstOrNull { it.channel.id == openId }
    val back = {
        openId = null
        isNew = false
    }
    val toggle = { choice: ChannelChoice ->
        question = state.questionAbout(choice, title) { actions.onToggle(choice) }
        if (question == null) actions.onToggle(choice)
    }
    BackHandler(open != null || isNew, back)
    when {
        isNew -> NewChannel(state, actions, title.name, back)
        open != null ->
            EditorPage(open.channel.name, state, actions, back) {
                Text(
                    stringResource(R.string.channels_which_daypart, title.name),
                    Modifier.padding(bottom = 8.dp),
                    color = SashimiTextSecondary,
                    fontSize = 15.sp,
                )
                open.choices.forEach { ChoiceLine(it, !state.isWorking) { toggle(it) } }
            }
        else ->
            EditorPage(stringResource(R.string.channels_add_title), state, actions, onClose) {
                Text(
                    title.name,
                    Modifier.padding(bottom = 8.dp),
                    color = SashimiTextSecondary,
                    fontSize = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                state.choices.forEach { row ->
                    val single = row.single
                    if (single != null) {
                        ChoiceLine(single, !state.isWorking, row.channel) { toggle(single) }
                    } else {
                        ChannelLine(row.channel, row.note()?.asString().orEmpty()) { openId = row.channel.id }
                    }
                }
                ActionLine(stringResource(R.string.channels_new_ellipsis), Icons.Filled.Add, !state.isWorking) { isNew = true }
            }
    }
    question?.let {
        Question(it, onDismiss = { question = null }) {
            question = null
            (it as? ChannelQuestion.OffAir)?.onConfirm?.invoke()
        }
    }
}

/** A channel, or a part of its day, with a tick for whether the title is on it. */
@Composable
private fun ChoiceLine(
    choice: ChannelChoice,
    isReady: Boolean,
    channel: ManagedChannel? = null,
    onToggle: () -> Unit,
) = Row(
    Modifier
        .fillMaxWidth()
        .clip(LineShape)
        .toggleable(choice.isChecked, choice.canChange && isReady, Role.Checkbox) { onToggle() }
        .heightIn(min = 64.dp)
        .padding(vertical = 10.dp),
    Arrangement.spacedBy(14.dp),
    Alignment.CenterVertically,
) {
    if (channel != null) ChannelLogoMark(channel.logo, channel.name, 44.dp)
    Words(choice.name, choice.via()?.asString(), Modifier.weight(1f))
    Checkbox(choice.isChecked, onCheckedChange = null, enabled = choice.canChange && isReady, modifier = Modifier.padding(end = 12.dp))
}

private val LineShape = RoundedCornerShape(12.dp)
