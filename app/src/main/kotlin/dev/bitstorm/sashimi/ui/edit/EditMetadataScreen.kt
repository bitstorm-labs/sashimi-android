package dev.bitstorm.sashimi.ui.edit

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.edit.EditedPerson
import dev.bitstorm.sashimi.core.edit.ItemEdit
import dev.bitstorm.sashimi.core.edit.LockableField
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.asString

@Composable
fun EditMetadataScreen(
    itemId: String,
    onClose: () -> Unit,
    vm: EditMetadataViewModel = viewModel(factory = EditMetadataViewModel.Factory(itemId)),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    LaunchedEffect(state.isSaved) {
        if (state.isSaved) {
            Toast.makeText(context, "Changes saved.", Toast.LENGTH_SHORT).show()
            onClose()
        }
    }
    LaunchedEffect(state.isOver) { if (state.isOver) onClose() }
    EditMetadataPage(state, vm::change, vm::save, vm::load, vm::clearNotice, onClose)
}

@Composable
internal fun EditMetadataPage(
    state: EditMetadataState,
    onChange: ((ItemEdit) -> ItemEdit) -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit,
    onNoticeShown: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it.resolve(context.resources))
            onNoticeShown()
        }
    }
    var asksToDiscard by rememberSaveable { mutableStateOf(false) }
    // A word that is typed, but not added yet.
    var isTyping by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val leave: () -> Unit = {
        when {
            // It would leave open whether the changes have arrived.
            state.isSaving -> Unit
            state.isChanged || isTyping -> asksToDiscard = true
            else -> onClose()
        }
    }
    BackHandler(enabled = state.isChanged || isTyping || state.isSaving, onBack = leave)
    if (asksToDiscard) {
        AlertDialog(
            onDismissRequest = { asksToDiscard = false },
            title = { Text("Discard your changes?") },
            confirmButton = {
                TextButton({
                    asksToDiscard = false
                    onClose()
                }) { Text("Discard", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ asksToDiscard = false }) { Text("Keep Editing") } },
        )
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BackTopBar("Edit Metadata", onBack = leave) {
                if (state.edit != null) {
                    TextButton(
                        {
                            // Adds that word.
                            focus.clearFocus()
                            onSave()
                        },
                        enabled = state.canSave || (isTyping && !state.isSaving && state.edit.isValid(state.before)),
                    ) { Text(if (state.isSaving) "Saving…" else "Save") }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
            Alignment.TopCenter,
        ) {
            val edit = state.edit
            when {
                state.failure != null -> CannotLoad(state.failure.after(R.string.edit_metadata_load_failed).asString(), onRetry)
                edit == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> Fields(edit, state.before, if (state.isSaving) ({}) else onChange) { isTyping = it }
            }
        }
    }
}

