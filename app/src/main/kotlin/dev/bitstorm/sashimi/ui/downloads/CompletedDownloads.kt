package dev.bitstorm.sashimi.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadProgress
import dev.bitstorm.sashimi.core.downloads.DownloadedGroup
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.DownloadedLine
import dev.bitstorm.sashimi.core.downloads.DownloadedSeason
import dev.bitstorm.sashimi.core.downloads.DownloadedShow
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.detail.seasonName
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters

/** The finished downloads: films as they are, episodes under their show and season ([DownloadedLine]). */
internal fun LazyListScope.completedDownloads(
    lines: List<DownloadedLine>,
    servers: List<ServerConfig>,
    onFold: (DownloadedGroup) -> Unit,
    lowQuality: Set<DownloadKey>,
    /** Null while nothing can be downloaded again. */
    onRedownload: ((DownloadedItemEntity) -> Unit)?,
    onPlay: (DownloadedItemEntity) -> Unit,
    onDelete: (DownloadedItemEntity) -> Unit,
    posterOf: (DownloadedItemEntity) -> Any?,
    showPosterOf: (List<DownloadedItemEntity>) -> Any?,
    /** Those whose pictures and subtitles wait for Wi-Fi. */
    waitingForWifi: Set<DownloadKey> = emptySet(),
) {
    // The keys keep the list in place while rows fold, finish or go.
    items(lines, key = { it.listKey }) { line ->
        when (line) {
            is DownloadedLine.Single ->
                RowScaffold(
                    row = line.item,
                    subtitle = { FileFacts(line.item, line.item.key in lowQuality, onRedownload, line.item.key in waitingForWifi) },
                    trailing = { DeleteButton { onDelete(line.item) } },
                    poster = posterOf(line.item),
                    onClick = { onPlay(line.item) },
                )
            is DownloadedLine.Show ->
                FoldRow(
                    line.show,
                    showTitle(line.show),
                    line.isFolded,
                    onFold,
                    server = if (line.isAmbiguous) serverLine(line.show.serverId, servers) else null,
                ) {
                    DownloadPoster(showPosterOf(line.show.episodes), contentDescription = null)
                }
            is DownloadedLine.Season ->
                FoldRow(line.season, seasonTitle(line.season), line.isFolded, onFold, Modifier.padding(start = 12.dp))
            is DownloadedLine.Episode ->
                EpisodeRow(
                    line,
                    line.item.key in lowQuality,
                    onRedownload,
                    onPlay = { onPlay(line.item) },
                    onDelete = { onDelete(line.item) },
                    isWaitingForWifi = line.item.key in waitingForWifi,
                )
        }
    }
}

/** Finished downloads outlive the entry they came from: signing out removes it, and signing in again makes a new one. */
@Composable
private fun serverLine(
    serverId: String,
    servers: List<ServerConfig>,
): String {
    val server = servers.firstOrNull { it.id == serverId } ?: return stringResource(R.string.downloads_server_gone)
    return listOfNotNull(server.labelAmong(servers), server.addressAmong(servers)).joinToString(" · ")
}

private val DownloadedLine.listKey: String
    get() =
        when (this) {
            is DownloadedLine.Single -> item.listKey
            is DownloadedLine.Show -> "show:${show.key}"
            is DownloadedLine.Season -> "season:${season.key}"
            is DownloadedLine.Episode -> item.listKey
        }

/** A show or a season: tapping it anywhere folds its episodes away, or brings them back. */
@Composable
private fun FoldRow(
    group: DownloadedGroup,
    title: String,
    isFolded: Boolean,
    onFold: (DownloadedGroup) -> Unit,
    modifier: Modifier = Modifier,
    server: String? = null,
    picture: (@Composable () -> Unit)? = null,
) {
    val tapLabel = stringResource(if (isFolded) R.string.downloads_unfold else R.string.downloads_fold)
    val state = stringResource(if (isFolded) R.string.downloads_folded else R.string.downloads_unfolded)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SashimiCard)
            .clickable(onClickLabel = tapLabel, role = Role.Button) { onFold(group) }
            .semantics { stateDescription = state }
            .heightIn(min = 48.dp)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        picture?.invoke()
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = SashimiTextPrimary,
                fontSize = if (picture == null) 14.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (server != null) Text(server, color = SashimiTextSecondary, fontSize = 12.sp)
            Text(
                pluralStringResource(
                    R.plurals.downloads_group_summary,
                    group.episodes.size,
                    group.episodes.size,
                    DownloadProgress.formatBytes(group.totalBytes),
                ),
                color = SashimiTextTertiary,
                fontSize = 12.sp,
            )
        }
        Icon(
            if (isFolded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
            contentDescription = null,
            tint = SashimiTextSecondary,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/** No picture: it would be the show's again, which is on the row above. */
@Composable
private fun EpisodeRow(
    line: DownloadedLine.Episode,
    isLowQuality: Boolean,
    onRedownload: ((DownloadedItemEntity) -> Unit)?,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    isWaitingForWifi: Boolean,
) {
    Row(
        Modifier
            .padding(start = if (line.isInSeason) 24.dp else 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SashimiCard)
            .plays(onPlay)
            .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                line.title(episodeLetters()),
                color = SashimiTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            FileFacts(line.item, isLowQuality, onRedownload, isWaitingForWifi)
        }
        DeleteButton(onDelete)
    }
}

@Composable
private fun FileFacts(
    row: DownloadedItemEntity,
    isLowQuality: Boolean,
    onRedownload: ((DownloadedItemEntity) -> Unit)?,
    isWaitingForWifi: Boolean,
) {
    Text(DownloadProgress.formatBytes(row.totalBytes), color = SashimiTextTertiary, fontSize = 12.sp)
    if (isWaitingForWifi) Text(stringResource(R.string.downloads_waits_for_wifi), color = SashimiTextSecondary, fontSize = 12.sp)
    if (isLowQuality) {
        Text(
            stringResource(if (onRedownload != null) R.string.downloads_low_quality_redownload else R.string.downloads_low_quality),
            color = SashimiAccent,
            fontSize = 12.sp,
            modifier = if (onRedownload != null) Modifier.clickable { onRedownload(row) } else Modifier,
        )
    }
}

@Composable
private fun DeleteButton(onClick: () -> Unit) =
    IconButton(onClick = onClick) {
        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_delete), tint = SashimiTextSecondary)
    }

@Composable
private fun showTitle(show: DownloadedShow): String =
    if (show.episodes.all { it.seriesName == null }) stringResource(R.string.downloads_unknown_show) else show.title

@Composable
private fun seasonTitle(season: DownloadedSeason): String =
    season.number?.let { seasonName(it).asString() } ?: stringResource(R.string.downloads_other_episodes)
