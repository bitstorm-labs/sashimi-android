package dev.bitstorm.sashimi.ui.detail

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.person.ServerMediaGrouping
import dev.bitstorm.sashimi.ui.nav.PersonRoute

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
): String =
    when {
        state.isSeries -> {
            val next = state.nextEpisode
            if (next != null) {
                val progress = (next.userData?.playbackPositionTicks ?: 0) > 0
                val verb = if (progress) "Resume" else "Play"
                val s = next.parentIndexNumber
                val e = next.indexNumber
                if (s != null && e != null) "$verb S$s:E$e" else verb
            } else {
                "Play"
            }
        }
        else -> if (state.hasProgress) "Resume" else "Play"
    }

/** Whether a page that reads from [serverId] shows the server in use. An actor's page always names the server, also that one. */
internal fun isOnActiveServer(
    serverId: String?,
    activeServerId: String?,
): Boolean = serverId == null || serverId == activeServerId
