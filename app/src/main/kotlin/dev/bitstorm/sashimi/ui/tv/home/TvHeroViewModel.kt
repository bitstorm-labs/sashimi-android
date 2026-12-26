package dev.bitstorm.sashimi.ui.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.home.HeroTitles
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.session.SessionIdentity
import dev.bitstorm.sashimi.core.util.mapBounded
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One title in the hero, with the library it came from, or the channel that has it on. */
data class HeroTitle(
    val item: BaseItemDto,
    val libraryName: String,
    val onAir: ChannelCard? = null,
) {
    /** A channel keeps its place when its programme changes. */
    val id: String get() = onAir?.let { "channel:${it.channel.id}" } ?: item.id
}

/**
 * What the server's channels have on, among the recent titles. One without a picture has nothing to
 * show here, and with their row hidden from Home none of them comes back this way.
 */
internal fun List<HeroTitle>.withChannels(
    cards: List<ChannelCard>,
    rows: List<HomeRowConfig>,
): List<HeroTitle> {
    if (rows.none { it.kind == HomeRowConfig.Kind.CHANNELS && it.isEnabled }) return this
    return HeroTitles.spread(this, cards.mapNotNull { card -> card.item?.takeIf { !card.isOffAir }?.let { HeroTitle(it, "", card) } })
}

/** The hero's rotation ([HeroTitles]) over the libraries Home shows. */
class TvHeroViewModel(
    private val client: MediaServerClient = ServiceLocator.client,
    /** Server or account switches: the last account's titles go at once. */
    sessionChanges: Flow<SessionIdentity> =
        SessionIdentity.changes(ServiceLocator.session.activeServerId, ServiceLocator.session.currentUser),
    private val shuffle: (List<BaseItemDto>) -> List<BaseItemDto> = { it.shuffled() },
) : ViewModel() {
    private val _titles = MutableStateFlow<List<HeroTitle>>(emptyList())
    val titles: StateFlow<List<HeroTitle>> = _titles.asStateFlow()

    private var loading: Job? = null

    init {
        viewModelScope.launch {
            sessionChanges.collect {
                loading?.cancel()
                _titles.value = emptyList()
            }
        }
    }

    /** A library that doesn't answer is missing from this round; if none do, the hero stays as it is. */
    fun load(libraries: List<JellyfinLibrary>) {
        loading?.cancel()
        loading =
            viewModelScope.launch(client.forThisSession()) {
                val latest =
                    libraries
                        .mapBounded { library ->
                            runCatchingCancellable {
                                client.getLatestMedia(library.id, limit = LATEST_LIMIT, groupItems = false)
                            }.getOrNull()?.let { library to it }
                        }.filterNotNull()
                client.checkSession()
                if (latest.isEmpty() && libraries.isNotEmpty()) return@launch
                val names = latest.flatMap { (library, items) -> items.map { it.id to library.name } }.toMap()
                _titles.value =
                    HeroTitles
                        .next(_titles.value.map { it.item }, latest.map { it.second }, shuffle)
                        .map { HeroTitle(it, names[it.id].orEmpty()) }
            }
    }

    private companion object {
        const val LATEST_LIMIT = 10
    }
}
