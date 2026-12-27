package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Makes the client for a saved Plex server. */
fun interface PlexClientFactory {
    /**
     * [onTokenRefused] hears the token the server refuses, once it is sure to be the token's fault. Null for
     * a client of a server that isn't the active one: nobody is signed out over that.
     */
    fun create(
        server: ServerConfig,
        credential: Credential,
        onTokenRefused: ((token: String) -> Unit)?,
    ): MediaServerClient
}

/** How the session moves the app to a Plex server and away from it. */
interface PlexSwitch {
    /** False where the app can't talk to Plex: its entries are kept, and not opened. */
    val isSupported: Boolean

    fun activatePlex(
        server: ServerConfig,
        credential: Credential,
        onTokenRefused: (token: String) -> Unit,
    )

    /** Back to Jellyfin's client, whoever that is signed in as. */
    fun leavePlex()
}

/**
 * The active server's client: one object for as long as the app runs, which screens and services
 * hold, and which hands each call to the server that is active when it is made.
 *
 * With Jellyfin that is always the same [JellyfinClient], which the session points at another
 * account on a switch, and which has its own rules for work that began before one. With Plex it is a
 * client made for that server. The two are never both signed in: Jellyfin's forgets its account
 * while a Plex server is active, so a request of its that was still being tried again ends there.
 */
