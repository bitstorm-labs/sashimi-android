package dev.bitstorm.sashimi.ui.tv.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.plugins.ServerPluginRow
import dev.bitstorm.sashimi.ui.plugins.PluginMarkIcon
import dev.bitstorm.sashimi.ui.plugins.badgeColor
import dev.bitstorm.sashimi.ui.plugins.badgeWords
import dev.bitstorm.sashimi.ui.plugins.detailWords
import dev.bitstorm.sashimi.ui.plugins.titleWords
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiSelected
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvChoicePanel
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.launch

/** Settings' list on the left. */
internal enum class TvSettingsSection(
    @StringRes val titleRes: Int,
    val icon: ImageVector,
) {
    SERVERS(R.string.settings_section_servers, Icons.Filled.Dns),
    PLUGINS(R.string.settings_server_plugins, Icons.Filled.Extension),
    HOME(R.string.settings_home_and_side_menu, Icons.Filled.Home),
    PLAYBACK(R.string.settings_section_playback, Icons.Filled.PlayArrow),
    GENERAL(R.string.settings_section_general, Icons.Filled.Settings),
    REQUESTS(R.string.settings_requests, Icons.Filled.MoveToInbox),
    ABOUT(R.string.settings_section_about, Icons.Outlined.Info),
    SIGN_OUT(R.string.common_sign_out, Icons.AutoMirrored.Filled.Logout),
}

private val SignOutColor = Color(0xFFFF6961)
private val RowsStart = 266.dp
private val RowsWidth = 562.dp

/**
 * Sections on the left, the chosen one's rows on the right. Moving onto a section
 * shows it, as in the side menu; OK or Right goes in, and Back or Left comes out.
 */
