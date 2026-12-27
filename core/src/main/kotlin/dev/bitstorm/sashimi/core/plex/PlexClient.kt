package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.PlaybackInfoResponse
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.random.Random

/**
 * One Plex Media Server, answering what [dev.bitstorm.sashimi.core.network.JellyfinClient]
 * answers for a Jellyfin one: the same names, parameters and models. It stays with one server
 * and one account for good; only its address and its token may change ([repoint], [refresh]).
 *
 * The server's token goes in a header, to that server alone. The addresses made for the player,
 * which can't send one, have it in the query: [buildURL], [getPlaybackURL], [subtitleStreamUrl]
 * and [themeAudioStreamUrl]. Never log those. Errors are [PlexError]s and never have an address
 * or a token in them.
 */
class PlexClient(
    /** The server's id, which stays the same when its address changes. */
    val machineIdentifier: String,
    /** Whose token it is. */
    val accountUuid: String,
    baseUrl: String,
    token: String,
    identity: PlexIdentity,
    http: OkHttpClient? = null,
    random: Random = Random.Default,
    now: () -> Long = { System.nanoTime() / 1_000_000 },
    retryDelaysMillis: List<Long> = listOf(500, 1_000),
    /** Whether any saved server is at a host. */
    private val isSavedServer: (host: String) -> Boolean = { false },
    storedSubtitles: PlexStoredSubtitles? = null,
    /** Whether the person has a Plex Pass, which downloads need. Throws a [PlexError] when it can't be asked. */
    plexPass: suspend () -> PlexPass = { PlexPass.UNKNOWN },
) : MediaServerClient {
    private val server =
        PlexServer(machineIdentifier, baseUrl, token, PlexHttp(identity, http ?: PlexHttp.defaultClient), retryDelaysMillis)
    private val browse = PlexBrowse(server, random)
    private val playback = PlexPlayback(server, now, storedSubtitles ?: PlexStoredSubtitles(accountUuid, store = null))
    private val progress = PlexProgress(server, now)
    private val bandwidth = PlexBandwidth(server)

    /** What a download needs to know and to fetch. */
    internal val downloads = PlexDownloads(server, plexPass, now, playback::storedByThisApp)

    private val pictureMark = PlexArtwork.mark(accountUuid)

    override val kind get() = ServerKind.PLEX

    override val jellyfin: JellyfinClient? get() = null

    override val currentServerUrl: String? get() = server.baseUrl

    override val currentUserId: String? get() = accountUuid

    override val isConfigured: Boolean get() = true

    /** What is kept on this device for this person on this server goes by this: a Plex server's address changes. */
    override val storageKey: String? get() = storageKey(machineIdentifier, accountUuid)

    /** The server is at home, whatever its address looks like: see [PlexAddress]. */
    override val isLocalServer: Boolean get() = PlexAddress.isLocal(server.baseUrl)

    /** Zero on a converted stream is the title's own beginning, as in the file itself. */
    override val conversionStartsAtResume get() = false

    override val extractsSubtitles get() = false

    /** For the image loader: see [addPlexPictures]. */
    val credential = PlexCredential(server, pictureMark)

    internal val token: String get() = server.token

    /** Called when the server doesn't answer or refuses its token, before the error is thrown. */
    fun setOnFailure(handler: (suspend (PlexClientFailure) -> Unit)?) {
        server.onFailure = handler
    }

    private fun isServer(host: String): Boolean = isSavedServer(host) || server.isAt(host)

    /** The same server at another of its addresses. */
    fun repoint(baseUrl: String) = server.repoint(baseUrl)

    /** The device is on another network: see [PlexServer.forgetWhoIsThere]. */
    fun networkChanged() = server.forgetWhoIsThere()

    /** Puts back the subtitles that were stored for streams that are over, should any be left; see [PlexPutBackStore]. */
    suspend fun putBackSubtitles() = playback.putBackSubtitles()

    /** plex.tv gave out a new token for this server. */
    fun refresh(token: String) = server.refresh(token)

    // Home and libraries

    override suspend fun getUserViews(): List<JellyfinLibrary> = browse.libraries()

    override suspend fun getResumeItems(limit: Int): List<BaseItemDto> = browse.resume(limit)

    /** Null: the home screen makes the row itself, out of [getResumeItems] and [getNextUp]. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    override suspend fun getContinueWatching(limit: Int): List<BaseItemDto>? = null

    /** Only there for a row Plex orders by itself. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    override suspend fun getRecentlyPlayedEpisodes(limit: Int): List<BaseItemDto> = emptyList()

    override suspend fun getNextUp(
        limit: Int,
        seriesId: String?,
    ): List<BaseItemDto> = browse.nextUp(limit, seriesId)

    override suspend fun getLatestMedia(
        parentId: String?,
        limit: Int,
        includeWatched: Boolean,
        collectionType: String?,
        isYouTubeLibrary: Boolean,
        groupItems: Boolean,
    ): List<BaseItemDto> =
        browse.latest(
            parentId = parentId,
            limit = limit,
            includeWatched = includeWatched,
            asEpisodes = collectionType == "tvshows" && (isYouTubeLibrary || (!groupItems && !includeWatched)),
        )

    /**
     * [ids] alone reads those titles. [nameLessThan] answers with a count only, as the letters
     * beside a library ask it to. Plex has no favourites here, no list of what is half watched in a library and no
     * people's pages: asked for those it throws [PlexError.Unsupported], rather than answer
     * with everything.
     */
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
    ): ItemsResponse {
        if (isFavorite != null || isResumable != null || personIds != null) throw PlexError.Unsupported
        if (ids != null) return browse.byIds(ids)
        val query = PlexBrowse.Query(parentId, includeTypes, sortBy, sortOrder, isPlayed, genres)
        if (nameLessThan != null) {
            if (limit != 0) throw PlexError.Unsupported
            return ItemsResponse(emptyList(), browse.countBefore(nameLessThan, query))
        }
        return browse.list(query, startIndex, limit)
    }

    override suspend fun getItemIds(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String,
        isPlayed: Boolean?,
        isFavorite: Boolean?,
        genres: List<String>?,
    ): List<String> {
        if (isFavorite != null) throw PlexError.Unsupported
        return browse.ids(PlexBrowse.Query(parentId, includeTypes, sortBy, sortOrder, isPlayed, genres))
    }

    override suspend fun getGenres(
        parentId: String,
        includeTypes: List<ItemType>?,
    ): List<String> = browse.genres(parentId, includeTypes)

    override suspend fun search(
        query: String,
        limit: Int,
    ): List<BaseItemDto> = browse.search(query, limit)

    override suspend fun getRandomItem(
        parentId: String,
        includeTypes: List<ItemType>,
    ): BaseItemDto? = browse.random(parentId, includeTypes)

    // A title

    override suspend fun getItem(itemId: String): BaseItemDto = browse.item(itemId)

    override suspend fun getSimilarItems(
        itemId: String,
        limit: Int,
    ): List<BaseItemDto> = browse.similar(itemId, limit)

    override suspend fun getSeasons(seriesId: String): List<BaseItemDto> = browse.seasons(seriesId)

    override suspend fun getEpisodes(
        seriesId: String,
        seasonId: String?,
    ): List<BaseItemDto> = browse.episodes(seriesId, seasonId)

    override suspend fun getItemAncestors(itemId: String): List<BaseItemDto> = browse.ancestors(itemId)

    override suspend fun getLocalTrailers(itemId: String): List<BaseItemDto> = browse.trailers(itemId)

    /** What [themeAudioStreamUrl] takes; on Plex the theme's path. */
    override suspend fun getThemeSongItemId(itemId: String): String? = browse.themePath(itemId)

    /** Has the token in it: never log it. */
    override fun themeAudioStreamUrl(themeItemId: String): String? = server.urlWithToken(themeItemId)

    // What somebody has watched

    override suspend fun markPlayed(itemId: String) = progress.markPlayed(itemId)

    override suspend fun markUnplayed(itemId: String) = progress.markUnplayed(itemId)

    override suspend fun setPlaybackPosition(
        itemId: String,
        positionTicks: Long,
    ) = progress.setPosition(itemId, positionTicks)

    /** False: it is hidden on this device only. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    override suspend fun hideFromContinueWatching(episodeId: String): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    override suspend fun unhideFromContinueWatching(episodeId: String) = Unit

    // Playback

    /** What the title's files hold. Starts nothing. */
    override suspend fun getPlaybackInfo(itemId: String): PlaybackInfoResponse = playback.sources(itemId)

    /**
     * Asks Plex how it will play a title. [startTimeTicks] is not used: a converted stream
     * always spans the whole title, and the player seeks ([conversionStartsAtResume]).
     * [subtitleStreamIndex] is for a subtitle that has to come with the stream; one in a file
     * of its own is fetched with [fetchSubtitleVtt].
     */
    @Suppress("UNUSED_PARAMETER")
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
    ): PlaybackInfoResponse =
        playback.negotiate(
            PlexPlayback.Request(
                itemId = itemId,
                profile = deviceProfile,
                cap = maxStreamingBitrate,
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                forceDirectPlay = forceDirectPlay,
                forceTranscode = forceTranscode,
                mediaSourceId = mediaSourceId,
                allowVideoStreamCopy = allowVideoStreamCopy,
            ),
        )

    /** What the stream of [playSessionId] is made of, until it stops. */
    override fun playDetails(playSessionId: String): PlexPlayDetails? = playback.details(playSessionId)

    /**
     * Remembers tracks picked by hand on the Plex account, as Plex's own apps do. Never for
     * one this app chose. A negative subtitle is none. False when the server refused.
     */
    override suspend fun storeTrackPicks(
        mediaSourceId: String,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ): Boolean = playback.storePicks(mediaSourceId, audioStreamIndex, subtitleStreamIndex)

    override suspend fun measureBandwidth(): Int? = bandwidth.measure()

    /** A subtitle that is a file of its own, as WebVTT. Null for one inside the video's file: it only comes with a stream. */
    override suspend fun fetchSubtitleVtt(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): ByteArray? = playback.subtitleVtt(itemId, subtitleStreamIndex, mediaSourceId)

    /** The subtitle's file as it is, SRT for instance, once a lookup has named it. Has the token in it: never log it. */
    @Suppress("UNUSED_PARAMETER")
    override fun subtitleStreamUrl(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): String? = playback.subtitleUrl(subtitleStreamIndex, mediaSourceId)

    /** The file itself. Has the token in it: never log it. */
    @Suppress("UNUSED_PARAMETER")
    override fun getPlaybackURL(
        itemId: String,
        mediaSourceId: String,
        container: String?,
    ): String? = playback.fileUrl(mediaSourceId, container)

    /** For a `transcodingUrl`. Has the token in it: never log it. */
    override fun buildURL(path: String): String? = server.urlWithToken(path)

    /** Over plain http it waits until the server has said who it is at that address, as the app's own requests do. */
    override fun awaitAddress(url: String) {
        val asked = url.toHttpUrlOrNull()?.takeIf { !it.isHttps && it.queryParameter(PlexHttp.TOKEN) != null } ?: return
        val address = awaitBlocking { server.address() }.toHttpUrlOrNull()
        if (address == null || !PlexHttp.sameOrigin(address, asked)) throw IOException("The Plex server has moved")
    }

    override suspend fun stopActiveEncoding(playSessionId: String) = playback.stop(playSessionId)

    override suspend fun dropPlayback(playSessionId: String) = playback.ended(playSessionId)

    @Suppress("UNUSED_PARAMETER")
    override suspend fun reportPlaybackStart(
        itemId: String,
        positionTicks: Long,
        playSessionId: String?,
        playMethod: String,
    ) {
        playSessionId?.let(playback::begun)
        progress.started(itemId, positionTicks, playSessionId)
    }

    override suspend fun reportPlaybackProgress(
        itemId: String,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String?,
    ) {
        playSessionId?.let(playback::begun)
        progress.progressed(itemId, positionTicks, isPaused, playSessionId)
    }

    /** Also makes sure that the play was counted, or the position kept: Plex doesn't always. */
    override suspend fun reportPlaybackStopped(
        itemId: String,
        positionTicks: Long,
        playSessionId: String?,
    ) {
        try {
            progress.stopped(itemId, positionTicks, playSessionId)
        } finally {
            playSessionId?.let { playback.ended(it) }
        }
    }

    override suspend fun getMediaSegments(itemId: String): List<MediaSegmentDto> = PlexTranslator.segments(server.metadata(itemId).markers)

    // Pictures

    /** No token in it: the image loader needs [addPlexPictures]. */
    override fun imageURL(
        itemId: String,
        imageType: String,
        maxWidth: Int,
        tag: String?,
    ): String? = PlexArtwork.url(server.baseUrl, itemId, imageType, maxWidth, tag, pictureMark, ::isServer)

    override fun imageURL(
        ref: ImageRef,
        maxWidth: Int,
    ): String? = imageURL(ref.itemId, ref.type, maxWidth, ref.tag)

    @Suppress("UNUSED_PARAMETER")
    override fun personImageURL(
        personId: String,
        maxWidth: Int,
        tag: String?,
    ): String? = PlexArtwork.externalUrl(tag, ::isServer)

    /** The scrubbing picture for a "sheet" of one ([BaseItemDto.trickplay]). As [imageURL], without a token. */
    override fun trickplayTileURL(
        mediaSourceId: String,
        sheetIndex: Int,
    ): String? {
        if (sheetIndex < 0) return null
        val moment = sheetIndex.toLong() * PlexTranslator.PICTURE_INTERVAL_MS
        return PlexArtwork.scrubbingUrl(server.baseUrl, mediaSourceId, moment, pictureMark)
    }

    companion object {
        internal fun storageKey(
            machineIdentifier: String,
            accountUuid: String,
        ): String = JellyfinAccount("plex:$machineIdentifier", accountUuid).key
    }
}