class ActiveServerClient(
    private val jellyfinClient: JellyfinClient,
    private val plexClients: PlexClientFactory? = null,
) : MediaServerClient,
    PlexSwitch {
    private class Plex(
        val serverId: String,
        val client: MediaServerClient,
    )

    @Volatile private var plex: Plex? = null

    private val client: MediaServerClient get() = plex.client

    private val Plex?.client: MediaServerClient get() = this?.client ?: jellyfinClient

    override val isSupported get() = plexClients != null

    override fun activatePlex(
        server: ServerConfig,
        credential: Credential,
        onTokenRefused: (token: String) -> Unit,
    ) {
        val factory = checkNotNull(plexClients) { "No client for Plex" }
        plex = Plex(server.id, factory.create(server, credential, onTokenRefused))
    }

    override fun leavePlex() {
        plex = null
    }

    /**
     * Which server work began on, by the entry and not by its client: the same one signed in to again
     * has another client, and is still the same. Null for Jellyfin, whose client tells its accounts apart itself.
     */
    private class Session(
        val owner: ActiveServerClient,
        val plexId: String?,
    ) : AbstractCoroutineContextElement(Session) {
        companion object Key : CoroutineContext.Key<Session>

        fun checkIsOn(plex: Plex?) {
            if (plex?.serverId != plexId) throw SessionOver()
        }
    }

    private suspend fun session() = currentCoroutineContext()[Session]?.takeIf { it.owner === this }

    override fun forThisSession(): CoroutineContext = plex.let { Session(this, it?.serverId) + it.client.forThisSession() }

    override suspend fun <T> inThisSession(work: suspend () -> T): T {
        val now = plex
        val session = session() ?: Session(this, now?.serverId)
        session.checkIsOn(now)
        return withContext(session) { now.client.inThisSession(work) }
    }

    override suspend fun checkSession() {
        val now = plex
        session()?.checkIsOn(now)
        now.client.checkSession()
    }

    /** An answer, good or bad, is nothing to somebody whose server isn't the active one any more. */
    private suspend fun <T> ask(call: suspend (MediaServerClient) -> T): T {
        val session = session()
        val now = plex
        session?.checkIsOn(now)
        val answer =
            try {
                call(now.client)
            } catch (e: Exception) {
                session?.checkIsOn(plex)
                throw e
            }
        session?.checkIsOn(plex)
        return answer
    }

    override fun pinned() = client.pinned()

    override fun forThisAccount() = client.forThisAccount()

    /** Asked of one client: this may move on between two questions. */
    override fun isOn(server: ServerConfig) = client.isOn(server)

    override val kind get() = client.kind

    override val capabilities get() = client.capabilities

    override val jellyfin get() = client.jellyfin

    override val currentServerUrl get() = client.currentServerUrl

    override val currentUserId get() = client.currentUserId

    override val isConfigured get() = client.isConfigured

    override val isLocalServer get() = client.isLocalServer

    override val conversionStartsAtResume get() = client.conversionStartsAtResume

    override val extractsSubtitles get() = client.extractsSubtitles

    override suspend fun conversionRights() = ask { it.conversionRights() }

    override fun withoutScrubPictures(path: String) = client.withoutScrubPictures(path)

    override fun playDetails(playSessionId: String) = client.playDetails(playSessionId)

    override suspend fun storeTrackPicks(
        mediaSourceId: String,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ) = ask { it.storeTrackPicks(mediaSourceId, audioStreamIndex, subtitleStreamIndex) }

    override fun trickplayTileURL(
        mediaSourceId: String,
        sheetIndex: Int,
    ) = client.trickplayTileURL(mediaSourceId, sheetIndex)

    override val storageKey get() = client.storageKey

    override fun connection() = client.connection()

    override suspend fun getUserViews() = ask { it.getUserViews() }

    override suspend fun getResumeItems(limit: Int) = ask { it.getResumeItems(limit) }

    override suspend fun getContinueWatching(limit: Int) = ask { it.getContinueWatching(limit) }

    override suspend fun getRecentlyPlayedEpisodes(limit: Int) = ask { it.getRecentlyPlayedEpisodes(limit) }

    override suspend fun getNextUp(
        limit: Int,
        seriesId: String?,
    ) = ask { it.getNextUp(limit, seriesId) }

    override suspend fun getLatestMedia(
        parentId: String?,
        limit: Int,
        includeWatched: Boolean,
        collectionType: String?,
        isYouTubeLibrary: Boolean,
        groupItems: Boolean,
    ) = ask { it.getLatestMedia(parentId, limit, includeWatched, collectionType, isYouTubeLibrary, groupItems) }

    override suspend fun getItems(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String,
        limit: Int,
        startIndex: Int,
        isPlayed: Boolean?,
        isFavorite: Boolean?,
        isResumable: Boolean?,
        personIds: String?,
        genres: List<String>?,
        ids: List<String>?,
        nameLessThan: String?,
    ) = ask {
        it.getItems(
            parentId,
            includeTypes,
            sortBy,
            sortOrder,
            limit,
            startIndex,
            isPlayed,
            isFavorite,
            isResumable,
            personIds,
            genres,
            ids,
            nameLessThan,
        )
    }

    override suspend fun getItemIds(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String,
        isPlayed: Boolean?,
        isFavorite: Boolean?,
        genres: List<String>?,
    ) = ask { it.getItemIds(parentId, includeTypes, sortBy, sortOrder, isPlayed, isFavorite, genres) }

    override suspend fun getGenres(
        parentId: String,
        includeTypes: List<ItemType>?,
    ) = ask { it.getGenres(parentId, includeTypes) }

    override suspend fun search(
        query: String,
        limit: Int,
    ) = ask { it.search(query, limit) }

    override suspend fun getRandomItem(
        parentId: String,
        includeTypes: List<ItemType>,
    ) = ask { it.getRandomItem(parentId, includeTypes) }

    override suspend fun getItem(itemId: String) = ask { it.getItem(itemId) }

    override suspend fun getSimilarItems(
        itemId: String,
        limit: Int,
    ) = ask { it.getSimilarItems(itemId, limit) }

    override suspend fun getSeasons(seriesId: String) = ask { it.getSeasons(seriesId) }

    override suspend fun getEpisodes(
        seriesId: String,
        seasonId: String?,
    ) = ask { it.getEpisodes(seriesId, seasonId) }

    override suspend fun getItemAncestors(itemId: String) = ask { it.getItemAncestors(itemId) }

    override suspend fun getLocalTrailers(itemId: String) = ask { it.getLocalTrailers(itemId) }

    override suspend fun getThemeSongItemId(itemId: String) = ask { it.getThemeSongItemId(itemId) }

    override fun themeAudioStreamUrl(themeItemId: String) = client.themeAudioStreamUrl(themeItemId)

    override suspend fun markPlayed(itemId: String) = ask { it.markPlayed(itemId) }

    override suspend fun markUnplayed(itemId: String) = ask { it.markUnplayed(itemId) }

    override suspend fun setPlaybackPosition(
        itemId: String,
        positionTicks: Long,
    ) = ask { it.setPlaybackPosition(itemId, positionTicks) }

    override suspend fun hideFromContinueWatching(episodeId: String) = ask { it.hideFromContinueWatching(episodeId) }

    override suspend fun unhideFromContinueWatching(episodeId: String) = ask { it.unhideFromContinueWatching(episodeId) }

    override suspend fun getPlaybackInfo(itemId: String) = ask { it.getPlaybackInfo(itemId) }

    override suspend fun postPlaybackInfo(
        itemId: String,
        deviceProfile: DeviceProfile,
        maxStreamingBitrate: Int,
        startTimeTicks: Long?,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
        forceDirectPlay: Boolean,
        forceTranscode: Boolean,
        mediaSourceId: String,
        allowVideoStreamCopy: Boolean,
    ) = ask {
        it.postPlaybackInfo(
            itemId,
            deviceProfile,
            maxStreamingBitrate,
            startTimeTicks,
            audioStreamIndex,
            subtitleStreamIndex,
            forceDirectPlay,
            forceTranscode,
            mediaSourceId,
            allowVideoStreamCopy,
        )
    }

    override suspend fun measureBandwidth() = ask { it.measureBandwidth() }

    override suspend fun fetchSubtitleVtt(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ) = ask { it.fetchSubtitleVtt(itemId, subtitleStreamIndex, mediaSourceId) }

    override fun subtitleStreamUrl(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ) = client.subtitleStreamUrl(itemId, subtitleStreamIndex, mediaSourceId)

    override fun getPlaybackURL(
        itemId: String,
        mediaSourceId: String,
        container: String?,
    ) = client.getPlaybackURL(itemId, mediaSourceId, container)

    override fun buildURL(path: String) = client.buildURL(path)

    override fun awaitAddress(url: String) = client.awaitAddress(url)

    override suspend fun stopActiveEncoding(playSessionId: String) = ask { it.stopActiveEncoding(playSessionId) }

    override suspend fun dropPlayback(playSessionId: String) = ask { it.dropPlayback(playSessionId) }

    override suspend fun reportPlaybackStart(
        itemId: String,
        positionTicks: Long,
        playSessionId: String?,
        playMethod: String,
    ) = ask { it.reportPlaybackStart(itemId, positionTicks, playSessionId, playMethod) }

    override suspend fun reportPlaybackProgress(
        itemId: String,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String?,
    ) = ask { it.reportPlaybackProgress(itemId, positionTicks, isPaused, playSessionId) }

    override suspend fun reportPlaybackStopped(
        itemId: String,
        positionTicks: Long,
        playSessionId: String?,
    ) = ask { it.reportPlaybackStopped(itemId, positionTicks, playSessionId) }

    override suspend fun getMediaSegments(itemId: String) = ask { it.getMediaSegments(itemId) }

    override fun imageURL(
        itemId: String,
        imageType: String,
        maxWidth: Int,
        tag: String?,
    ) = client.imageURL(itemId, imageType, maxWidth, tag)

    override fun imageURL(
        ref: ImageRef,
        maxWidth: Int,
    ) = client.imageURL(ref, maxWidth)

    override fun personImageURL(
        personId: String,
        maxWidth: Int,
        tag: String?,
    ) = client.personImageURL(personId, maxWidth, tag)
}
