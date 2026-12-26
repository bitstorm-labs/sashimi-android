package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.PlaybackInfoResponse
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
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
 *
 * Nothing in the app uses this yet.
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
) {
    private val server = PlexServer(baseUrl, token, PlexHttp(identity, http ?: PlexHttp.defaultClient), retryDelaysMillis)
    private val browse = PlexBrowse(server, random)
    private val playback = PlexPlayback(server, now)
    private val progress = PlexProgress(server, now)
    private val bandwidth = PlexBandwidth(server)

    private val pictureMark = PlexArtwork.mark(accountUuid)

    val currentServerUrl: String? get() = server.baseUrl

    val currentUserId: String? get() = accountUuid

    val isConfigured: Boolean get() = true

    /** What is kept on this device for this person on this server goes by this: a Plex server's address changes. */
    val storageKey: String? get() = "plex:$machineIdentifier|$accountUuid"

    /** The server is at home, whatever its address looks like: see [PlexAddress]. */
    val isLocalServer: Boolean get() = PlexAddress.isLocal(server.baseUrl)

    /** For the image loader: see [PlexImageAuthInterceptor]. */
    val credential: PlexCredential? get() = server.baseUrl.toHttpUrlOrNull()?.let { PlexCredential(it, server.token, pictureMark) }

    /** Called when the server doesn't answer or refuses its token, before the error is thrown. */
    fun setOnFailure(handler: (suspend (PlexClientFailure) -> Unit)?) {
        server.onFailure = handler
    }

    /** The same server at another of its addresses. */
    fun repoint(baseUrl: String) = server.repoint(baseUrl)

    /** plex.tv gave out a new token for this server. */
    fun refresh(token: String) = server.refresh(token)

    // Home and libraries

    suspend fun getUserViews(): List<JellyfinLibrary> = browse.libraries()

    suspend fun getResumeItems(limit: Int = 20): List<BaseItemDto> = browse.resume(limit)

    /** Null: the home screen makes the row itself, out of [getResumeItems] and [getNextUp]. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    suspend fun getContinueWatching(limit: Int = 20): List<BaseItemDto>? = null

    /** Only there for a row Plex orders by itself. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    suspend fun getRecentlyPlayedEpisodes(limit: Int = 100): List<BaseItemDto> = emptyList()

    suspend fun getNextUp(
        limit: Int = 50,
        seriesId: String? = null,
    ): List<BaseItemDto> = browse.nextUp(limit, seriesId)

    suspend fun getLatestMedia(
        parentId: String? = null,
        limit: Int = 16,
        includeWatched: Boolean = false,
        collectionType: String? = null,
        isYouTubeLibrary: Boolean = false,
        groupItems: Boolean = true,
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
    suspend fun getItems(
        parentId: String? = null,
        includeTypes: List<ItemType>? = null,
        sortBy: String = "SortName",
        sortOrder: String = "Ascending",
        limit: Int = 100,
        startIndex: Int = 0,
        isPlayed: Boolean? = null,
        isFavorite: Boolean? = null,
        isResumable: Boolean? = null,
        personIds: String? = null,
        genres: List<String>? = null,
        ids: List<String>? = null,
        nameLessThan: String? = null,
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

    suspend fun getItemIds(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String = "Ascending",
        isPlayed: Boolean? = null,
        isFavorite: Boolean? = null,
        genres: List<String>? = null,
    ): List<String> {
        if (isFavorite != null) throw PlexError.Unsupported
        return browse.ids(PlexBrowse.Query(parentId, includeTypes, sortBy, sortOrder, isPlayed, genres))
    }

    suspend fun getGenres(
        parentId: String,
        includeTypes: List<ItemType>?,
    ): List<String> = browse.genres(parentId, includeTypes)

    suspend fun search(
        query: String,
        limit: Int = 50,
    ): List<BaseItemDto> = browse.search(query, limit)

    suspend fun getRandomItem(
        parentId: String,
        includeTypes: List<ItemType>,
    ): BaseItemDto? = browse.random(parentId, includeTypes)

    // A title

    suspend fun getItem(itemId: String): BaseItemDto = browse.item(itemId)

    suspend fun getSimilarItems(
        itemId: String,
        limit: Int = 12,
    ): List<BaseItemDto> = browse.similar(itemId, limit)

    suspend fun getSeasons(seriesId: String): List<BaseItemDto> = browse.seasons(seriesId)

    suspend fun getEpisodes(
        seriesId: String,
        seasonId: String? = null,
    ): List<BaseItemDto> = browse.episodes(seriesId, seasonId)

    suspend fun getItemAncestors(itemId: String): List<BaseItemDto> = browse.ancestors(itemId)

    suspend fun getLocalTrailers(itemId: String): List<BaseItemDto> = browse.trailers(itemId)

    /** What [themeAudioStreamUrl] takes; on Plex the theme's path. */
    suspend fun getThemeSongItemId(itemId: String): String? = browse.themePath(itemId)

    /** Has the token in it: never log it. */
    fun themeAudioStreamUrl(themeItemId: String): String? = server.urlWithToken(themeItemId)

    // What somebody has watched

    suspend fun markPlayed(itemId: String) = progress.markPlayed(itemId)

    suspend fun markUnplayed(itemId: String) = progress.markUnplayed(itemId)

    suspend fun setPlaybackPosition(
        itemId: String,
        positionTicks: Long,
    ) = progress.setPosition(itemId, positionTicks)

    /** False: it is hidden on this device only. */
    @Suppress("UNUSED_PARAMETER", "FunctionOnlyReturningConstant")
    suspend fun hideFromContinueWatching(episodeId: String): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    suspend fun unhideFromContinueWatching(episodeId: String) = Unit

    // Playback

    /** What the title's files hold. Starts nothing. */
    suspend fun getPlaybackInfo(itemId: String): PlaybackInfoResponse = playback.sources(itemId)

    /**
     * Asks Plex how it will play a title. [startTimeTicks] is not used: a converted stream
     * always spans the whole title, and the player seeks ([CONVERSION_STARTS_AT_RESUME]).
     * [subtitleStreamIndex] is for a subtitle that has to come with the stream; one in a file
     * of its own is fetched with [fetchSubtitleVtt].
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun postPlaybackInfo(
        itemId: String,
        deviceProfile: DeviceProfile,
        maxStreamingBitrate: Int,
        startTimeTicks: Long? = null,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
        forceDirectPlay: Boolean = false,
        forceTranscode: Boolean = false,
        mediaSourceId: String = itemId,
        allowVideoStreamCopy: Boolean = true,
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
    fun playDetails(playSessionId: String): PlexPlayDetails? = playback.details(playSessionId)

    /**
     * Remembers tracks picked by hand on the Plex account, as Plex's own apps do. Never for
     * one this app chose. A negative subtitle is none. False when the server refused.
     */
    suspend fun storeTrackPicks(
        mediaSourceId: String,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
    ): Boolean = playback.storePicks(mediaSourceId, audioStreamIndex, subtitleStreamIndex)

    suspend fun measureBandwidth(): Int? = bandwidth.measure()

    /** A subtitle that is a file of its own, as WebVTT. Null for one inside the video's file: it only comes with a stream. */
    suspend fun fetchSubtitleVtt(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): ByteArray? = playback.subtitleVtt(itemId, subtitleStreamIndex, mediaSourceId)

    /** The subtitle's file as it is, SRT for instance, once a lookup has named it. Has the token in it: never log it. */
    @Suppress("UNUSED_PARAMETER")
    fun subtitleStreamUrl(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String? = null,
    ): String? = playback.subtitleUrl(subtitleStreamIndex, mediaSourceId)

    /** The file itself. Has the token in it: never log it. */
    @Suppress("UNUSED_PARAMETER")
    fun getPlaybackURL(
        itemId: String,
        mediaSourceId: String,
        container: String? = null,
    ): String? = playback.fileUrl(mediaSourceId, container)

    /** For a `transcodingUrl`. Has the token in it: never log it. */
    fun buildURL(path: String): String? = server.urlWithToken(path)

    suspend fun stopActiveEncoding(playSessionId: String) = playback.stop(playSessionId)

    @Suppress("UNUSED_PARAMETER")
    suspend fun reportPlaybackStart(
        itemId: String,
        positionTicks: Long = 0,
        playSessionId: String? = null,
        playMethod: String = "DirectStream",
    ) {
        playSessionId?.let(playback::begun)
        progress.started(itemId, positionTicks, playSessionId)
    }

    suspend fun reportPlaybackProgress(
        itemId: String,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String? = null,
    ) {
        playSessionId?.let(playback::begun)
        progress.progressed(itemId, positionTicks, isPaused, playSessionId)
    }

    /** Also makes sure that the play was counted, or the position kept: Plex doesn't always. */
    suspend fun reportPlaybackStopped(
        itemId: String,
        positionTicks: Long,
        playSessionId: String? = null,
    ) {
        try {
            progress.stopped(itemId, positionTicks, playSessionId)
        } finally {
            playSessionId?.let { playback.ended(it) }
        }
    }

    suspend fun getMediaSegments(itemId: String): List<MediaSegmentDto> = PlexTranslator.segments(server.metadata(itemId).markers)

    // Pictures

    /** No token in it: the image loader needs [PlexImageAuthInterceptor]. */
    fun imageURL(
        itemId: String,
        imageType: String = "Primary",
        maxWidth: Int = 400,
        tag: String? = null,
    ): String? = PlexArtwork.url(server.baseUrl, itemId, imageType, maxWidth, tag, pictureMark)

    fun imageURL(
        ref: ImageRef,
        maxWidth: Int,
    ): String? = imageURL(ref.itemId, ref.type, maxWidth, ref.tag)

    @Suppress("UNUSED_PARAMETER")
    fun personImageURL(
        personId: String,
        maxWidth: Int = 150,
        tag: String? = null,
    ): String? = PlexArtwork.externalUrl(tag)

    /** The scrubbing picture for a "sheet" of one ([BaseItemDto.trickplay]). As [imageURL], without a token. */
    fun trickplayTileURL(
        mediaSourceId: String,
        sheetIndex: Int,
    ): String? {
        if (sheetIndex < 0) return null
        val moment = sheetIndex.toLong() * PlexTranslator.PICTURE_INTERVAL_MS
        return PlexArtwork.scrubbingUrl(server.baseUrl, mediaSourceId, moment, pictureMark)
    }

    companion object {
        /**
         * False: zero on a converted stream is the title's own beginning, as on the file
         * itself. [dev.bitstorm.sashimi.core.playback.ResumeTimeline] says otherwise, for Jellyfin.
         */
        const val CONVERSION_STARTS_AT_RESUME = false
    }
}
