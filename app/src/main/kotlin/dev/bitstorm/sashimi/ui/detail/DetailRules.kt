package dev.bitstorm.sashimi.ui.detail

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.person.ServerMediaGrouping
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

internal fun personRoute(
    person: PersonInfo,
    item: BaseItemDto,
    originServerId: String?,
): PersonRoute {
    // Don't list the title the user came from as "something else they're in".
    // For an episode that is its series (the filmography lists movies and shows).
    val isTitle = item.type == ItemType.MOVIE || item.type == ItemType.SERIES
    return PersonRoute(
        personId = person.id,
        name = person.name,
        role = person.role,
        type = person.type,
        primaryImageTag = person.primaryImageTag,
        originServerId = originServerId,
        excludeItemId = if (isTitle) item.id else item.seriesId,
        excludeTitleKey = if (isTitle) ServerMediaGrouping.titleKey(item) else null,
    )
}

internal fun playButtonLabel(
    state: DetailUiState,
    item: BaseItemDto,
): UiText {
    if (!state.isSeries) return uiText(if (state.hasProgress) R.string.common_resume else R.string.common_play)
    val next = state.nextEpisode ?: return uiText(R.string.common_play)
    val progress = (next.userData?.playbackPositionTicks ?: 0) > 0
    val season = next.parentIndexNumber
    val number = next.indexNumber
    return if (season != null && number != null) {
        uiText(if (progress) R.string.detail_resume_episode else R.string.detail_play_episode, UiText.Episode(season, number, ":"))
    } else {
        uiText(if (progress) R.string.common_resume else R.string.common_play)
    }
}

/** Whether a page that reads from [serverId] shows the server in use. An actor's page always names the server, also that one. */
internal fun isOnActiveServer(
    serverId: String?,
    activeServerId: String?,
): Boolean = serverId == null || serverId == activeServerId
