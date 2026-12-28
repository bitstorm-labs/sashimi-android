package dev.bitstorm.sashimi.ui.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import dev.bitstorm.sashimi.core.plugins.ServerPluginRow
import dev.bitstorm.sashimi.ui.settings.dropdownLabel
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow

/** One line of a settings section, as data, so that the page is one list however it is built. */
sealed interface TvSettingRow {
    /**
     * Which row this is, in any language: focus and panels go by it. Two labels can translate to
     * the same word.
     */
    val id: String
    val label: String

    data class Switch(
        override val id: String,
        override val label: String,
        val isOn: Boolean,
        val subtitle: String? = null,
        val onChange: (Boolean) -> Unit,
    ) : TvSettingRow

    /** Opens [choices] in a side panel. */
    data class Choice(
        override val id: String,
        override val label: String,
        /** What is chosen now; null for a row that is about something, such as a server. */
        val value: String?,
        val subtitle: String? = null,
        val isCurrent: Boolean = false,
        val choices: List<TvMenuRow>,
        /** Choices to ask about first, by their label. */
        val confirms: Map<String, TvConfirm> = emptyMap(),
    ) : TvSettingRow

    data class Action(
        override val id: String,
        override val label: String,
        val icon: ImageVector? = null,
        val onClick: () -> Unit,
    ) : TvSettingRow

    /** Opens [panel] over the page, which calls `onDone` to close. A row that goes away takes its panel with it. */
    data class Panel(
        override val id: String,
        override val label: String,
        val value: String? = null,
        val subtitle: String? = null,
        val panel: @Composable (onDone: () -> Unit) -> Unit,
    ) : TvSettingRow

    /** Only to read, but it takes focus: a page must scroll to it. */
    data class Info(
        override val id: String,
        override val label: String,
        val value: String,
    ) : TvSettingRow

    /** Only to read as well: one of the server's plugins. */
    data class Plugin(
        val row: ServerPluginRow,
    ) : TvSettingRow {
        override val id get() = "plugin:${row.plugin.name}"

        // Not shown: what is shown of a plugin is in the viewer's language.
        override val label get() = row.plugin.name
    }
}

/** A question before something that can't be taken back lightly. */
data class TvConfirm(
    val title: String,
    val text: String,
    val confirmLabel: String,
)

/** A setting with a fixed list of values, as the phone's dropdown offers them. */
internal fun <T> choice(
    id: String,
    label: String,
    options: Map<String, T>,
    selected: T,
    onSelect: (T) -> Unit,
): TvSettingRow.Choice =
    TvSettingRow.Choice(
        id = id,
        label = label,
        value = dropdownLabel(options, selected),
        choices = options.map { (name, value) -> TvMenuRow(name, isCurrent = value == selected) { onSelect(value) } },
    )