@Composable
internal fun TvSettings(
    rows: (TvSettingsSection) -> List<TvSettingRow>,
    onSignOut: () -> Unit,
    /** Where it opens, and then in its rows; null for the list of sections. */
    start: TvSettingsSection? = null,
    /** What there is to know about a section, above its rows. */
    intro: (TvSettingsSection) -> UiText? = { null },
    onShow: (TvSettingsSection) -> Unit = {},
    sections: List<TvSettingsSection> = TvSettingsSection.entries,
    editor: @Composable (Modifier) -> Unit,
) {
    var section by rememberSaveable { mutableStateOf(start ?: TvSettingsSection.SERVERS) }
    var isInRows by rememberSaveable { mutableStateOf(start != null) }
    var lastRow by rememberSaveable(section) { mutableStateOf("") }
    var lastRowIndex by rememberSaveable(section) { mutableIntStateOf(0) }
    // Saved: a panel can hold a code that is still good if Android recreates the app behind it.
    var choosing by rememberSaveable { mutableStateOf<String?>(null) }
    var signsOut by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Pair<TvConfirm, () -> Unit>?>(null) }
    val scope = rememberCoroutineScope()
    val sectionLine = remember { FocusRequester() }
    val pane = remember { FocusRequester() }
    val rowInUse = remember { FocusRequester() }
    val shown = rows(section)
    LaunchedEffect(section) { onShow(section) }

    TvFirstFocus(if (isInRows) pane else sectionLine)
    BackHandler(enabled = isInRows && choosing == null && asking == null) { sectionLine.requestFocus() }

    Box(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .focusProperties { onEnter = { (if (isInRows) pane else sectionLine).requestFocus() } }
            .focusGroup(),
    ) {
        Column(
            Modifier
                .padding(start = 20.dp, top = 27.dp)
                .width(215.dp)
                .onFocusChanged { if (it.hasFocus) isInRows = false }
                // Back from the rows lands on the open section: arriving on another would switch.
                .focusProperties { onEnter = { sectionLine.requestFocus() } }
                .focusGroup(),
        ) {
            Title(stringResource(R.string.common_settings), Modifier.padding(bottom = 13.dp))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                sections.forEach { entry ->
                    SectionLine(
                        entry,
                        isSelected = entry == section,
                        onFocus = { section = entry },
                        onClick = { if (entry == TvSettingsSection.SIGN_OUT) signsOut = true else pane.requestFocus() },
                        if (entry == section) Modifier.focusRequester(sectionLine) else Modifier,
                    )
                }
            }
        }
        // Its own node for each section, so that one never scrolls or focuses as the last one did.
        key(section) {
            val modifier =
                Modifier
                    .padding(start = RowsStart)
                    .width(RowsWidth)
                    .onFocusChanged { if (it.hasFocus) isInRows = true }
                    .focusRequester(pane)
            when (section) {
                TvSettingsSection.HOME -> editor(modifier)
                TvSettingsSection.SIGN_OUT -> Column(modifier.padding(top = 27.dp)) { Title(stringResource(section.titleRes)) }
                else ->
                    Rows(
                        stringResource(section.titleRes),
                        intro(section)?.asString(),
                        shown,
                        // A row can go while it has focus, as a server that is removed does.
                        (shown.firstOrNull { it.label == lastRow } ?: shown.getOrNull(lastRowIndex.coerceAtMost(shown.lastIndex)))?.label,
                        rowInUse,
                        onFocus = {
                            lastRow = it
                            lastRowIndex = shown.indexOfFirst { row -> row.label == it }
                        },
                        onChoose = { choosing = it },
                        modifier,
                    )
            }
        }
        val close: () -> Unit = {
            choosing = null
            rowInUse.requestFocus()
        }
        val open = shown.firstOrNull { it.label == choosing }
        val hasPanel = open is TvSettingRow.Panel || open is TvSettingRow.Choice
        // Signed in, say: the row that opened the panel is gone or now only says something, and the panel with it.
        LaunchedEffect(hasPanel) {
            if (!hasPanel && choosing != null) {
                choosing = null
                pane.requestFocusWhenPlaced()
            }
        }
        if (open is TvSettingRow.Panel) key(open.label) { open.panel(close) }
        if (open is TvSettingRow.Choice) {
            TvChoicePanel(
                open.label,
                open.choices.map { choice ->
                    val confirm = open.confirms[choice.label]
                    choice.copy(onClick = {
                        if (confirm == null) {
                            close()
                            choice.onClick()
                        } else {
                            choosing = null
                            asking = confirm to choice.onClick
                        }
                    })
                },
                close,
            )
        }
        asking?.let { (confirm, onConfirmed) ->
            // What was asked about may be gone by then, and its neighbour in its place.
            fun finish() {
                asking = null
                scope.launch {
                    withFrameNanos {}
                    rowInUse.requestFocusWhenPlaced()
                }
            }
            TvDialog(
                confirm.title,
                confirm.text,
                dismissLabel = stringResource(R.string.common_cancel),
                onDismiss = ::finish,
                confirmLabel = confirm.confirmLabel,
                onConfirm = {
                    onConfirmed()
                    finish()
                },
            )
        }
        if (signsOut) {
            TvDialog(
                stringResource(R.string.common_sign_out),
                stringResource(R.string.settings_sign_out_server),
                dismissLabel = stringResource(R.string.common_cancel),
                onDismiss = {
                    signsOut = false
                    sectionLine.requestFocus()
                },
                confirmLabel = stringResource(R.string.common_sign_out),
                onConfirm = onSignOut,
            )
        }
    }
}

@Composable
internal fun Title(
    text: String,
    modifier: Modifier = Modifier,
) = Text(text, modifier, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)

