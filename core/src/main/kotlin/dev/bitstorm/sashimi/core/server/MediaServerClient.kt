package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.PlaybackInfoResponse
import dev.bitstorm.sashimi.core.network.Connection
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.ResumeTimeline
import dev.bitstorm.sashimi.core.playback.ServerLocality
import dev.bitstorm.sashimi.core.plex.PlexPlayDetails
import dev.bitstorm.sashimi.core.session.ServerConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** Whether the server makes the picture and the sound of a video into something else for the person signed in. */
data class ConversionRights(
    val video: Boolean = true,
    val audio: Boolean = true,
)

/**
 * What the screens and the services they share ask of a server, whatever it runs. The models are
 * Jellyfin's; another kind of server is translated into them.
 *
 * Something only Jellyfin has isn't here: it takes a [JellyfinClient], or asks for [jellyfin], which
 * another kind of server doesn't have.
 */
interface MediaServerClient {
    val kind: ServerKind

    val capabilities: ServerCapabilities get() = ServerCapabilities.of(kind)

    /** For what only Jellyfin has: this server's own client, or null when it is another kind. */
    val jellyfin: JellyfinClient?

    val currentServerUrl: String?

    val currentUserId: String?

    /** There is a server and somebody signed in to it. */
    val isConfigured: Boolean

    /** The server is on this network, so nothing has to be measured before playing at full quality. */
    val isLocalServer: Boolean get() = ServerLocality.isLocal(currentServerUrl)

    /**
     * What belongs to this person on this server is stored under this. For a server whose address
     * changes while it stays the same one, it has to be something else than the address:
     * the key of its saved entry's [ServerConfig.account].
     */
    val storageKey: String?
        get() {
            val server = currentServerUrl ?: return null
            val user = currentUserId ?: return null
            return "$server|$user"
        }

    /** For requests made outside this client; null when there is no server or no token, or it can't be done that way. */
    fun connection(): Connection? = null

    // MARK: - Staying with one server. A client made for one server for good has nothing to do here.

    /**
     * For work that goes on after its page was left: launched with this, its
     * requests are made for whoever is signed in now, or not at all. Once
     * somebody else is, or nobody, the next one ends the work, quietly. The same
     * person signing in again is nobody else: it goes on, with their new token.
     */
    fun forThisSession(): CoroutineContext = EmptyCoroutineContext

    /** [forThisSession] for part of a coroutine. One that has a session already stays with it. */
    suspend fun <T> inThisSession(work: suspend () -> T): T = work()

    /**
     * Before writing down what an answer held: ends the work, quietly, if
     * somebody else has signed in since it began ([forThisSession]).
     */
    suspend fun checkSession() = Unit

    /**
     * This client as it is now, staying that way when this one is moved to another
     * server: for steps that belong together, like a stream, its reports and the end of its encode.
     */
    fun pinned(): MediaServerClient = this

    /**
     * [pinned], but only to the person: when they sign in again it goes on with their newer token. For
     * what lasts long enough to see that happen, like a player.
     */
    fun forThisAccount(): MediaServerClient = pinned()

    /** Signed in to [server], as the person it was saved for. */
    fun isOn(server: ServerConfig): Boolean =
        when {
            kind != server.kind -> false
            kind == ServerKind.PLEX -> storageKey.equals(server.account.key, ignoreCase = true)
            else -> currentUserId == server.userId && currentServerUrl?.toHttpUrlOrNull() == server.url.toHttpUrlOrNull()
        }

    // MARK: - Home and libraries

    suspend fun getUserViews(): List<JellyfinLibrary>

    suspend fun getResumeItems(limit: Int = 20): List<BaseItemDto>

    /** The row as the server itself ranks it, or null when it doesn't: the caller then builds it. */
    suspend fun getContinueWatching(limit: Int = 20): List<BaseItemDto>?

    suspend fun getRecentlyPlayedEpisodes(limit: Int = 100): List<BaseItemDto>

    suspend fun getNextUp(
        limit: Int = 50,
        seriesId: String? = null,
    ): List<BaseItemDto>

