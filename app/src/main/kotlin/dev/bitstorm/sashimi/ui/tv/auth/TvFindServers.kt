package dev.bitstorm.sashimi.ui.tv.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.server.FoundServer
import dev.bitstorm.sashimi.core.server.LocalServerSearch
import dev.bitstorm.sashimi.core.server.LocalServerSearch.Status
import dev.bitstorm.sashimi.core.server.ServerNote
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.auth.message
import dev.bitstorm.sashimi.ui.auth.words
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.util.asString

/** The last thing on the address page, so a remote doesn't have to type one. Picking one only fills in the address. */
@Composable
internal fun TvFindServers(
    search: LocalServerSearch,
    saved: List<ServerConfig>,
    onFind: () -> Unit,
    onPick: (FoundServer) -> Unit,
    modifier: Modifier,
) = Column(modifier, Arrangement.spacedBy(8.dp)) {
    val isSearching = search.status == Status.SEARCHING
    // Keeps the focus while it can't be pressed: a disabled button would drop it.
    TvButton(
        stringResource(if (isSearching) R.string.auth_finding_servers else R.string.auth_find_servers),
        onClick = { if (!isSearching) onFind() },
        Modifier.fillMaxWidth(),
        icon = Icons.Filled.Search,
        style = if (isSearching) TvButtonStyle.SubmitOff else TvButtonStyle.Submit,
    )
    if (search.servers.isNotEmpty()) {
        val heading = stringResource(R.string.auth_discovered_servers)
        Text(
            heading,
            Modifier.announced(heading, "${search.servers.size}").padding(top = 6.dp),
            color = SashimiTextSecondary,
            fontSize = 14.sp,
        )
    }
    for (server in search.servers) ServerRow(server, server.notes(search.servers, saved)) { onPick(server) }
    search.message()?.let {
        Text(
            it.asString(),
            Modifier.announced().fillMaxWidth(),
            color = SashimiTextSecondary,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ServerRow(
    server: FoundServer,
    notes: List<ServerNote>,
    onPick: () -> Unit,
) {
    val interaction = remember { TvInteractionSource() }
    Row(
        Modifier
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction, onClick = onPick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Dns, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(
                server.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(server.address, color = SashimiTextSecondary, fontSize = 13.sp, lineHeight = 17.sp)
            for (note in notes) Text(note.words.asString(), color = SashimiTextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}
