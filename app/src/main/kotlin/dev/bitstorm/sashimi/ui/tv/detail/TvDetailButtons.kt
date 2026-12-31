package dev.bitstorm.sashimi.ui.tv.detail

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.DetailActions
import dev.bitstorm.sashimi.core.detail.DetailRowButton
import dev.bitstorm.sashimi.core.detail.SeasonPage
import dev.bitstorm.sashimi.core.detail.SeasonPageButton
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.ui.detail.DetailUiState
import dev.bitstorm.sashimi.ui.detail.labelRes
import dev.bitstorm.sashimi.ui.detail.playButtonLabel
import dev.bitstorm.sashimi.ui.detail.words

/**
 * A button under a title, here or on a list. [isOn] tints a toggle that is set. A list that runs out of
 * titles puts the viewer on the button with [whenEmpty], the way to get them back.
 */
internal data class TvDetailButton(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val isOn: Boolean = false,
    val whenEmpty: FocusRequester? = null,
    val onClick: () -> Unit,
)

/**
 * The title's buttons, in the order every Sashimi app has them ([DetailActions],
 * [SeasonPage]). No Download on a TV.
 */
internal fun tvDetailButtons(
    resources: Resources,
    state: DetailUiState,
    item: BaseItemDto,
    actions: TvDetailActions,
    onMarkSeason: () -> Unit,
    /** Null where a title can't go on a list: it is on another server. */
    onAddToList: (() -> Unit)? = null,
): List<TvDetailButton> {
    if (item.type == ItemType.SEASON) return seasonButtons(resources, state, item, actions, onMarkSeason)
    val hasStartOver =
        state.hasProgress || (state.isSeries && (state.nextEpisode?.userData?.playbackPositionTicks ?: 0) > 0)
    val row = DetailActions.mainRow(item, online = true, hasStartOver = hasStartOver, listsAvailable = onAddToList != null)
    return row.mapNotNull { button ->
        when (button) {
            DetailRowButton.PLAY ->
                TvDetailButton(PLAY_KEY, playButtonLabel(state, item).resolve(resources), Icons.Filled.PlayArrow) { actions.onPlay(false) }
            DetailRowButton.START_OVER ->
                TvDetailButton(button.name, resources.getString(R.string.detail_start_over), Icons.Filled.Replay) { actions.onPlay(true) }
            DetailRowButton.SHUFFLE ->
                TvDetailButton(
                    button.name,
                    resources.getString(R.string.common_shuffle),
                    Icons.Filled.Shuffle,
                    onClick = actions.onShuffle,
                )
            DetailRowButton.TRAILER ->
                TvDetailButton(
                    button.name,
                    resources.getString(R.string.detail_trailer),
                    Icons.Filled.Movie,
                    onClick = actions.onTrailer,
                )
            DetailRowButton.WATCHED ->
                TvDetailButton(
                    key = button.name,
                    label = resources.getString(R.string.detail_watched),
                    icon = if (state.isWatched) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                    isOn = state.isWatched,
                    onClick = actions.onToggleWatched,
                )
            DetailRowButton.MORE ->
                // Opened by the row, which knows where the button is.
                TvDetailButton(MORE_KEY, resources.getString(R.string.common_more), Icons.Filled.MoreVert) {}
            DetailRowButton.ADD_TO_LIST ->
                onAddToList?.let {
                    TvDetailButton(
                        button.name,
                        resources.getString(R.string.detail_add_to_list),
                        Icons.AutoMirrored.Filled.PlaylistAdd,
                        onClick = it,
                    )
                }
            DetailRowButton.DOWNLOAD -> null
        }
    }
}

private fun seasonButtons(
    resources: Resources,
    state: DetailUiState,
    season: BaseItemDto,
    actions: TvDetailActions,
    onMarkSeason: () -> Unit,
): List<TvDetailButton> {
    val target = SeasonPage.playTarget(state.episodes)
    return SeasonPage.buttons(online = true).mapNotNull { button ->
        when (button) {
            SeasonPageButton.PLAY ->
                // Written as on the series page, "Resume S2:E4".
                TvDetailButton(
                    PLAY_KEY,
                    target?.words?.resolve(resources)?.replace('·', ':') ?: resources.getString(R.string.common_play),
                    Icons.Filled.PlayArrow,
                ) {
                    // Also without its episodes, still loading or failed: Play then asks the server for one.
                    actions.onPlay(target?.fromBeginning == true)
                }
            SeasonPageButton.MARK_SEASON -> {
                val action = SeasonPage.watchedAction(season, state.episodes)
                val icon = if (action.markPlayed) Icons.Outlined.CheckCircle else Icons.Filled.RemoveDone
                TvDetailButton(button.name, resources.getString(action.labelRes), icon, onClick = onMarkSeason)
            }
            SeasonPageButton.SERIES ->
                season.seriesId?.let { id ->
                    TvDetailButton(button.name, resources.getString(R.string.detail_series), Icons.Filled.Tv) { actions.onOpen(id) }
                }
            SeasonPageButton.DOWNLOAD_SEASON -> null
        }
    }
}

internal const val PLAY_KEY = "PLAY"
internal const val MORE_KEY = "MORE"
