package dev.bitstorm.sashimi.ui.detail

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.DetailActions
import dev.bitstorm.sashimi.core.detail.ItemContextActions
import dev.bitstorm.sashimi.core.detail.SimilarTitles
import dev.bitstorm.sashimi.core.downloads.BulkDownloadAction
import dev.bitstorm.sashimi.core.downloads.BulkDownloadSource
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.OfflineReconstruction
import dev.bitstorm.sashimi.core.downloads.downloadItemType
import dev.bitstorm.sashimi.core.home.EpisodeListState
import dev.bitstorm.sashimi.core.home.NextEpisodeLookup
import dev.bitstorm.sashimi.core.home.NextUpSelector
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.requireJellyfin
import dev.bitstorm.sashimi.core.util.ResumeRefreshGate
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.words
import dev.bitstorm.sashimi.ui.util.OptimisticToggle
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.failed
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val item: BaseItemDto? = null,
    val isLoading: Boolean = true,
    val isWatched: Boolean = false,
    val hasProgress: Boolean = false,
    val seasons: List<BaseItemDto> = emptyList(),
    val selectedSeasonId: String? = null,
    val episodes: List<BaseItemDto> = emptyList(),
    /** The season [episodes] belong to: while another loads, the last one's are still here. Specials in a season carry their own. */
    val episodesSeasonId: String? = null,
    val isLoadingEpisodes: Boolean = false,
    val nextEpisode: BaseItemDto? = null,
    val mediaInfo: MediaSourceInfo? = null,
    val seriesCommunityRating: Double? = null,
    val seriesCriticRating: Int? = null,
    // The parent series' Status, for the status badge on season/episode screens.
    val seriesStatus: String? = null,
    // The parent series' rating, for a season page's info row (seasons rarely carry one).
    val seriesOfficialRating: String? = null,
    // "More Like This" (#253): movies and series only; empty hides the row.
    val similar: List<BaseItemDto> = emptyList(),
    val deleted: Boolean = false,
    val error: UiText? = null,
    /** Why there is no [item] to show; stays while it is asked for again. */
    val failure: ServerFailure? = null,
    /**
     * The seasons or the selected season's episodes did not load. Shown in the
     * episode list's place with a retry; a series page with no seasons and no
     * message read as a show with nothing in it.
     */
    val contentError: UiText? = null,
) {
    val isSeries get() = item?.type == ItemType.SERIES
    val isEpisode get() = item?.type == ItemType.EPISODE
    val isSeason get() = item?.type == ItemType.SEASON

    /** The episode this page treats as "current" (highlighted in the list). */
    val currentEpisodeId: String?
        get() = if (isEpisode) item?.id else nextEpisode?.id
}

/**
 * Detail state machine. Port of PhoneDetailView / MobileDetailView data loading.
 * On entry it re-fetches the full item (the cast lesson: list/search endpoints
 * omit People, so cast never showed without this refresh — commented in Swift).
 */
