package dev.bitstorm.sashimi.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.plugins.PluginMark
import dev.bitstorm.sashimi.core.plugins.ServerPluginRow
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary

/** Settings › Server Plugins on the phone: which of the plugins Sashimi can use the server has. Only to read. */
@Composable
internal fun ServerPluginsScreen(
    ui: ServerPluginsUi?,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            BackTopBar("Server Plugins", onBack) {
                IconButton(onClick = { ui?.onRefresh?.invoke() }, enabled = ui != null && ui.state !is ServerPluginsState.Checking) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
            }
        },
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.TopCenter) {
            when (ui?.state) {
                null -> Unit
                is ServerPluginsState.Failed -> CannotLoad(ui.intro, ui.onRefresh)
                else -> PluginList(ui)
            }
        }
    }
}

@Composable
private fun PluginList(ui: ServerPluginsUi) =
    LazyColumn(Modifier.fillMaxSize().widthIn(max = 640.dp), contentPadding = PaddingValues(16.dp)) {
        item {
            Text(
                ui.intro,
                Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = SashimiTextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        itemsIndexed(ui.report?.rows.orEmpty()) { index, row ->
            if (index > 0) HorizontalDivider()
            PluginRow(row)
        }
        ui.note?.let {
            item {
                Text(it, Modifier.padding(top = 10.dp), color = SashimiTextTertiary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

@Composable
private fun PluginRow(row: ServerPluginRow) =
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 12.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        // With large text the badge goes under the name.
        FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.padding(end = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Text(row.plugin.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                row.version?.let { Text(it, color = SashimiTextTertiary, style = MaterialTheme.typography.bodyMedium) }
            }
            Row(Modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                PluginMarkIcon(row.mark, size = 16.dp)
                Text(row.badge, color = badgeColor(row.mark), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(row.detail, color = SashimiTextSecondary, style = MaterialTheme.typography.bodySmall)
        row.providers?.let { Text(it, color = SashimiTextTertiary, style = MaterialTheme.typography.bodySmall) }
    }

/** What is on the server stands out from what isn't. */
internal fun badgeColor(mark: PluginMark) = if (mark.isPresent) SashimiTextPrimary else SashimiTextSecondary
