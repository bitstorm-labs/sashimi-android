package dev.bitstorm.sashimi.ui.components

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.ItemActionFailure
import dev.bitstorm.sashimi.core.detail.ItemContextAction
import dev.bitstorm.sashimi.core.detail.PlayProblem
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.uiText

/** Why Play in a menu, or on a page, started nothing. */
internal val PlayProblem.words: UiText
    get() =
        when (this) {
            PlayProblem.NoEpisode -> uiText(R.string.menu_play_no_episode)
            is PlayProblem.Server -> failure.after(R.string.common_start_playing_failed)
        }

/** What a menu entry that failed says: which title, and why. */
internal val ItemActionFailure.words: UiText
    get() {
        val what =
            when (action) {
                ItemContextAction.MARK_WATCHED -> uiText(R.string.menu_mark_watched_failed, itemName)
                ItemContextAction.MARK_UNWATCHED -> uiText(R.string.menu_mark_unwatched_failed, itemName)
                ItemContextAction.RESET_PROGRESS -> uiText(R.string.menu_reset_progress_failed, itemName)
                ItemContextAction.ADD_FAVORITE -> uiText(R.string.menu_add_favorite_failed, itemName)
                ItemContextAction.REMOVE_FAVORITE -> uiText(R.string.menu_remove_favorite_failed, itemName)
                ItemContextAction.REFRESH_METADATA -> uiText(R.string.menu_refresh_failed, itemName)
                ItemContextAction.PLAY, ItemContextAction.DOWNLOAD,
                ItemContextAction.EDIT_METADATA, ItemContextAction.EDIT_ARTWORK,
                -> uiText(R.string.menu_action_failed)
            }
        return failure.after(what)
    }
