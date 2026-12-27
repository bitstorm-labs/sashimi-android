package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerCaps
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerStream
import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.model.resolutionLabel
import dev.bitstorm.sashimi.core.plex.PlexPlayDetails
import dev.bitstorm.sashimi.core.server.ConversionRights
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * The :core playback negotiation façade. Given an item and the user's playback
 * preferences it builds a [DeviceProfile], POSTs getPlaybackInfo, selects the
 * stream URL (direct play / direct stream / HLS transcode) and returns a
 * [PlaybackSource] of pure DATA — URL, method, session id, resume position, and
 * track lists. No Media3 player object crosses this boundary; the :app layer
 * turns the data into a MediaItem.
 *
 * Port of the Swift PlayerViewModel `setupPlayer` negotiation. The Android port
 * deliberately omits the live /Sessions stream-info poll: [streamInfo] classifies
 * from the negotiation result instead (see its note). Bandwidth comes from
 * [BandwidthMonitor], not a /Sessions probe.
 */
class PlaybackEngine(
    private val client: MediaServerClient,
    private val profileBuilder: DeviceProfileBuilder,
    /** Shared across every engine (and so every server's client); keyed by server URL and link kind ([bandwidthKey]). */
    private val bandwidth: BandwidthMonitor = BandwidthMonitor(),
    /**
     * What playback itself has downloaded at, per server and link kind. Null
     * (tests that predate adaptive Auto) leaves Auto on the probe alone.
     */
    private val throughput: SustainedThroughputStore? = null,
    /** The link playback runs over now. The default trusts the probe, as before adaptive Auto. */
    private val linkKind: () -> LinkKind = { LinkKind.WIRED },
) {
    /** What each encode still running was started with, by play session: another entry may be signed in by its end. */
    private val encodes = ConcurrentHashMap<String, MediaServerClient>()

    /**
     * Negotiate playback for [itemId].
     *
     * @param resumeTicks resume position (100-ns ticks); 0 to start from the top.
     * @param maxBitrate effective cap (null = Auto, see [autoCap]).
     * @param forceDirectPlay global Force Direct Play setting.
     * @param forceTranscode explicit Quality pick, a recovery step, or a
     *   burned-in subtitle (overrides Force Direct Play).
     * @param subtitleStreamIndex the subtitle to burn in, or
     *   [SubtitleDecisions.NO_SERVER_SUBTITLE]. Never null on the wire: a null
     *   lets the server apply its own default and burn in a track the app
     *   shows as "Off".
     * @param preferredAudioLanguage the viewer's audio language, used when
     *   [audioStreamIndex] is null (see [PreferredAudioTrack]).
     */
    suspend fun negotiate(
        itemId: String,
        resumeTicks: Long = 0,
        maxBitrate: Int? = null,
        maxWidth: Int? = null,
        forceDirectPlay: Boolean = false,
        forceTranscode: Boolean = false,
        audioStreamIndex: Int? = null,
        subtitleStreamIndex: Int = SubtitleDecisions.NO_SERVER_SUBTITLE,
        mediaSourceId: String = itemId,
        preferredAudioLanguage: String? = null,
        /** For a title just opened, whose stream indices aren't known yet; [audioStreamIndex] wins. */
        picks: TrackPicks = TrackPicks(),
        /**
         * Which subtitle to show when [picks] name none: one that only comes with the stream is asked for at once.
         * Also gets [PlaybackSource.mayBurnIn] as it is without any.
         */
        defaultSubtitle: (tracks: List<SubtitleTrack>, mayBurnIn: Boolean) -> SubtitleTrack? = { _, _ -> null },
        /**
         * The stream is for a Cast device, which gets this one whatever else is asked for, or [PlaybackError.NotConverted].
         */
        receiver: ReceiverStream? = null,
    ): PlaybackSource {
        // The stream is asked for, addressed and later ended as one entry.
        val asking = client.pinned()
        val rights = if (receiver != null) asking.conversionRights() else ConversionRights()
        if (!rights.video) throw PlaybackError.NotConverted
        val streamingBitrate = (maxBitrate ?: autoCeiling()).let { receiver?.bitrate(it) ?: it }
        var audioIndex = audioStreamIndex
        var subtitleIndex = subtitleStreamIndex
        var transcode = forceTranscode || receiver != null

        val sessions = mutableListOf<String>()

        suspend fun post(width: Int?) =
            post(
                asking,
                itemId,
                mediaSourceId,
                streamingBitrate,
                width,
                resumeTicks,
                forceDirectPlay,
                transcode,
                audioIndex,
                subtitleIndex,
                receiver,
            ).also { (response, _) -> response.playSessionId?.let(sessions::add) }
        var used: String? = null
        try {
            var first = post(maxWidth)
            // The server picks the one audio track a transcode or remux carries.
            // When that is not the preferred language, ask again naming the
            // matching track; like the width retry below, a PlaybackInfo answer
            // starts nothing on the server, so the first one costs nothing to drop.
            // Likewise for what the viewer picked, and an image subtitle the player
            // can't get at has to be burned in, which takes a transcode.
            val answer = first.second

            fun wantedAudio(answer: MediaSourceInfo): Int? {
                val picked = picks.audio?.findIn(audioTracks(answer))?.index
                return when {
                    audioIndex != null -> null
                    picked != null -> PreferredAudioTrack.unlessCarried(answer, picked)
                    else -> PreferredAudioTrack.indexToRequest(answer, preferredAudioLanguage)
                }
            }
            val audio = wantedAudio(answer)
            val tracks = subtitleTracks(answer, asking.extractsSubtitles)
            val burnedIn =
                (picks.subtitle?.findIn(tracks) ?: defaultSubtitle(tracks, mayBurnIn(asking, answer, first.first.playSessionId)))
                    ?.takeUnless { transcode && it.index == subtitleIndex }
                    ?.takeIf {
                        // The TV shows none by itself.
                        (receiver != null && !it.isOff) ||
                            SubtitleDecisions.needsServer(
                                it,
                                streamCarriesEmbedded =
                                    SourceSelector.choose(answer) == SourceChoice.DirectPlay,
                            )
                    }
            if (audio != null || burnedIn != null) {
                audioIndex = audio ?: audioIndex
                if (burnedIn != null) {
                    subtitleIndex = burnedIn.index
                    transcode = true
                }
                first = post(maxWidth)
                // A direct play had every audio track; the transcode it became has one.
                wantedAudio(first.second)?.let {
                    audioIndex = it
                    first = post(maxWidth)
                }
            }
            // Auto's first request carries no width: Jellyfin applies a Width
            // condition to direct play too, and would push a 4K source that fits
            // under the cap down to 1080p. When the answer is a video re-encode,
            // ask again with the width the cap can carry, or the server encodes at
            // the source resolution (a 4K encode at a remote link's few Mbps).
            // PlaybackInfo starts no ffmpeg; the transcode starts when the
            // playlist is fetched, so the first answer costs nothing to discard.
            val (response, source) =
                if (maxBitrate == null && maxWidth == null) {
                    val reencodeWidth =
                        AutoBitrate.reencodeWidth(
                            streamingBitrate,
                            first.second.mediaStreams
                                ?.firstOrNull { it.type == "Video" }
                                ?.width,
                            if (receiver != null) ALWAYS_REENCODED else TranscodeReasons.of(first.second),
                        )
                    if (reencodeWidth != null) {
                        post(reencodeWidth)
                    } else {
                        first
                    }
                } else {
                    first
                }
            if (receiver != null && !isForTv(asking, source, response.playSessionId, audioIndex, rights)) throw PlaybackError.NotConverted
            val stream =
                if (receiver ==
                    null
                ) {
                    source
                } else {
                    source.copy(transcodingUrl = source.transcodingUrl?.let(asking::withoutScrubPictures))
                }
            val built = buildSource(asking, itemId, stream, response.playSessionId, resumeTicks, streamingBitrate)
            used = response.playSessionId
            return if (receiver == null) built else built.copy(appliedSubtitleIndex = built.appliedSubtitleIndex ?: subtitleIndex)
        } finally {
            // Plex holds the subtitle of each stream it has answered for until that ends.
            withContext(NonCancellable) { sessions.filter { it != used }.forEach { asking.dropPlayback(it) } }
        }
    }

    /** What the server answered with is a [ReceiverStream], as far as it can be known before it plays. */
    private fun isForTv(
        asking: MediaServerClient,
        source: MediaSourceInfo,
        playSessionId: String?,
        audioIndex: Int?,
        rights: ConversionRights,
    ): Boolean {
        if (SourceSelector.choose(source) !is SourceChoice.Transcode) return false
        val made = playSessionId?.let(asking::playDetails)
        if (made != null && (!made.reencodesVideo || made.videoCodec != "h264")) return false
        if (rights.audio) return true
        val sounds = source.audioStreams
        val sound = sounds.firstOrNull { it.index == (audioIndex ?: source.defaultAudioStreamIndex) } ?: sounds.firstOrNull() ?: return true
        return sound.codec == "aac" && sound.channels in 1..2
    }

    /** See [PlaybackSource.mayBurnIn]. */
    private fun mayBurnIn(
        asking: MediaServerClient,
        source: MediaSourceInfo,
        playSessionId: String?,
    ): Boolean =
        SourceSelector.choose(source) == SourceChoice.DirectPlay ||
            playSessionId?.let(asking::playDetails)?.reencodesVideo != false

    private suspend fun post(
        asking: MediaServerClient,
        itemId: String,
        mediaSourceId: String,
        bitrate: Int,
        maxWidth: Int?,
        resumeTicks: Long,
        forceDirectPlay: Boolean,
        forceTranscode: Boolean,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int,
        receiver: ReceiverStream?,
    ): Pair<dev.bitstorm.sashimi.core.model.PlaybackInfoResponse, MediaSourceInfo> {
        val response =
            asking.postPlaybackInfo(
                itemId = itemId,
                deviceProfile = receiver?.profile(bitrate, maxWidth) ?: profileBuilder.build(bitrate, maxWidth),
                maxStreamingBitrate = bitrate,
                startTimeTicks = resumeTicks.takeIf { it > 0 },
                audioStreamIndex = audioStreamIndex,
                subtitleStreamIndex = subtitleStreamIndex,
                forceDirectPlay = forceDirectPlay && receiver == null,
                forceTranscode = forceTranscode,
                mediaSourceId = mediaSourceId,
                allowVideoStreamCopy = receiver == null,
            )
        val source = response.mediaSources?.firstOrNull() ?: throw PlaybackError.NoMediaSource
        return response to source
    }

    /**
     * A small transcode of a local trailer for a detail screen's hero, or null
     * when the server offers no transcode for it.
     *
     * Trailers from Trailarr are MKV with VP9 and Opus, so everything is forced
     * through one 1280-wide, 4 Mbps HLS encode with no video stream copy: a
     * copied 4K VP9 stream would be neither small nor reliably decodable as a
     * background layer. The caller ends the encoding with [stopTranscode] when
     * the clip ends.
     */
    suspend fun heroTrailerStream(
        trailerId: String,
        caps: HeroTrailerCaps,
    ): HeroTrailerStream? {
        val asking = client.pinned()
        val response =
            asking.postPlaybackInfo(
                itemId = trailerId,
                deviceProfile = profileBuilder.build(caps.maxBitrate, caps.maxWidth),
                maxStreamingBitrate = caps.maxBitrate,
                subtitleStreamIndex = SubtitleDecisions.NO_SERVER_SUBTITLE,
                forceTranscode = true,
                allowVideoStreamCopy = false,
            )
        val path =
            response.mediaSources
                ?.firstOrNull()
                ?.transcodingUrl
                ?.takeIf { it.isNotEmpty() } ?: return null
        val url = asking.buildURL(path) ?: return null
        response.playSessionId?.let { encodes[it] = asking }
        return HeroTrailerStream(url, response.playSessionId)
    }

    /**
     * The Auto cap for this engine's server: the measured link with headroom,
     * else 100 Mbps on the LAN, 20 Mbps for a remote server, 4 Mbps on a
     * metered link (the Apple client's starting points). A remote server
     * with no measurement waits briefly for the probe ([BandwidthMonitor.PROBE_WAIT_MS])
     * before settling for the conservative default.
     */
    suspend fun autoCap(): Int {
        val metered = linkKind() == LinkKind.METERED
        val server = client.currentServerUrl ?: return AutoBitrate.UNMEASURED_METERED_CAP
        val local = client.isLocalServer
        val measured =
            bandwidth.measureOrWait(bandwidthKey(server), if (local) 0 else BandwidthMonitor.PROBE_WAIT_MS) { client.measureBandwidth() }
        return AutoBitrate.cap(measured, local, metered)
    }

    /**
     * What Auto asks for: [autoCap], lowered on a non-wired link to what the
     * link has sustained during playback (see [AdaptiveAuto.linkCeiling]).
     */
    suspend fun autoCeiling(): Int {
        val cap = autoCap()
        val kind = linkKind()
        return AdaptiveAuto.linkCeiling(cap, kind, throughput?.sustainedBitrate(client.currentServerUrl, kind))
    }

    /** Auto's inputs right now, without waiting for a probe: for the mid-stream upgrade check. */
    fun autoStatus(): AutoStatus {
        val server = client.currentServerUrl
        val kind = linkKind()
        val cap =
            AutoBitrate.cap(
                server?.let { bandwidth.measured(bandwidthKey(it)) },
                client.isLocalServer,
                kind == LinkKind.METERED,
            )
        return AutoStatus(cap = cap, linkKind = kind, sustainedBitrate = throughput?.sustainedBitrate(server, kind))
    }

    /** Remember a reading of what playback downloaded at from this server, over the current link. */
    fun recordThroughput(
        bitsPerSecond: Int,
        bytes: Long,
    ) {
        val server = client.currentServerUrl ?: return
        throughput?.record(server, linkKind(), bitsPerSecond, bytes)
    }

    /** Start measuring this server's link in the background, if nothing fresh is known. */
    fun prewarmBandwidth() {
        val server = client.currentServerUrl ?: return
        bandwidth.refresh(bandwidthKey(server)) { client.measureBandwidth() }
    }

    /**
     * [prewarmBandwidth] ahead of the first Play: when signed in to a server
     * (launch, sign-in, a server switch) and when the network comes back, so
     * the probe has landed by the time a remote title starts. Only for Auto
     * ([autoSelected]) and never on a metered link: the probe downloads up to
     * 16 MB, which isn't worth a viewer's data before they've pressed Play.
     */
    suspend fun prewarmOn(
        identity: kotlinx.coroutines.flow.Flow<String?>,
        online: kotlinx.coroutines.flow.Flow<Boolean>,
        autoSelected: () -> Boolean,
    ) {
        kotlinx.coroutines.flow
            .combine(identity, online) { server, isOnline -> server.takeIf { isOnline } }
            .collect { server ->
                if (server != null && autoSelected() && linkKind() != LinkKind.METERED) prewarmBandwidth()
            }
    }

    /**
     * The bandwidth memory's key: the server AND the link kind. A probe is a
     * fact about one path to the server. Keyed by server alone, an hour-old
     * home Wi-Fi reading (up to 24 Mbps on a wireless link) started the first
     * title after switching to mobile data with no cellular evidence at all;
     * a stall learned on mobile data likewise capped Wi-Fi.
     */
    private fun bandwidthKey(server: String): String = "$server#${linkKind().key}"

    /**
     * A stream at [bitsPerSecond] could not be sustained on this server's link:
     * Auto must not climb back above it on the next title.
     */
    fun noteLinkLimit(bitsPerSecond: Int) {
        val server = client.currentServerUrl ?: return
        bandwidth.limitTo(bandwidthKey(server), bitsPerSecond)
    }

    private fun buildSource(
        asking: MediaServerClient,
        itemId: String,
        source: MediaSourceInfo,
        playSessionId: String?,
        resumeTicks: Long,
        negotiatedCap: Int,
    ): PlaybackSource {
        val (url, method) =
            when (val choice = SourceSelector.choose(source)) {
                is SourceChoice.Transcode ->
                    (asking.buildURL(choice.path) ?: throw PlaybackError.NoStreamUrl) to PlayMethod.TRANSCODE
                is SourceChoice.DirectStream ->
                    (asking.buildURL(choice.path) ?: throw PlaybackError.NoStreamUrl) to PlayMethod.DIRECT_STREAM
                SourceChoice.DirectPlay ->
                    (
                        asking.getPlaybackURL(itemId, source.id, source.container)
                            ?: throw PlaybackError.NoStreamUrl
                    ) to PlayMethod.DIRECT_PLAY
            }

        val isTranscoding = method == PlayMethod.TRANSCODE
        val startsAtResume = isTranscoding && asking.conversionStartsAtResume
        val details = playSessionId?.let(asking::playDetails)
        if (isTranscoding && playSessionId != null) encodes[playSessionId] = asking
        // A transcode bakes StartTimeTicks into its TranscodingUrl, so the stream
        // itself starts at the resume point → player starts at 0. Direct play /
        // stream serve from the top, so the player seeks. So does a Plex conversion.
        // The two halves of the same fact, kept together in ResumeTimeline: a
        // resumed transcode's stream already starts at the resume point, so the
        // player starts at 0 AND callers need that offset back to recover an
        // absolute position. See PlaybackSource.timelineOffsetMs.
        val playerStartMs = ResumeTimeline.playerStartMs(startsAtResume, resumeTicks)
        val timelineOffsetMs = ResumeTimeline.timelineOffsetMs(startsAtResume, resumeTicks)

        return PlaybackSource(
            streamUrl = url,
            playMethod = method,
            mediaSourceId = source.id,
            container = source.container,
            playSessionId = playSessionId,
            playerStartPositionMs = playerStartMs,
            timelineOffsetMs = timelineOffsetMs,
            isTranscoding = isTranscoding,
            streamInfo = details?.takeIf { isTranscoding }?.let(::streamInfo) ?: streamInfo(method, source, url),
            audioTracks = audioTracks(source),
            defaultAudioIndex = source.defaultAudioStreamIndex,
            subtitleTracks = subtitleTracks(source, asking.extractsSubtitles),
            transcodeReasons = TranscodeReasons.of(source).orEmpty().map(::humanTranscodeReason),
            deliveredBitrate =
                details?.bitrate?.takeIf { isTranscoding }
                    ?: deliveredBitrate(method, source, url)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
            negotiatedCap = negotiatedCap,
            sourceBitrate = sourceBitrate(source)?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
            sourceSize = source.size,
            mayBurnIn = mayBurnIn(asking, source, playSessionId),
            appliedSubtitleIndex = details?.appliedSubtitleStreamIndex?.takeIf { isTranscoding },
        )
    }

    /**
     * The same negotiation bound to [other]: a title from a non-active server
     * negotiates, streams, and tears down its transcode on that server. The
     * device profile is the device's, so it is shared, as is the bandwidth memory.
     */
    fun withClient(other: MediaServerClient): PlaybackEngine =
        if (other === client) this else PlaybackEngine(other, profileBuilder, bandwidth, throughput, linkKind)

    fun subtitleStreamUrl(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String? = null,
    ): String? = client.subtitleStreamUrl(itemId, subtitleStreamIndex, mediaSourceId)

    /** See [MediaServerClient.fetchSubtitleVtt]. */
    suspend fun fetchSubtitleVtt(
        itemId: String,
        subtitleStreamIndex: Int,
        mediaSourceId: String?,
    ): ByteArray? = client.fetchSubtitleVtt(itemId, subtitleStreamIndex, mediaSourceId)

    /** A subtitle's own file is WebVTT at its address. Otherwise it has to be fetched first ([fetchSubtitleVtt]). */
    val servesSubtitleFilesAsVtt: Boolean get() = client.extractsSubtitles

    /** Ends an encode on the server it was started on, as whoever started it. */
    suspend fun stopTranscode(playSessionId: String) {
        val startedBy = encodes.remove(playSessionId) ?: client
        runCatchingCancellable { startedBy.stopActiveEncoding(playSessionId) }
    }

    private fun audioTracks(source: MediaSourceInfo): List<AudioTrack> =
        source.audioStreams.mapIndexed { i, stream ->
            AudioTrack(
                index = stream.index ?: i,
                displayName = stream.displayTitle ?: languageName(stream.language) ?: "Audio ${i + 1}",
                languageCode = stream.language,
            )
        }

    private fun subtitleTracks(
        source: MediaSourceInfo,
        areExtracted: Boolean,
    ): List<SubtitleTrack> =
        buildList {
            add(SubtitleTrack.OFF)
            source.subtitleStreams.forEachIndexed { i, stream ->
                add(
                    SubtitleTrack(
                        index = stream.index ?: i,
                        displayName = stream.displayTitle ?: languageName(stream.language) ?: "Subtitle ${i + 1}",
                        languageCode = stream.language,
                        isExternal = stream.isExternal == true,
                        delivery = SubtitleDelivery.of(stream.codec, stream.isExternal == true, areExtracted),
                        isBurnedInWhenConverted = !areExtracted && stream.isExternal != true && SubtitleCodecs.isStyled(stream.codec),
                    ),
                )
            }
        }

    /**
     * Classifies the OSD chip from the negotiation result. The Swift app refines
     * this from a live /Sessions poll (e.g. a "Transcode" whose video is actually
     * being copied shows as Direct Stream); the Android version classifies
     * directly off the chosen delivery method — a deliberate simplification that
     * avoids an extra round-trip. The bitrate detail reflects what's DELIVERED.
     */
    private fun streamInfo(
        method: PlayMethod,
        source: MediaSourceInfo,
        streamUrl: String,
    ): StreamInfo {
        val streamMethod =
            when (method) {
                PlayMethod.DIRECT_PLAY -> StreamMethod.DIRECT_PLAY
                PlayMethod.DIRECT_STREAM -> StreamMethod.DIRECT_STREAM
                PlayMethod.TRANSCODE -> StreamMethod.TRANSCODE
            }
        val bitrate =
            if (streamMethod == StreamMethod.TRANSCODE) {
                deliveredBitrateDetail(source, streamUrl)
            } else {
                bitrateDetail(sourceBitrate(source))
            }
        val detail =
            if (streamMethod == StreamMethod.TRANSCODE) {
                listOfNotNull(source.videoResolution, source.videoCodec?.uppercase(), bitrate)
                    .joinToString(" ")
                    .ifEmpty { null }
            } else {
                bitrate
            }
        return StreamInfo(method = streamMethod, label = StreamInfo.label(streamMethod), detail = detail)
    }

    /** From a server that says what it made of it: a conversion can leave the picture as it is. */
    private fun streamInfo(details: PlexPlayDetails): StreamInfo {
        val method = if (details.reencodesVideo) StreamMethod.TRANSCODE else StreamMethod.DIRECT_STREAM
        val detail =
            listOfNotNull(
                resolutionLabel(details.width, details.height),
                details.videoCodec?.uppercase(),
                bitrateDetail(details.bitrate?.toLong()),
            ).joinToString(" ").ifEmpty { null }
        return StreamInfo(method, StreamInfo.label(method), detail)
    }

    /** Source total bitrate (or its video stream's) in bps, else null. */
    private fun sourceBitrate(source: MediaSourceInfo): Long? =
        (
            source.bitrate?.takeIf { it > 0 }
                ?: source.mediaStreams
                    ?.firstOrNull { it.type == "Video" }
                    ?.bitRate
                    ?.takeIf { it > 0 }
        )?.toLong()

    private fun bitrateDetail(bps: Long?): String? = bps?.let { "${(it / 1_000_000.0).roundToLong()} Mbps" }

    /**
     * A transcode delivers the TARGET rate, not the source. Delivered video =
     * min(source, target) — the min covers both an audio-only transcode (video
     * COPIED at the source rate) and a real re-encode (video capped at the lower
     * target, e.g. burn-in subtitles) — plus the transcoded audio target. Read
     * off the TranscodingUrl's VideoBitrate/AudioBitrate params (no extra call).
     * Falls back to the source rate when the URL omits them.
     */
    private fun deliveredBitrateDetail(
        source: MediaSourceInfo,
        streamUrl: String,
    ): String? = bitrateDetail(transcodeBitrate(source, streamUrl))

    private fun transcodeBitrate(
        source: MediaSourceInfo,
        streamUrl: String,
    ): Long? {
        val target = urlIntParam(streamUrl, "VideoBitrate") ?: return sourceBitrate(source)
        val srcVideo =
            source.mediaStreams
                ?.firstOrNull { it.type == "Video" }
                ?.bitRate
                ?.takeIf { it > 0 }
                ?.toLong()
        val deliveredVideo = if (srcVideo != null && srcVideo < target) srcVideo else target
        val audio = urlIntParam(streamUrl, "AudioBitrate") ?: 0L
        return deliveredVideo + audio
    }

    /** What the stream runs at, for the recovery ladder; see [PlaybackSource.deliveredBitrate]. */
    private fun deliveredBitrate(
        method: PlayMethod,
        source: MediaSourceInfo,
        streamUrl: String,
    ): Long? = if (method == PlayMethod.TRANSCODE) transcodeBitrate(source, streamUrl) else sourceBitrate(source)

    /** Integer query-string parameter (e.g. VideoBitrate) from a URL, else null. */
    private fun urlIntParam(
        url: String,
        key: String,
    ): Long? =
        Regex("[?&]$key=(\\d+)")
            .find(url)
            ?.groupValues
            ?.get(1)
            ?.toLongOrNull()

    private fun humanTranscodeReason(reason: String): String =
        when (reason) {
            "ContainerNotSupported" -> "container"
            "ContainerBitrateExceedsLimit" -> "bitrate limit"
            "VideoCodecNotSupported" -> "video codec"
            "AudioCodecNotSupported" -> "audio codec"
            "SubtitleCodecNotSupported" -> "subtitles"
            "VideoResolutionNotSupported" -> "resolution"
            "AudioChannelsNotSupported" -> "audio channels"
            "UnknownVideoStreamInfo", "UnknownAudioStreamInfo" -> "stream info"
            else -> reason
        }

    /** See [autoStatus]. */
    data class AutoStatus(
        val cap: Int,
        val linkKind: LinkKind,
        val sustainedBitrate: Int?,
    )

    private companion object {
        /** For a stream that never has the film's own picture, whatever reasons the server gives. */
        val ALWAYS_REENCODED = listOf("VideoCodecNotSupported")
    }
}
