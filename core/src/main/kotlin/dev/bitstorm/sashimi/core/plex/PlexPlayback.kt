package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.model.PlaybackInfoResponse
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.SubtitleCodecs
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** What a Plex stream is really made of, from the server's decision. */
data class PlexPlayDetails(
    val itemId: String,
    val isDirectPlay: Boolean,
    /** The picture is encoded anew, so its pieces come at the encoder's speed and say little of the link. */
    val reencodesVideo: Boolean,
    val reencodesAudio: Boolean,
    /** An HDR film comes out in SDR. */
    val losesHdr: Boolean,
    val container: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val audioChannels: Int?,
    val width: Int?,
    val height: Int?,
    /** Bits a second. */
    val bitrate: Int?,
)

/**
 * Playing: Plex's decision, the file itself or a conversion over HLS, subtitles, and the end
 * of a conversion.
 *
 * **The conversion's timeline.** Its playlist always covers the whole title, from zero, so the
 * player seeks to the resume point on either kind of stream. No `offset` is sent, as on the
 * Apple and Roku apps, which seek the same way. That is unlike Jellyfin, whose converted
 * stream starts at the resume point.
 */
internal class PlexPlayback(
    private val server: PlexServer,
) {
    private class Chosen(
        val source: MediaSourceInfo,
        val media: PlexMedia,
        val mediaIndex: Int,
        val partIndex: Int,
        val part: PlexPart,
    )

    class Request(
        val itemId: String,
        val profile: DeviceProfile,
        /** Bits a second. */
        val cap: Int,
        val audioStreamIndex: Int?,
        val subtitleStreamIndex: Int?,
        val forceDirectPlay: Boolean,
        val forceTranscode: Boolean,
        val mediaSourceId: String?,
        val allowVideoStreamCopy: Boolean,
    )

    /** By play session, until it stops. */
    private val plays = ConcurrentHashMap<String, PlexPlayDetails>()

    /** The subtitle each file had before one was stored for burning in, to put back. */
    private val replacedSubtitles = ConcurrentHashMap<String, Int>()

    fun details(playSessionId: String): PlexPlayDetails? = plays[playSessionId]

    fun ended(playSessionId: String) {
        plays.remove(playSessionId)
    }

    /** What the files are, without asking for a decision. */
    suspend fun sources(itemId: String): PlaybackInfoResponse = PlaybackInfoResponse(PlexTranslator.mediaSources(server.metadata(itemId)))

    suspend fun negotiate(request: Request): PlaybackInfoResponse {
        val metadata = server.metadata(request.itemId)
        // A show or a season has nothing of its own to play.
        if (metadata.type in CONTAINER_TYPES) throw PlexError.Unsupported
        val chosen = choose(metadata, request.mediaSourceId) ?: throw PlexError.HttpStatus(NOT_FOUND)
        val streams = chosen.source.mediaStreams.orEmpty()

        val wanted =
            request.subtitleStreamIndex?.takeIf { it >= 0 }?.let { index ->
                streams.firstOrNull { it.type == "Subtitle" && it.index == index }
            }
        // A subtitle that is a file of its own is fetched apart, and the stream doesn't change for it.
        val inStream = wanted?.takeIf { needsStream(it) }
        val subtitle = inStream?.takeIf { storeSubtitle(chosen.part, it) }
        if (inStream == null) restoreSubtitle(chosen.part)
        val burns = subtitle != null && isBurnedIn(subtitle)
        val isSegmented = subtitle != null && !burns

        val video = streams.firstOrNull { it.type == "Video" }
        val audioIndex = request.audioStreamIndex?.takeIf { index -> streams.any { it.type == "Audio" && it.index == index } }
        val audio = streams.firstOrNull { it.type == "Audio" && it.index == (audioIndex ?: chosen.source.defaultAudioStreamIndex) }
        val profile = PlexClientProfile(request.profile)
        val playsVideo = video == null || profile.playsVideo(video)
        val fitsCap = (chosen.source.bitrate ?: 0) <= request.cap

        val mayDirectPlay = !request.forceTranscode && subtitle == null
        val forced = request.forceDirectPlay && mayDirectPlay
        val asksDirectPlay = forced || (mayDirectPlay && fitsCap && profile.playsFile(chosen.source.container, video, audio))
        val mayCopyVideo = request.allowVideoStreamCopy && playsVideo
        val keepsHevc = video?.codec == "hevc" && mayCopyVideo && fitsCap && !burns && profile.takesHevcInTranscode

        val session = UUID.randomUUID().toString()
        val query =
            buildList {
                add("path" to PlexServer.metadataPath(request.itemId))
                add("mediaIndex" to "${chosen.mediaIndex}")
                add("partIndex" to "${chosen.partIndex}")
                add("protocol" to "hls")
                add("directPlay" to asksDirectPlay.asFlag())
                add("directStream" to (mayCopyVideo || forced).asFlag())
                add("directStreamAudio" to "1")
                add("fastSeek" to "1")
                add("copyts" to "1")
                // Plex turns 5.1 folded down to stereo about 8 dB down unless told otherwise.
                add("audioBoost" to "200")
                add("session" to session)
                add("location" to if (PlexAddress.isLocal(server.baseUrl)) "lan" else "wan")
                if (!forced) {
                    add("maxVideoBitrate" to "${request.cap / 1000}")
                    PlexClientProfile.maxWidth(request.profile)?.let { add("videoResolution" to PlexClientProfile.videoResolution(it)) }
                }
                // For this stream only, never stored on the account: the player also asks for
                // the language set in this app this way, and the account is every Plex app's.
                audioIndex?.let { add("audioStreamID" to "$it") }
                subtitle?.index?.let { add("subtitleStreamID" to "$it") }
                add(
                    "subtitles" to
                        when {
                            burns -> "burn"
                            isSegmented -> "segmented"
                            else -> "none"
                        },
                )
                add("X-Plex-Client-Profile-Extra" to profile.extra(keepsHevc, isSegmented))
                // The player can't send headers, and Plex wants to know who asks for the playlist.
                add(PlexIdentity.CLIENT_IDENTIFIER to server.http.identity.clientIdentifier)
                add(
                    "X-Plex-Product" to
                        server.http.identity.headers
                            .getValue("X-Plex-Product"),
                )
                add("X-Plex-Platform" to PlexIdentity.PLATFORM)
                add(SESSION to session)
            }

        val decision = decide(query, session)
        val isDirectPlay = asksDirectPlay && decision.part?.decision == "directplay"
        val details = details(request.itemId, decision, chosen, isDirectPlay)
        plays[session] = details

        val source =
            chosen.source.copy(
                supportsDirectPlay = isDirectPlay,
                supportsDirectStream = false,
                transcodingUrl = if (isDirectPlay) null else "$TRANSCODE/start.m3u8?" + PlexHttp.encodedQuery(query),
                defaultAudioStreamIndex = audio?.index,
                transcodeReasons = if (isDirectPlay) null else reasons(details, burns, fitsCap, playsVideo),
            )
        return PlaybackInfoResponse(listOf(source), playSessionId = session)
    }

    /** The version asked for, or the first; a title's own id, which Jellyfin's main version has, is none here. */
    private fun choose(
        metadata: PlexMetadata,
        mediaSourceId: String?,
    ): Chosen? {
        val all =
            metadata.media.flatMapIndexed { mediaIndex, media ->
                media.parts.mapIndexedNotNull { partIndex, part ->
                    PlexTranslator.mediaSource(media, part)?.let { Chosen(it, media, mediaIndex, partIndex, part) }
                }
            }
        return all.firstOrNull { it.source.id == mediaSourceId } ?: all.firstOrNull()
    }

    // The decision

    /**
     * Asks Plex what it will do. When it won't, for instance because playing away from home
     * takes a pass, that comes as a code outside 1000 to 1999 or in a 4xx, with words for the
     * viewer. Asked once: the answer wouldn't change.
     */
    private suspend fun decide(
        query: List<Pair<String, String>>,
        session: String,
    ): PlexDecision {
        val reply = server.send("$TRANSCODE/decision", query, headers = mapOf(SESSION to session))
        val decision = runCatchingCancellable { PlexJson.decision(reply.text) }.getOrNull()
        val text = decision?.generalText?.takeIf { it.isNotBlank() }
        if (reply.code in REFUSALS && text != null) throw PlexError.PlaybackRefused(text)
        server.succeeded(reply)
        val code = (decision ?: throw PlexError.Decoding).generalCode
        if (code != null && code !in PLAYS) throw PlexError.PlaybackRefused(text ?: "Plex won't play this title (decision $code).")
        return decision
    }

    private fun details(
        itemId: String,
        decision: PlexDecision,
        chosen: Chosen,
        isDirectPlay: Boolean,
    ): PlexPlayDetails {
        val media = decision.media.takeIf { !isDirectPlay } ?: chosen.media
        val streams = (if (isDirectPlay) chosen.part else decision.part)?.streams.orEmpty()
        val video = streams.firstOrNull { it.isVideo }
        val audio = PlexTranslator.defaultAudio(streams)
        val reencodesVideo = !isDirectPlay && (video?.decision ?: decision.part?.decision) == TRANSCODED
        val sourceVideo = chosen.part.streams.firstOrNull { it.isVideo }
        return PlexPlayDetails(
            itemId = itemId,
            isDirectPlay = isDirectPlay,
            reencodesVideo = reencodesVideo,
            reencodesAudio = !isDirectPlay && audio?.decision == TRANSCODED,
            losesHdr = reencodesVideo && sourceVideo != null && isHdr(sourceVideo) && !(video != null && isHdr(video)),
            container = media.container,
            videoCodec = PlexTranslator.codec(video?.codec ?: media.videoCodec),
            audioCodec = PlexTranslator.codec(audio?.codec ?: media.audioCodec),
            audioChannels = audio?.channels,
            width = video?.width ?: media.width,
            height = video?.height ?: media.height,
            bitrate = media.bitrate?.let { it * 1000 },
        )
    }

    private fun isHdr(video: PlexStream): Boolean = PlexTranslator.stream(video).videoRange == "HDR"

    /** Why it is converted, in Jellyfin's words, which the player reads. Plex says it in a sentence only. */
    private fun reasons(
        details: PlexPlayDetails,
        burns: Boolean,
        fitsCap: Boolean,
        playsVideo: Boolean,
    ): List<String> =
        buildList {
            if (details.reencodesVideo) {
                when {
                    burns -> add("SubtitleCodecNotSupported")
                    fitsCap || !playsVideo -> add("VideoCodecNotSupported")
                }
                if (!fitsCap) add("ContainerBitrateExceedsLimit")
            }
            if (details.reencodesAudio) add("AudioCodecNotSupported")
            if (isEmpty()) add("ContainerNotSupported")
        }

    // Subtitles

    /** Styled ones inside the file, and pictures. Text is shown by the player. */
    private fun isBurnedIn(subtitle: MediaStream): Boolean =
        !SubtitleCodecs.isText(subtitle.codec) || (subtitle.isExternal != true && subtitle.codec in STYLED)

    /** Plex hands out a subtitle that is a file. One inside the video's file comes with the stream or not at all. */
    private fun needsStream(subtitle: MediaStream): Boolean = subtitle.isExternal != true || !SubtitleCodecs.isText(subtitle.codec)

    /**
     * Plex puts the account's stored subtitle into a stream, so the wanted one is stored first.
     * Somebody on a shared server may not be allowed to; then the film plays without.
     */
    private suspend fun storeSubtitle(
        part: PlexPart,
        subtitle: MediaStream,
    ): Boolean {
        val id = part.id ?: return false
        val index = subtitle.index ?: return false
        val before = part.streams.firstOrNull { it.isSubtitle && it.selected == true }?.id ?: 0
        if (!store(id, "subtitleStreamID" to "$index")) return false
        replacedSubtitles.putIfAbsent(id, before)
        return true
    }

    private suspend fun restoreSubtitle(part: PlexPart) {
        val before = replacedSubtitles.remove(part.id ?: return) ?: return
        store(part.id, "subtitleStreamID" to "$before")
    }

    /** False when the server refused. */
    private suspend fun store(
        partId: String,
        vararg picks: Pair<String, String>,
    ): Boolean = server.send("/library/parts/$partId", picks.toList(), method = "PUT").isSuccessful

    /**
     * Remembers tracks somebody picked, on their account, as Plex's own apps do. Only for a
     * pick made by hand: never a track this app chose by its language setting.
     */
    suspend fun storePicks(
        mediaSourceId: String,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ): Boolean {
        val picks =
            listOfNotNull(
                audioStreamIndex?.let { "audioStreamID" to "$it" },
                // 0 is "none"; the player says that with a negative index.
                subtitleStreamIndex?.let { "subtitleStreamID" to "${it.coerceAtLeast(0)}" },
            )
        if (picks.isEmpty() || mediaSourceId.any { !it.isLetterOrDigit() }) return false
        replacedSubtitles.remove(mediaSourceId)
        return store(mediaSourceId, *picks.toTypedArray())
    }

    /** A text subtitle's own file, when the last lookup named one. */
    private fun subtitleFile(
        index: Int,
        mediaSourceId: String?,
    ): PlexStream? {
        val files = server.parts[mediaSourceId.orEmpty()]?.let(::listOf) ?: server.parts.values.toList()
        return files
            .firstNotNullOfOrNull { file -> file.streams.firstOrNull { it.isSubtitle && it.id == index } }
            ?.takeIf { it.key?.startsWith("/") == true && SubtitleCodecs.isText(it.codec) }
    }

    fun subtitleUrl(
        index: Int,
        mediaSourceId: String?,
    ): String? = subtitleFile(index, mediaSourceId)?.key?.let(server::urlWithToken)

    /** Null for a subtitle inside the video's file, which Plex doesn't hand out, and on any failure. */
    suspend fun subtitleVtt(
        itemId: String,
        index: Int,
        mediaSourceId: String?,
    ): ByteArray? =
        runCatchingCancellable {
            val file =
                subtitleFile(index, mediaSourceId) ?: server.metadata(itemId).let { subtitleFile(index, mediaSourceId) }
            val key = file?.key ?: return null
            val reply = server.succeeded(server.send(key))
            PlexSubtitles.toVtt(reply.bytes, file.codec)?.encodeToByteArray()
        }.getOrNull()

    // The stream

    fun fileUrl(
        mediaSourceId: String,
        container: String?,
    ): String? {
        if (mediaSourceId.any { !it.isLetterOrDigit() }) return null
        val file = server.parts[mediaSourceId]?.key ?: "/library/parts/$mediaSourceId/0/file.${container ?: "mkv"}"
        return server.urlWithToken(file)
    }

    /** Plex answers 404 when the conversion is gone already, as it is after the stopped report. */
    suspend fun stop(playSessionId: String) {
        ended(playSessionId)
        val reply = server.send("$TRANSCODE/stop", listOf("session" to playSessionId))
        if (reply.code != NOT_FOUND) server.succeeded(reply)
    }

    companion object {
        const val TRANSCODE = "/video/:/transcode/universal"
        const val SESSION = "X-Plex-Session-Identifier"
        private const val TRANSCODED = "transcode"
        private const val NOT_FOUND = 404
        private val REFUSALS = 400..499
        private val PLAYS = 1000..1999
        private val STYLED = setOf("ass", "ssa")
        private val CONTAINER_TYPES = setOf("show", "season", "collection", "playlist")

        private fun Boolean.asFlag() = if (this) "1" else "0"
    }
}