@Composable
private fun Fields(
    edit: ItemEdit,
    before: ItemEdit?,
    onChange: ((ItemEdit) -> ItemEdit) -> Unit,
    onTyping: (Boolean) -> Unit,
) = Column(
    Modifier
        .widthIn(max = 640.dp)
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 8.dp),
    Arrangement.spacedBy(12.dp),
) {
    val lock: (LockableField) -> FieldLock = { FieldLock(edit.isLocked(it)) { onChange { e -> e.toggleLock(it) } } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Lock this title", color = SashimiTextPrimary)
            Text(
                "A refresh leaves it alone. A lock next to a field keeps only that one.",
                color = SashimiTextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(edit.isLocked, { on -> onChange { it.copy(isLocked = on) } })
    }
    Field("Title", edit.name, lock(LockableField.NAME), error = "It needs a title.".takeIf { edit.isNameMissing }) { v ->
        onChange { it.copy(name = v) }
    }
    Field("Sort title", edit.sortName, hint = "Empty: made from the title") { v -> onChange { it.copy(sortName = v) } }
    Field("Original title", edit.originalTitle) { v -> onChange { it.copy(originalTitle = v) } }
    Field("Tagline", edit.tagline) { v -> onChange { it.copy(tagline = v) } }
    Field("Overview", edit.overview, lock(LockableField.OVERVIEW), lines = 4) { v -> onChange { it.copy(overview = v) } }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(
            "Year",
            edit.year,
            Modifier.weight(1f),
            error = "Four digits".takeIf { edit.isYearWrong(before) },
            keyboard = KeyboardType.Number,
        ) { v ->
            onChange { it.copy(year = v) }
        }
        Field(
            "Premiere date",
            edit.premiereDate,
            Modifier.weight(1.4f),
            hint = "2014-05-01",
            error = "Like 2014-05-01".takeIf { edit.isDateWrong(before) },
        ) { v -> onChange { it.copy(premiereDate = v) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Field(
            "Rating",
            edit.communityRating,
            Modifier.weight(1f),
            error = "From 0 to 10".takeIf { edit.isRatingWrong(before) },
            keyboard = KeyboardType.Decimal,
        ) { v -> onChange { it.copy(communityRating = v) } }
        Field(
            "Parental rating",
            edit.officialRating,
            lock(LockableField.OFFICIAL_RATING),
            Modifier.weight(1.4f),
            capitals = KeyboardCapitalization.Characters,
        ) { v -> onChange { it.copy(officialRating = v) } }
    }
    Words("Genres", "genre", edit.genres, lock(LockableField.GENRES), onTyping) { v -> onChange { it.copy(genres = v) } }
    Words("Tags", "tag", edit.tags, lock(LockableField.TAGS), onTyping) { v -> onChange { it.copy(tags = v) } }
    Words("Studios", "studio", edit.studios, lock(LockableField.STUDIOS), onTyping) { v -> onChange { it.copy(studios = v) } }
    People(edit.people, lock(LockableField.CAST)) { v -> onChange { it.copy(people = v) } }
    Heading("Provider ids")
    (PROVIDERS + edit.providerIds.keys).distinct().forEach { provider ->
        Field(provider, edit.providerIds[provider].orEmpty(), capitals = KeyboardCapitalization.None) { v ->
            onChange {
                it.copy(
                    providerIds =
                        if (v.isEmpty() &&
                            provider in PROVIDERS
                        ) {
                            it.providerIds - provider
                        } else {
                            it.providerIds + (provider to v)
                        },
                )
            }
        }
    }
}

private val PROVIDERS = listOf("Tmdb", "Imdb", "Tvdb")

private class FieldLock(
    val isLocked: Boolean,
    val onToggle: () -> Unit,
)

@Composable
private fun LockButton(
    lock: FieldLock,
    label: String,
) = IconButton(lock.onToggle) {
    Icon(
        if (lock.isLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
        contentDescription = if (lock.isLocked) "Unlock $label" else "Lock $label",
        Modifier.size(20.dp),
        tint = if (lock.isLocked) SashimiAccent else SashimiTextTertiary,
    )
}

@Composable
private fun Field(
    label: String,
    value: String,
    lock: FieldLock,
    modifier: Modifier = Modifier,
    error: String? = null,
    lines: Int = 1,
    capitals: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    onChange: (String) -> Unit,
) = Field(label, value, modifier, null, error, lines, KeyboardType.Text, capitals, lock, onChange)

@Composable
private fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    error: String? = null,
    lines: Int = 1,
    keyboard: KeyboardType = KeyboardType.Text,
    capitals: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    lock: FieldLock? = null,
    onChange: (String) -> Unit,
) = OutlinedTextField(
    value,
    onChange,
    modifier.fillMaxWidth(),
    label = { Text(label) },
    placeholder = hint?.let { { Text(it, color = SashimiTextTertiary) } },
    trailingIcon = lock?.let { { LockButton(it, label) } },
    supportingText = error?.let { { Text(it) } },
    isError = error != null,
    singleLine = lines == 1,
    minLines = lines,
    keyboardOptions = KeyboardOptions(capitals, keyboardType = keyboard, imeAction = if (lines == 1) ImeAction.Next else ImeAction.Default),
)

@Composable
private fun Heading(
    text: String,
    lock: FieldLock? = null,
) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(text, color = SashimiTextPrimary, style = MaterialTheme.typography.titleMedium)
    lock?.let { LockButton(it, text) }
}

/** Short words, each to take away, and a field for one more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Words(
    title: String,
    one: String,
    words: List<String>,
    lock: FieldLock,
    onTyping: (Boolean) -> Unit,
    onChange: (List<String>) -> Unit,
) = Column {
    Heading(title, lock)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        words.forEach { word ->
            InputChip(
                selected = false,
                onClick = { onChange(words - word) },
                label = { Text(word) },
                trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remove", Modifier.size(16.dp)) },
            )
        }
    }
    var typed by rememberSaveable { mutableStateOf("") }
    val add = {
        val word = typed.trim()
        if (word.isNotEmpty() && words.none { it.equals(word, ignoreCase = true) }) onChange(words + word)
        typed = ""
        onTyping(false)
    }
    OutlinedTextField(
        typed,
        {
            typed = it
            onTyping(it.isNotBlank())
        },
        Modifier.fillMaxWidth().onFocusChanged { if (!it.isFocused && typed.isNotEmpty()) add() },
        placeholder = { Text("Add a $one", color = SashimiTextTertiary) },
        trailingIcon = {
            if (typed.isNotBlank()) IconButton(add) { Icon(Icons.Filled.Add, contentDescription = "Add the $one", tint = SashimiAccent) }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { add() }),
    )
}

@Composable
private fun People(
    people: List<EditedPerson>,
    lock: FieldLock,
    onChange: (List<EditedPerson>) -> Unit,
) = Column {
    // The place in the list of the one that is open; one past the end is somebody new.
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    Heading("Cast and crew", lock)
    people.forEachIndexed { index, person ->
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Edit", role = Role.Button) { open = index },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(person.name, color = SashimiTextPrimary)
                val part = listOf(kindLabel(person.type), person.role).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                Text(part, color = SashimiTextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            IconButton({ onChange(people.filterIndexed { i, _ -> i != index }) }) {
                Icon(Icons.Filled.Close, contentDescription = "Remove ${person.name}", tint = SashimiTextSecondary)
            }
        }
        HorizontalDivider()
    }
    TextButton({ open = people.size }) { Text("Add Person", color = SashimiAccent) }
    open?.let { index ->
        PersonDialog(people.getOrNull(index), onDismiss = { open = null }) { person ->
            open = null
            onChange(people.with(person, index))
        }
    }
}

/** With [person] in the place of whoever is at [index], or at the end. */
internal fun List<EditedPerson>.with(
    person: EditedPerson,
    index: Int,
) = take(index) + person + drop(index + 1)

/** Jellyfin's kinds of people for films and shows. */
private val KINDS = listOf("Actor", "GuestStar", "Director", "Writer", "Producer", "Composer", "Creator")

private fun kindLabel(type: String) = if (type == "GuestStar") "Guest Star" else type

@Composable
private fun PersonDialog(
    person: EditedPerson?,
    onDismiss: () -> Unit,
    onDone: (EditedPerson) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(person?.name.orEmpty()) }
    var role by rememberSaveable { mutableStateOf(person?.role.orEmpty()) }
    var type by rememberSaveable { mutableStateOf(person?.type?.takeIf { it.isNotEmpty() } ?: KINDS.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (person == null) "Add Person" else "Edit Person") },
        text = {
            PersonFields(EditedPerson(name, role, type)) {
                name = it.name
                role = it.role
                type = it.type
            }
        },
        confirmButton = {
            TextButton(
                { onDone(EditedPerson(name.trim(), role.trim(), type, person?.asSent)) },
                enabled = name.isNotBlank(),
            ) { Text(if (person == null) "Add" else "Done") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun PersonFields(
    person: EditedPerson,
    onChange: (EditedPerson) -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    var picksType by remember { mutableStateOf(false) }
    Field("Name", person.name, capitals = KeyboardCapitalization.Words) { onChange(person.copy(name = it)) }
    Box {
        TextButton({ picksType = true }) { Text(kindLabel(person.type), color = SashimiAccent) }
        DropdownMenu(picksType, { picksType = false }) {
            (KINDS + person.type).distinct().forEach { kind ->
                DropdownMenuItem({ Text(kindLabel(kind)) }, {
                    onChange(person.copy(type = kind))
                    picksType = false
                })
            }
        }
    }
    Field("Role", person.role) { onChange(person.copy(role = it)) }
}
