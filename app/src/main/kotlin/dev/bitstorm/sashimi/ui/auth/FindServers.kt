package dev.bitstorm.sashimi.ui.auth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.server.FoundServer
import dev.bitstorm.sashimi.core.server.LocalServerSearch
import dev.bitstorm.sashimi.core.server.LocalServerSearch.Status
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

internal const val FIND_SERVERS = "Find Servers on Network"
internal const val FINDING_SERVERS = "Looking for Servers…"

/** Why a search came to nothing, and what to do instead. */
internal fun LocalServerSearch.message(): String? =
    when (status) {
        Status.IDLE, Status.SEARCHING -> null
        Status.FINISHED -> "No servers found on your network. Type the server's address above.".takeIf { servers.isEmpty() }
        Status.NO_NETWORK -> "Sashimi can only look for servers on Wi-Fi or a wired network. Type the server's address above."
        Status.BLOCKED -> "Sashimi couldn't look for servers on your network. A VPN can prevent it. Type the server's address above."
    }

/** Under the address: looks for Jellyfin servers on the network, once asked to. Picking one only fills in the address. */
@Composable
internal fun FindServers(
    search: LocalServerSearch,
    saved: List<ServerConfig>,
    serverUrl: String,
    onFind: () -> Unit,
    onPick: (FoundServer) -> Unit,
    modifier: Modifier,
) {
    val isSearching = search.status == Status.SEARCHING
    TextButton(onFind, modifier.padding(top = 8.dp), enabled = !isSearching) {
        if (isSearching) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(18.dp))
        }
        Text(if (isSearching) FINDING_SERVERS else FIND_SERVERS, Modifier.padding(start = 8.dp))
    }
    for (server in search.servers) {
        ServerRow(server, server.notes(search.servers, saved), isPicked = server.url == serverUrl, { onPick(server) }, modifier)
    }
    search.message()?.let {
        Text(
            it,
            modifier.padding(top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = SashimiTextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ServerRow(
    server: FoundServer,
    notes: List<String>,
    isPicked: Boolean,
    onPick: () -> Unit,
    modifier: Modifier,
) = Row(
    modifier
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = onPick)
        .semantics { selected = isPicked }
        .heightIn(min = 56.dp)
        .padding(horizontal = 12.dp, vertical = 8.dp),
    Arrangement.spacedBy(16.dp),
    Alignment.CenterVertically,
) {
    Icon(Icons.Filled.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f)) {
        Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Text(server.address, color = SashimiTextSecondary, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
        for (note in notes) Text(note, color = SashimiTextSecondary, style = MaterialTheme.typography.bodySmall)
    }
    if (isPicked) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
}
