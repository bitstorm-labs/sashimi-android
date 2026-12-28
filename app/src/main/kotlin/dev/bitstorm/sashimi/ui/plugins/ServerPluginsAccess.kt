package dev.bitstorm.sashimi.ui.plugins

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.plugins.PluginMark
import dev.bitstorm.sashimi.core.plugins.PluginsAsker
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.admin.DirectFg
import dev.bitstorm.sashimi.ui.admin.ErrorColor
import dev.bitstorm.sashimi.ui.admin.WarningColor
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** The active server's plugins as Settings shows them, on the phone and the TV. */
internal data class ServerPluginsUi(
    val state: ServerPluginsState,
    /** The server's name as it is saved here. */
    val serverName: String,
    val onRefresh: () -> Unit,
) {
    /** What a refresh is about to replace counts, so that the page doesn't empty meanwhile. */
    val report = (state as? ServerPluginsState.Ready)?.report ?: (state as? ServerPluginsState.Checking)?.last

    /** Above the plugins: whose they are, or why there are none to show. */
    val intro: UiText
        get() =
            when (state) {
                is ServerPluginsState.Checking -> uiText(R.string.settings_plugins_checking, serverName)
                is ServerPluginsState.Failed -> uiText(R.string.settings_plugins_failed_intro, serverName)
                // The server's name and version.
                is ServerPluginsState.Ready -> UiText.Raw(state.report.serverLine)
            }

    /** On the row that opens them. */
    val summary: UiText
        get() =
            when (state) {
                is ServerPluginsState.Checking -> uiText(R.string.settings_plugins_checking, serverName)
                is ServerPluginsState.Failed -> uiText(R.string.settings_plugins_failed, serverName)
                is ServerPluginsState.Ready -> state.report.summaryWords
            }

    /** Why nobody but an administrator sees a version. */
    val note: UiText? = if (report?.isAdmin == false) uiText(R.string.settings_plugins_versions_admin) else null
}

/** Null while nobody is signed in, or on a server without plugins. Asks the server once [isNeeded], and only once for each server and user. */
@Composable
internal fun serverPluginsUi(
    session: SessionManager,
    isNeeded: Boolean = true,
): ServerPluginsUi? {
    val plugins = ServiceLocator.serverPlugins
    val servers by session.servers.collectAsStateWithLifecycle()
    val activeId by session.activeServerId.collectAsStateWithLifecycle()
    val isSignedIn by session.isAuthenticated.collectAsStateWithLifecycle()
    val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    val answer by plugins.answer.collectAsStateWithLifecycle()
    val server = servers.firstOrNull { it.id == activeId }?.takeIf { isSignedIn && ServerCapabilities.of(it.kind).serverPlugins }
    val asker = server?.let { PluginsAsker(it.id, it.userId, isAdmin, it.name) }
    LaunchedEffect(asker, isNeeded) { if (asker != null && isNeeded) plugins.show(asker) }
    return asker?.let { ServerPluginsUi(answer.stateFor(it), it.serverName, onRefresh = { plugins.refresh(it) }) }
}

/** Beside a badge, which says the same in words. */
@Composable
internal fun PluginMarkIcon(
    mark: PluginMark,
    size: Dp,
) {
    val (icon, tint) =
        when (mark) {
            PluginMark.WORKS -> Icons.Filled.Circle to DirectFg
            PluginMark.WARNING -> Icons.Filled.Warning to WarningColor
            PluginMark.FAILED -> Icons.Filled.Cancel to ErrorColor
            PluginMark.UNCLEAR -> Icons.Filled.Circle to SashimiTextTertiary
            PluginMark.MISSING -> Icons.Outlined.Circle to SashimiTextTertiary
            PluginMark.UNCHECKED -> Icons.Outlined.RemoveCircleOutline to SashimiTextTertiary
        }
    // A dot fills its icon, and would look larger than the others.
    val isDot = icon == Icons.Filled.Circle || icon == Icons.Outlined.Circle
    Icon(icon, contentDescription = null, Modifier.size(if (isDot) size * DOT_SCALE else size), tint)
}

private const val DOT_SCALE = 0.75f