class DetailViewModel(
    private val client: MediaServerClient,
    private val downloads: StateFlow<List<DownloadedItemEntity>>,
    private val itemId: String,
    /**
     * The server this page is for. The offline fallback only uses that
     * server's downloads: item ids are per server, so another server's
     * download of the same id is a different title.
     */
    private val serverId: String?,
) : ViewModel() {
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    /**
     * Invalidates in-flight work, matching LibraryBrowseViewModel's idiom.
     *
     * Two independent races needed this. A full load() publishes `seasons`
     * (making the chips tappable) and only writes `selectedSeasonId` after
     * the Next Up lookup ([NextEpisodeLookup]), which can take seconds on a slow
     * server. Tapping a season in that window had the page
     * jump back to season 1 on its own when the sweep finished. And reload()
     * from LifecycleResumeEffect starts a second load while the first may still
     * be running, both writing the same fields.
     */
    private var loadGeneration = 0

    /**
     * The load in flight. A newer one replaces it: two could answer out of
     * order (returning from the player while the page still loads), and the
     * older item then put back the progress and watched state it was fetched with.
     */
    private var loadJob: Job? = null

    /**
     * The seasons, episodes and badges have been loaded once (or the page is
     * the download's, which has all it will get). Until then a load that is
     * replaced by a refresh leaves them owing.
     */
    private var contentLoaded = false

    private val watchedToggle = OptimisticToggle()

    /** The in-flight season fetch, so a slower earlier tap cannot win. */
    private var episodesJob: Job? = null

    init {
        load()
    }

    private fun load() {
        loadGeneration += 1
        val generation = loadGeneration
        episodesJob?.cancel()
        loadJob?.cancel()
        // A refresh (the page is already showing) and a first load fail
        // differently: see below.
        val shown = _state.value.item
        val watchedMark = watchedToggle.mark()
        if (shown == null) _state.update { it.copy(isLoading = true) }
        loadJob =
            viewModelScope.launch {
                val result = runCatchingCancellable { client.getItem(itemId) }
                val fresh = result.getOrNull()
                if (fresh == null) {
                    // A refresh that fails keeps the page as it is: it is still
                    // right as far as anyone knows, and a snackbar over it, or a
                    // swap to the download's stripped-down page, says otherwise.
                    if (shown != null) {
                        // But it must be a whole page. This refresh cancelled the load
                        // that was still filling it in: finish that. On a page that was
                        // whole, only a season's fetch can be missing; filling all of it
                        // in again would lose the Play target, the badges and More Like
                        // This to a server that is failing.
                        if (!contentLoaded) {
                            fillIn(shown, generation)
                        } else if (_state.value.isLoadingEpisodes && episodesJob?.isActive != true) {
                            _state.value.selectedSeasonId?.let(::selectSeason)
                        }
                        return@launch
                    }
                    // Rebuild from the download store only when the server could
                    // not be reached. A server that answered with an error (a 5xx,
                    // a removed item) is not "offline": the download's page would
                    // hide the error behind no cast and a stale watched state.
                    val failure = ServerFailure.of(result.exceptionOrNull())
                    if (failure == ServerFailure.UNREACHABLE && loadOffline()) {
                        contentLoaded = true
                        return@launch
                    }
                    _state.update {
                        it.copy(
                            isLoading = false,
                            error = failed(failure, R.string.detail_title_load_failed),
                            failure = failure,
                        )
                    }
                    return@launch
                }
                // Asked for before the viewer marked it: the mark on screen is newer.
                val keepWatched = watchedToggle.changedSince(watchedMark)
                _state.update {
                    it.copy(
                        item = fresh,
                        isLoading = false,
                        isWatched = if (keepWatched) it.isWatched else fresh.userData?.played == true,
                        hasProgress = if (keepWatched) it.hasProgress else fresh.progressPercent > 0,
                    )
                }
                fillIn(fresh, generation)
            }
    }

    private suspend fun fillIn(
        item: BaseItemDto,
        generation: Int,
    ) {
        // Its own coroutine: the row is extra and must never hold up the
        // seasons, episodes or media badges below (nor wait for them).
        viewModelScope.launch { loadSimilar(item, generation) }
        loadContent(item)
        contentLoaded = true
    }

    private suspend fun loadSimilar(
        item: BaseItemDto,
        generation: Int,
        keepOnEmpty: Boolean = false,
    ) {
        val similar = SimilarTitles.load(client, item)
        if (generation != loadGeneration) return
        // A refresh that comes back empty (most likely a failed call) must not
        // pull the row out from under the card the user just long-pressed.
        if (keepOnEmpty && similar.isEmpty()) return
        _state.update { it.copy(similar = similar) }
    }

    /** After a long-press action on a "More Like This" card, so its watched check updates. */
    fun refreshSimilar() {
        val item = _state.value.item ?: return
        val generation = loadGeneration
        viewModelScope.launch { loadSimilar(item, generation, keepOnEmpty = true) }
    }

    private suspend fun loadContent(item: BaseItemDto) {
        when (item.type) {
            ItemType.SERIES -> loadSeriesContent(item)
            ItemType.EPISODE -> loadEpisodeContent(item)
            ItemType.SEASON -> loadSeasonContent(item)
            else -> {}
        }
        // Media badges for playable items (a series or season has no media source).
        if (item.type != ItemType.SERIES && item.type != ItemType.SEASON) {
            val info = runCatchingCancellable { client.getPlaybackInfo(item.id) }.getOrNull()?.mediaSources?.firstOrNull()
            _state.update { it.copy(mediaInfo = info) }
        }
    }

    private suspend fun loadSeriesContent(item: BaseItemDto) {
        val generation = loadGeneration
        val answer = runCatchingCancellable { client.getSeasons(item.id) }
        val fetched = answer.getOrNull()
        if (generation != loadGeneration) return
        // A failure keeps the seasons already shown; with none, it says so.
        val seasons = fetched ?: _state.value.seasons
        _state.update {
            it.copy(
                seasons = seasons,
                contentError =
                    answer.exceptionOrNull()?.takeIf { seasons.isEmpty() }?.let { e ->
                        why(e, R.string.detail_seasons_load_failed)
                    },
            )
        }
        if (fetched == null && seasons.isEmpty()) return

        // Slower than the seasons: up to two more requests. The chips above
        // are already tappable, so the user can act during this.
        val next = NextEpisodeLookup.find(client, item.id)
        if (generation != loadGeneration) return
        _state.update { it.copy(nextEpisode = next) }

        val season =
            next?.seasonId?.let { sid -> seasons.firstOrNull { it.id == sid } } ?: NextUpSelector.specialsLast(seasons).firstOrNull()
        // Only pick a default season if the user has not already chosen one.
        // Writing it unconditionally is what yanked a fully-watched 6-season
        // show back to season 1 seconds after the user opened season 4. But a
        // reload (returning from an episode) must still refetch the season on
        // screen, or its watched checkmarks stay as they were (#186).
        val seasonId = EpisodeListState.seasonToLoad(_state.value.selectedSeasonId, season?.id) ?: return
        _state.update { it.copy(selectedSeasonId = seasonId) }
        loadEpisodesForSeason(item.id, seasonId, generation)
    }

    /**
     * The season page (#195): the season's episodes, plus its series' Status
     * and rating for the info row. The season is the "selected season", so
     * marking it and downloading it reuse the series page's paths.
     */
    private suspend fun loadSeasonContent(item: BaseItemDto) {
        val generation = loadGeneration
        val seriesId = item.seriesId ?: return
        _state.update { it.copy(selectedSeasonId = item.id) }
        loadEpisodesForSeason(seriesId, item.id, generation)
        // A failure here only means no badge or rating; nothing else depends on it.
        val series = runCatchingCancellable { client.getItem(seriesId) }.getOrNull()
        if (generation != loadGeneration) return
        _state.update { it.copy(seriesStatus = series?.status, seriesOfficialRating = series?.officialRating) }
    }

    private suspend fun loadEpisodeContent(item: BaseItemDto) {
        val seriesId = item.seriesId ?: return
        val series = runCatchingCancellable { client.getItem(seriesId) }.getOrNull()
        val seasons = runCatchingCancellable { client.getSeasons(seriesId) }.getOrNull()
        _state.update {
            it.copy(
                seasons = seasons ?: it.seasons,
                seriesCommunityRating = series?.communityRating,
                seriesCriticRating = series?.criticRating,
                seriesStatus = series?.status,
                selectedSeasonId = item.seasonId,
            )
        }
        item.seasonId?.let { loadEpisodesForSeason(seriesId, it, loadGeneration) }
    }

    /**
     * Rebuilds detail from the local download store when the server is
     * unreachable (Swift loadOfflineSeriesContent). Returns false when nothing is
     * downloaded for this id, letting the caller surface the load error.
     */
    private suspend fun loadOffline(): Boolean {
        val all = ownDownloads()
        val entity = all.firstOrNull { it.itemId == itemId }

        if (entity != null && entity.downloadItemType == ItemType.EPISODE) {
            val item = OfflineReconstruction.asBaseItemDto(entity)
            _state.update { it.copy(item = item, isLoading = false, hasProgress = item.progressPercent > 0) }
            loadOfflineSeries(entity.seriesId ?: itemId, entity.seriesName, entity.seasonNumber)
            return true
        }
        if (entity != null) {
            // Movie (or other single downloadable item).
            val item = OfflineReconstruction.asBaseItemDto(entity)
            _state.update { it.copy(item = item, isLoading = false, hasProgress = item.progressPercent > 0) }
            return true
        }

        // itemId is a series id: reconstruct from its downloaded episodes.
        val episodes = OfflineReconstruction.episodesForSeries(all, itemId, null)
        if (episodes.isEmpty()) return false
        val seriesName = episodes.first().seriesName ?: ""
        _state.update { it.copy(item = BaseItemDto(id = itemId, name = seriesName, type = ItemType.SERIES), isLoading = false) }
        loadOfflineSeries(itemId, seriesName, null)
        return true
    }

    private fun loadOfflineSeries(
        seriesId: String,
        seriesName: String?,
        selectedSeasonNumber: Int?,
    ) {
        val all = ownDownloads()
        val episodes = OfflineReconstruction.episodesForSeries(all, seriesId, seriesName)
        val seasons = OfflineReconstruction.syntheticSeasons(episodes, seriesId)
        val seasonNumber = selectedSeasonNumber ?: seasons.firstOrNull()?.indexNumber
        val seasonEpisodes = episodes.filter { it.seasonNumber == seasonNumber }.map { OfflineReconstruction.asBaseItemDto(it) }

        // Next-up for an offline series page (there is no server Next Up): the first
        // downloaded episode with saved local progress, else the first episode. So
        // Play/Resume works offline instead of no-op'ing (M4 loose end).
        val nextEntity = episodes.firstOrNull { it.localPositionTicks > 0 } ?: episodes.firstOrNull()
        val next = nextEntity?.let { OfflineReconstruction.asBaseItemDto(it) }

        val seasonId = seasonNumber?.let { n -> "${OfflineReconstruction.SEASON_ID_PREFIX}$n" }
        _state.update {
            it.copy(
                seasons = seasons,
                selectedSeasonId = seasonId,
                episodes = seasonEpisodes,
                episodesSeasonId = seasonId,
                nextEpisode = next,
            )
        }
    }

    /**
     * This page's server's downloads (and unstamped ones, which predate
     * server keys). With no server known, all of them.
     */
    private fun ownDownloads(): List<DownloadedItemEntity> {
        val all = downloads.value
        val server = serverId ?: return all
        return all.filter { it.serverId == server || it.serverId == DownloadKey.UNKNOWN_SERVER }
    }

    private fun why(
        error: Throwable?,
        @StringRes what: Int,
    ) = failed(ServerFailure.of(error), uiText(what))

    /** The content error's Try Again: the seasons if there are none, else the selected season. */
    fun retryContent() {
        val selected = _state.value.selectedSeasonId
        if (_state.value.seasons.isEmpty() || selected == null) {
            reload()
        } else {
            selectSeason(selected)
        }
    }

    fun selectSeason(seasonId: String) {
        val item = _state.value.item ?: return
        _state.update { it.copy(selectedSeasonId = seasonId) }
        if (seasonId.startsWith(OfflineReconstruction.SEASON_ID_PREFIX)) {
            val num = seasonId.removePrefix(OfflineReconstruction.SEASON_ID_PREFIX).toIntOrNull()
            val seriesId = if (item.type == ItemType.SERIES) item.id else item.seriesId ?: return
            val eps =
                OfflineReconstruction
                    .episodesForSeries(ownDownloads(), seriesId, item.seriesName ?: item.name)
                    .filter { it.seasonNumber == num }
                    .map { OfflineReconstruction.asBaseItemDto(it) }
            _state.update { it.copy(episodes = eps, episodesSeasonId = seasonId) }
            return
        }
        val seriesId = if (item.type == ItemType.SERIES) item.id else item.seriesId ?: return
        // Cancel the previous season's fetch. Without this, tapping season 5 then
        // season 2 on a slow link let whichever response landed last win, so the
        // header read "Season 2" while the list showed season 5's episodes.
        episodesJob?.cancel()
        val generation = loadGeneration
        episodesJob = viewModelScope.launch { loadEpisodesForSeason(seriesId, seasonId, generation) }
    }

    private suspend fun loadEpisodesForSeason(
        seriesId: String,
        seasonId: String,
        generation: Int,
    ) {
        _state.update { it.copy(isLoadingEpisodes = true) }
        val answer = runCatchingCancellable { client.getEpisodes(seriesId = seriesId, seasonId = seasonId) }
        val episodes = answer.getOrNull()
        // A full reload while this was in flight owns the state now.
        if (generation != loadGeneration) return
        if (episodes == null) {
            val why = why(answer.exceptionOrNull(), R.string.detail_episodes_load_failed)
            // Not an empty season. A failed refresh of the season on screen
            // keeps its list; another season's list must not stay under this
            // season's tab, so that one empties.
            val keep = _state.value.episodesSeasonId == seasonId
            _state.update {
                it.copy(
                    episodes = if (keep) it.episodes else emptyList(),
                    isLoadingEpisodes = false,
                    contentError = if (keep && it.episodes.isNotEmpty()) it.contentError else why,
                )
            }
            return
        }
        _state.update { it.copy(episodes = episodes, episodesSeasonId = seasonId, isLoadingEpisodes = false, contentError = null) }
    }

    /** Optimistic watched toggle. Port of toggleWatched. */
    fun toggleWatched() {
        val item = _state.value.item ?: return
        val newState = !_state.value.isWatched
        val hadProgress = _state.value.hasProgress
        val tap = watchedToggle.tapped()
        _state.update {
            it.copy(
                isWatched = newState,
                hasProgress = if (newState) false else it.hasProgress,
                // The episode's own row in "More Episodes" below (#186).
                episodes = EpisodeListState.withPlayed(it.episodes, item.id, newState),
            )
        }
        viewModelScope.launch {
            val failure =
                runCatchingCancellable {
                    if (newState) client.markPlayed(item.id) else client.markUnplayed(item.id)
                }.exceptionOrNull()
            val ok = failure == null
            if (!watchedToggle.finished(tap)) return@launch
            // Written on success too, for the episode rows: a list asked for
            // before the tap can land after it, with the state from before.
            val now = if (ok) newState else !newState
            _state.update {
                it.copy(
                    isWatched = now,
                    // A refused "watched" gives the Resume button back.
                    hasProgress = if (ok) it.hasProgress && !newState else hadProgress,
                    episodes = EpisodeListState.withPlayed(it.episodes, item.id, now),
                )
            }
            if (failure !=
                null
            ) {
                sayFailed(if (newState) R.string.detail_mark_watched_failed else R.string.detail_mark_unwatched_failed, failure)
            }
        }
    }

    /**
     * Marks every episode of [seasonId] played or unplayed with one server call
     * (sashimi-roku#137), then refreshes what depends on it: the series' own
     * watched flag, the season list, the Next Up / Play target and, if it is still
     * the one on screen, the season's episode list. Idempotent server-side.
     */
    fun setSeasonPlayed(
        seasonId: String,
        played: Boolean,
    ) {
        val item = _state.value.item ?: return
        val seriesId = if (item.type == ItemType.SERIES) item.id else item.seriesId ?: return
        viewModelScope.launch {
            runCatchingCancellable {
                if (played) client.markPlayed(seasonId) else client.markUnplayed(seasonId)
            }.onFailure {
                sayFailed(if (played) R.string.detail_mark_season_watched_failed else R.string.detail_mark_season_unwatched_failed, it)
                return@launch
            }
            refreshAfterSeasonChange(item.id, seriesId)
        }
    }

    private suspend fun refreshAfterSeasonChange(
        itemId: String,
        seriesId: String,
    ) {
        val generation = loadGeneration
        val watchedMark = watchedToggle.mark()
        val fresh = runCatchingCancellable { client.getItem(itemId) }.getOrNull()
        val seasons = runCatchingCancellable { client.getSeasons(seriesId) }.getOrNull()
        // A season page plays from its own episode list, not the series' Next Up.
        val next = if (_state.value.isSeason) null else NextEpisodeLookup.find(client, seriesId)
        if (generation != loadGeneration) return
        // As in load(): the viewer may have marked the page itself meanwhile.
        val watchedFrom = fresh?.takeUnless { watchedToggle.changedSince(watchedMark) }
        _state.update {
            it.copy(
                item = fresh ?: it.item,
                isWatched = watchedFrom?.userData?.played ?: it.isWatched,
                hasProgress = watchedFrom?.let { f -> f.progressPercent > 0 } ?: it.hasProgress,
                seasons = seasons ?: it.seasons,
                nextEpisode = next,
            )
        }
        // Reload whichever season is selected now (the user may have switched).
        val selected = _state.value.selectedSeasonId ?: return
        episodesJob?.cancel()
        episodesJob = viewModelScope.launch { loadEpisodesForSeason(seriesId, selected, generation) }
    }

    /** Favorite toggle (from the overflow menu). */
    fun toggleFavorite() {
        val item = _state.value.item ?: return
        val makeFavorite = item.userData?.isFavorite != true
        viewModelScope.launch {
            runCatchingCancellable {
                client.requireJellyfin().run { if (makeFavorite) markFavorite(item.id) else removeFavorite(item.id) }
            }.onFailure {
                // The heart did not change; say why, or the tap looks ignored.
                sayFailed(if (makeFavorite) R.string.detail_add_favorite_failed else R.string.detail_remove_favorite_failed, it)
                return@launch
            }
            runCatchingCancellable { client.getItem(item.id) }.getOrNull()?.let { fresh ->
                _state.update { it.copy(item = fresh) }
            }
        }
    }

    /**
     * The item id to hand the player when Play/Resume is tapped: for a series the
     * resolved next-up episode, for a season its next unwatched one, otherwise
     * this item.
     */
    fun playTargetId(): String? = _state.value.let { DetailActions.playTargetId(it.item, it.nextEpisode, it.episodes) }

    /**
     * What Play starts. The page may not know yet, and never does for a show with
     * nothing left to watch, so this then asks the server: a finished show or
     * season starts over. Null, with an error to show, when that finds nothing.
     */
    suspend fun playTarget(): ItemContextActions.PlayTarget? {
        playTargetId()?.let { return ItemContextActions.PlayTarget(it, fromBeginning = false) }
        val item = _state.value.item ?: return null
        return ItemContextActions.playTarget(client, item) { say(it.words) }
    }

    private fun say(error: UiText) = _state.update { it.copy(error = error) }

    private fun sayFailed(
        @StringRes what: Int,
        failure: Throwable,
    ) = say(ServerFailure.of(failure).after(what))

    /** First local trailer item id for the Trailer button. Null, with an error to show, when there is none. */
    suspend fun firstLocalTrailerId(): String? =
        runCatchingCancellable { client.getLocalTrailers(itemId).firstOrNull()?.id }
            .onSuccess { if (it == null) say(uiText(R.string.detail_trailer_gone)) }
            .onFailure { sayFailed(R.string.detail_play_trailer_failed, it) }
            .getOrNull()

    /** Re-fetch after returning from the player so progress/watched state refreshes. */
    fun reload() = load()

    private val resumeGate = ResumeRefreshGate()

    /** Every RESUME of the screen but the first refreshes it. */
    fun onScreenResumed() {
        if (resumeGate.onResume()) reload()
    }

    /**
     * What a bulk download chooses from, fetched now (#186): the selected
     * season for a season action, every season for a series action. Null when
     * the server call fails.
     */
    suspend fun bulkCandidates(action: BulkDownloadAction): List<BaseItemDto>? {
        val item = _state.value.item ?: return null
        val seriesId = if (item.type == ItemType.SERIES) item.id else item.seriesId ?: return null
        return runCatchingCancellable {
            BulkDownloadSource.episodes(client, action, seriesId, _state.value.selectedSeasonId)
        }.getOrNull()
    }

    /** Shuffle: a random episode of this series (navigates to its detail). Null, with an error to show, when there is none. */
    suspend fun randomEpisode(): BaseItemDto? {
        val item = _state.value.item ?: return null
        val seriesId = if (item.type == ItemType.SERIES) item.id else item.seriesId ?: return null
        return runCatchingCancellable { client.getRandomItem(seriesId, listOf(ItemType.EPISODE)) }
            .onSuccess { if (it == null) say(uiText(R.string.common_nothing_to_shuffle)) }
            .onFailure { sayFailed(R.string.common_start_shuffle_failed, it) }
            .getOrNull()
    }

    fun refreshMetadata() {
        val item = _state.value.item ?: return
        viewModelScope.launch {
            runCatchingCancellable { client.requireJellyfin().refreshMetadata(item.id) }.onFailure {
                sayFailed(R.string.detail_refresh_metadata_failed, it)
                return@launch
            }
            delay(ItemContextActions.METADATA_REFRESH_WAIT_MS)
            runCatchingCancellable { client.getItem(item.id) }.getOrNull()?.let { fresh ->
                _state.update { it.copy(item = fresh) }
            }
        }
    }

    fun deleteItem() {
        val item = _state.value.item ?: return
        viewModelScope.launch {
            runCatchingCancellable { client.requireJellyfin().deleteItem(item.id) }
                .onSuccess { _state.update { it.copy(deleted = true) } }
                .onFailure { sayFailed(R.string.detail_delete_failed, it) }
        }
    }

    fun consumeError() = _state.update { it.copy(error = null) }

    class Factory(
        private val itemId: String,
        private val client: MediaServerClient = ServiceLocator.client,
        /** The pinned server, else the active one: whose downloads the offline fallback may use. */
        private val serverId: String? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            DetailViewModel(client, ServiceLocator.downloadManager.downloads, itemId, serverId) as T
    }
}