    suspend fun getLatestMedia(
        parentId: String? = null,
        limit: Int = 16,
        includeWatched: Boolean = false,
        collectionType: String? = null,
        isYouTubeLibrary: Boolean = false,
        /** Only without [includeWatched]: false lists new episodes themselves, not the series they belong to. */
        groupItems: Boolean = true,
    ): List<BaseItemDto>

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
    ): ItemsResponse

    suspend fun getItemIds(
        parentId: String?,
        includeTypes: List<ItemType>?,
        sortBy: String,
        sortOrder: String = "Ascending",
        isPlayed: Boolean? = null,
        isFavorite: Boolean? = null,
        genres: List<String>? = null,
    ): List<String>

    suspend fun getGenres(
        parentId: String,
        includeTypes: List<ItemType>?,
    ): List<String>

    suspend fun search(
        query: String,
        limit: Int = 50,
    ): List<BaseItemDto>

    suspend fun getRandomItem(
        parentId: String,
        includeTypes: List<ItemType>,
    ): BaseItemDto?

    // MARK: - A title

    suspend fun getItem(itemId: String): BaseItemDto

    suspend fun getSimilarItems(
        itemId: String,
        limit: Int = 12,
    ): List<BaseItemDto>

    suspend fun getSeasons(seriesId: String): List<BaseItemDto>

    suspend fun getEpisodes(
        seriesId: String,
        seasonId: String? = null,
    ): List<BaseItemDto>

    suspend fun getItemAncestors(itemId: String): List<BaseItemDto>

    suspend fun getLocalTrailers(itemId: String): List<BaseItemDto>

    /** What to give [themeAudioStreamUrl], or null when the title has no theme. */
    suspend fun getThemeSongItemId(itemId: String): String?

    fun themeAudioStreamUrl(themeItemId: String): String?

    // MARK: - What somebody has watched

    suspend fun markPlayed(itemId: String)

    suspend fun markUnplayed(itemId: String)

    suspend fun setPlaybackPosition(
        itemId: String,
        positionTicks: Long,
    )

    /** False when the server can't hide it; it is then only hidden on this device. */
    suspend fun hideFromContinueWatching(episodeId: String): Boolean

    suspend fun unhideFromContinueWatching(episodeId: String)

    // MARK: - Playback

    /** What the title's file holds. Starts nothing. */
    suspend fun getPlaybackInfo(itemId: String): PlaybackInfoResponse

    suspend fun postPlaybackInfo(
        itemId: String,
        deviceProfile: DeviceProfile,
        maxStreamingBitrate: Int,
        startTimeTicks: Long? = null,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
        forceDirectPlay: Boolean = false,
        forceTranscode: Boolean = false,
        /** The media source to negotiate; defaults to the item's primary one (its own id). */
        mediaSourceId: String = itemId,
        /** False makes a forced transcode really re-encode the video instead of remuxing it untouched. */
        allowVideoStreamCopy: Boolean = true,
    ): PlaybackInfoResponse

    /**
     * True if zero on a converted stream were where it was asked to start: see [ResumeTimeline]. It isn't on
     * either kind of server: the HLS playlist covers the whole title, and the player seeks.
     */
    val conversionStartsAtResume: Boolean get() = false

    /**
     * A text subtitle inside the video's file can be had by itself ([fetchSubtitleVtt]). Without it, it
     * comes with the stream or not at all.
     */
    val extractsSubtitles: Boolean get() = true

    /**
     * What the server converts for this person. Jellyfin names a stream for somebody who may not have the video
     * converted as well, with the picture as it is in the file. Plex says it with each stream: see [playDetails].
     */
    suspend fun conversionRights(): ConversionRights = ConversionRights()

    /** The path of a converted stream for a TV, which may stop at a playlist that names pictures to scrub by. */
    fun withoutScrubPictures(path: String): String = path

    /** What the stream of [playSessionId] is really made of, when the server says so. */
    fun playDetails(playSessionId: String): PlexPlayDetails? = null

    /**
     * Remembers tracks picked by hand with the account on the server, where its own apps do that. A negative subtitle is
     * none. False when nothing was remembered.
     */
    suspend fun storeTrackPicks(
        mediaSourceId: String,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int? = null,
    ): Boolean = false

    /** Bits per second to this server, or null when it wasn't measured. */
    suspend fun measureBandwidth(): Int?

    suspend fun fetchSubtitleVtt(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): ByteArray?

    fun subtitleStreamUrl(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String? = null,
    ): String?

    fun getPlaybackURL(
        itemId: String,
        mediaSourceId: String,
        container: String? = null,
    ): String?

    /** A path the server has answered with, on its own address. */
    fun buildURL(path: String): String?

    /**
     * For a player about to fetch [url], one of the addresses from here with a sign-in in it. Returns once it may;
     * throws an [IOException] when the server isn't there any more, and a new address has to be asked for. Not for
     * the main thread.
     */
    fun awaitAddress(url: String) = Unit

    suspend fun stopActiveEncoding(playSessionId: String)

    /** A playback that was negotiated and won't be used: another took its place before it began. Jellyfin keeps nothing for one. */
    suspend fun dropPlayback(playSessionId: String) = Unit

    suspend fun reportPlaybackStart(
        itemId: String,
        positionTicks: Long = 0,
        playSessionId: String? = null,
        playMethod: String = "DirectStream",
    )

    suspend fun reportPlaybackProgress(
        itemId: String,
        positionTicks: Long,
        isPaused: Boolean,
        playSessionId: String? = null,
    )

    suspend fun reportPlaybackStopped(
        itemId: String,
        positionTicks: Long,
        playSessionId: String? = null,
    )

    suspend fun getMediaSegments(itemId: String): List<MediaSegmentDto>

    // MARK: - Pictures

    /** Pass the server's image [tag] whenever it is known: the image cache is keyed by address. */
    fun imageURL(
        itemId: String,
        imageType: String = "Primary",
        maxWidth: Int = 400,
        tag: String? = null,
    ): String?

    fun imageURL(
        ref: ImageRef,
        maxWidth: Int,
    ): String?

    fun personImageURL(
        personId: String,
        maxWidth: Int = 150,
        tag: String? = null,
    ): String?

    /**
     * A sheet of scrubbing pictures for the image loader, which needs nothing else to fetch it. Null where that takes a
     * request of its own ([connection]).
     */
    fun trickplayTileURL(
        mediaSourceId: String,
        sheetIndex: Int,
    ): String? = null
}

/** For a change only Jellyfin has, asked for where another kind of server doesn't offer it. */
fun MediaServerClient.requireJellyfin(): JellyfinClient = jellyfin ?: throw JellyfinError.NotConfigured
