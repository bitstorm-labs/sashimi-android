package dev.bitstorm.sashimi.ui.detail

import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.SeasonPlayTarget
import dev.bitstorm.sashimi.core.downloads.OfflineReconstruction
import dev.bitstorm.sashimi.core.home.SeasonWatchedAction
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.SeriesStatusBadge
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText

/** "Season 2", or "Specials" for season 0. */
internal fun seasonName(number: Int): UiText =
    if (number == 0) uiText(R.string.detail_specials) else uiText(R.string.detail_season_number, number)

/** A season's name: the server's, except for the ones the app makes up from what was downloaded. */
internal fun seasonTitle(season: BaseItemDto): UiText {
    val number = season.indexNumber
    return if (number != null && season.id.startsWith(OfflineReconstruction.SEASON_ID_PREFIX)) {
        uiText(R.string.detail_season_number, number)
    } else {
        UiText.Raw(season.name)
    }
}

/** "Go to Season 2" for an episode; Season 0 is "Go to Specials". */
internal fun goToSeasonWords(episode: BaseItemDto): UiText =
    when (val number = episode.parentIndexNumber) {
        null -> uiText(R.string.detail_go_to_season)
        0 -> uiText(R.string.detail_go_to_specials)
        else -> uiText(R.string.detail_go_to_season_number, number)
    }

/** "Play S2·E6" / "Resume S2·E6" on a season page. */
internal val SeasonPlayTarget.words: UiText
    get() {
        val season = episode.parentIndexNumber
        val number = episode.indexNumber
        return if (season != null && number != null) {
            uiText(
                if (resume) R.string.detail_season_resume_episode else R.string.detail_season_play_episode,
                UiText.Episode(season, number, "·"),
            )
        } else {
            uiText(if (resume) R.string.common_resume else R.string.common_play)
        }
    }

/** "Season 2 · 8 episodes · 5 of 8 watched". */
internal fun seasonSummary(
    season: BaseItemDto,
    episodes: List<BaseItemDto>,
): UiText {
    val watched = episodes.count { it.userData?.played == true }
    return uiPlural(R.plurals.detail_season_summary, episodes.size, seasonTitle(season), episodes.size, watched)
}

internal val SeasonWatchedAction.labelRes: Int
    @StringRes get() =
        when (this) {
            SeasonWatchedAction.MARK_WATCHED -> R.string.detail_mark_season_watched
            SeasonWatchedAction.MARK_UNWATCHED -> R.string.detail_mark_season_unwatched
        }

internal val SeasonWatchedAction.questionRes: Int
    @StringRes get() =
        when (this) {
            SeasonWatchedAction.MARK_WATCHED -> R.string.detail_mark_season_watched_title
            SeasonWatchedAction.MARK_UNWATCHED -> R.string.detail_mark_season_unwatched_title
        }

/** What saying yes does. */
internal fun SeasonWatchedAction.explanation(season: BaseItemDto): UiText =
    uiText(
        if (markPlayed) R.string.detail_every_episode_watched else R.string.detail_every_episode_unwatched,
        seasonTitle(season),
    )

internal val SeasonWatchedAction.confirmRes: Int
    @StringRes get() =
        when (this) {
            SeasonWatchedAction.MARK_WATCHED -> R.string.detail_mark_watched
            SeasonWatchedAction.MARK_UNWATCHED -> R.string.detail_mark_unwatched
        }

internal val SeriesStatusBadge.Kind.labelRes: Int
    @StringRes get() =
        when (this) {
            SeriesStatusBadge.Kind.CONTINUING -> R.string.detail_status_continuing
            SeriesStatusBadge.Kind.ENDED -> R.string.detail_status_ended
            SeriesStatusBadge.Kind.UPCOMING -> R.string.detail_status_upcoming
        }