@Composable
private fun SectionLine(
    section: TvSettingsSection,
    isSelected: Boolean,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val tint =
        when {
            section == TvSettingsSection.SIGN_OUT -> SignOutColor
            highlighted || isSelected -> Color.White
            else -> Color.White.copy(alpha = 0.72f)
        }
    Row(
        modifier
            .onFocusChanged { if (it.isFocused) onFocus() }
            .tvRowHighlight(highlighted, if (isSelected && !highlighted) SashimiSelected else Color.Transparent)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                selected = isSelected
            }.fillMaxWidth()
            .height(35.dp)
            .padding(horizontal = 14.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Icon(section.icon, contentDescription = null, Modifier.size(15.dp), tint)
        Text(stringResource(section.titleRes), color = tint, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun Rows(
    title: String,
    intro: String?,
    rows: List<TvSettingRow>,
    target: String?,
    inUse: FocusRequester,
    onFocus: (String) -> Unit,
    onChoose: (String) -> Unit,
    modifier: Modifier,
) {
    var hasFocus by remember { mutableStateOf(false) }
    val lostItsRow = remember(rows.map { it.label }) { hasFocus }
    LaunchedEffect(rows.map { it.label }) { if (lostItsRow) inUse.requestFocusWhenPlaced() }
    Column(
        modifier
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties { onEnter = { inUse.requestFocus() } }
            .focusGroup()
            .verticalScroll(rememberScrollState())
            .padding(top = 27.dp, bottom = TvMargins.Vertical),
        Arrangement.spacedBy(5.5.dp),
    ) {
        Title(title, Modifier.padding(bottom = 6.dp))
        if (intro != null) {
            // It can change after OK on a row, and then nothing else says so.
            val spoken = if (hasFocus) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
            Text(intro, spoken.padding(bottom = 8.dp), color = SashimiTextSecondary, fontSize = 13.5.sp, lineHeight = 18.sp)
        }
        rows.forEach { row ->
            key(row.label) {
                SettingRow(
                    row,
                    onChoose = { onChoose(row.label) },
                    (if (row.label == target) Modifier.focusRequester(inUse) else Modifier)
                        .onFocusChanged { if (it.isFocused) onFocus(row.label) },
                )
            }
        }
    }
}

@Composable
internal fun SettingRow(
    row: TvSettingRow,
    onChoose: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val onClick: () -> Unit =
        when (row) {
            is TvSettingRow.Switch -> ({ row.onChange(!row.isOn) })
            is TvSettingRow.Choice, is TvSettingRow.Panel -> onChoose
            is TvSettingRow.Action -> row.onClick
            is TvSettingRow.Info, is TvSettingRow.Plugin -> ({})
        }
    Row(
        modifier
            .tvRowHighlight(highlighted)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) {
                when (row) {
                    is TvSettingRow.Switch -> {
                        role = Role.Switch
                        toggleableState = ToggleableState(row.isOn)
                    }
                    is TvSettingRow.Info, is TvSettingRow.Plugin -> Unit
                    else -> role = Role.Button
                }
            }.fillMaxWidth()
            .heightIn(min = 35.dp)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        if (row is TvSettingRow.Action && row.icon != null) Icon(row.icon, contentDescription = null, Modifier.size(16.dp))
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            if (row is TvSettingRow.Plugin) PluginLine(row.row) else Label(row.label)
            val subtitle =
                when (row) {
                    is TvSettingRow.Switch -> row.subtitle
                    is TvSettingRow.Choice -> row.subtitle
                    is TvSettingRow.Panel -> row.subtitle
                    is TvSettingRow.Plugin ->
                        row.row.detailWords
                            .asString()
                    else -> null
                }
            if (subtitle != null) Text(subtitle, color = SashimiTextSecondary, fontSize = 12.sp, lineHeight = 15.sp)
            (row as? TvSettingRow.Plugin)?.row?.providers?.let {
                Text(it, color = SashimiTextTertiary, fontSize = 11.5.sp, lineHeight = 15.sp)
            }
        }
        when (row) {
            is TvSettingRow.Switch -> SwitchMark(row.isOn)
            is TvSettingRow.Choice -> {
                if (row.isCurrent) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        stringResource(R.string.settings_signed_in_here),
                        Modifier.size(17.dp),
                        tint = SashimiAccent,
                    )
                }
                OpensMore(row.value)
            }
            is TvSettingRow.Panel -> OpensMore(row.value)
            is TvSettingRow.Info -> Text(row.value, color = SashimiTextSecondary, fontSize = 12.5.sp, maxLines = 1)
            is TvSettingRow.Action, is TvSettingRow.Plugin -> Unit
        }
    }
}

@Composable
private fun Label(text: String) =
    Text(
        text,
        fontSize = 13.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )

/** "Sashimi Lists 0.4.0" and, at the end of the line, how it is. */
@Composable
private fun PluginLine(row: ServerPluginRow) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Label(row.plugin.titleWords.asString())
        row.version?.let { Text(it, color = SashimiTextTertiary, fontSize = 12.sp, maxLines = 1) }
        Spacer(Modifier.weight(1f))
        PluginMarkIcon(row.mark, size = 13.dp)
        Text(row.badgeWords.asString(), color = badgeColor(row.mark), fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 1)
    }

@Composable
private fun OpensMore(value: String?) {
    if (value != null) Text(value, color = SashimiTextSecondary, fontSize = 12.5.sp, maxLines = 1)
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        Modifier.size(17.dp),
        tint = SashimiTextSecondary,
    )
}

/** The row is what is pressed; this only shows the state. */
@Composable
private fun SwitchMark(isOn: Boolean) =
    Box(
        Modifier.size(32.dp, 18.dp).background(if (isOn) SashimiAccent else Color(0xFF45454D), CircleShape).padding(2.dp),
        if (isOn) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(14.dp).background(if (isOn) Color.White else Color(0xFFD5D5D8), CircleShape)) }
