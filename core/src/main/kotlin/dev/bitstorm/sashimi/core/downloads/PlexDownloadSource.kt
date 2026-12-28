package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.SubtitleCodecs
import dev.bitstorm.sashimi.core.playback.languageName
import dev.bitstorm.sashimi.core.plex.PlexClient
import dev.bitstorm.sashimi.core.plex.PlexClientProfile
import dev.bitstorm.sashimi.core.plex.PlexDownloadRefusal
import dev.bitstorm.sashimi.core.plex.PlexDownloadRefused
import dev.bitstorm.sashimi.core.plex.PlexDownloadable
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.plex.PlexPreparedVideoGone
import dev.bitstorm.sashimi.core.plex.PlexQueueState
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** What of a file on a Plex server plays on this device by itself, without the server. */
internal class OfflinePlayer(
    val profile: DeviceProfile,
) {
    private val plays = PlexClientProfile(profile)

    fun playsPicture(source: MediaSourceInfo): Boolean =
        source.mediaStreams?.firstOrNull { it.type == "Video" }?.let(plays::playsVideo) == true

    /** With any of its sounds: the player passes over the ones it can't play. */
    fun playsFile(source: MediaSourceInfo): Boolean {
        val streams = source.mediaStreams.orEmpty()
        val picture = streams.firstOrNull { it.type == "Video" } ?: return false
        val sounds: List<MediaStream?> = streams.filter { it.type == "Audio" }
        return source.container != null && sounds.ifEmpty { listOf(null) }.any { plays.playsFile(source.container, picture, it) }
    }

    /** H.265 goes along as it is where the picture may stay as it is, and nowhere else: the server encodes to H.264. */
    fun keepsHevc(source: MediaSourceInfo): Boolean = source.mediaStreams?.firstOrNull { it.type == "Video" }?.codec == "hevc"
}

/** What outlasts one step of a download from a Plex server. */
internal class PlexDownloadState(
    val entries: PlexDownloadEntries,
    val nowMillis: () -> Long,
    profile: () -> DeviceProfile,
) {
    val player by lazy { OfflinePlayer(profile()) }
    private val turns = ConcurrentHashMap<String, Mutex>()

    /** One title of a server at a time joins its queue, so that none slips past the limit. */
    fun turn(serverId: String): Mutex = turns.getOrPut(serverId) { Mutex() }
}

/**
 * Downloads from a Plex server: the title's own file when this device plays it, or else one the server makes in its
 * download queue. That can take hours, so nothing runs here meanwhile; the server is asked now and then.
 */
internal class PlexDownloadSource(
    private val client: PlexClient,
    private val state: PlexDownloadState,
) : DownloadSource {
    private val downloads get() = client.downloads
    private val entries get() = state.entries

    override suspend fun next(
        row: DownloadedItemEntity,
        isCheck: Boolean,
    ): DownloadStep {
        val key = row.key
        if (isCheck) stillPreparing(key)?.let { return it }
        notYet(key)?.let { return it }

        val title = downloads.title(row.itemId)
        entries.allowed(key, title.allowedAt)
        val quality = DownloadQuality.effectiveQuality(row.downloadQuality, state.player.playsPicture(title.source))
        if (quality == DownloadQuality.ORIGINAL && state.player.playsFile(title.source)) {
            entries.finish(key)
            return DownloadStep.Fetch("video.${extension(title.source.container)}", quality, canResume = true, origin = title.file) {
                downloads.open("${title.file}?download=1", it, isPrepared = false)
            }
        }
        // Once begun it goes on when the download is cancelled: whoever cancelled can then find it, and delete it.
        return withContext(NonCancellable) { state.turn(key.serverId).withLock { prepared(row, title, quality) } }
    }

    /** Null when more has to be asked than whether it is ready. */
    private suspend fun stillPreparing(key: DownloadKey): DownloadStep? {
        val video = entries.of(key) ?: return null
        if (entries.allowedAt(key)?.let(downloads::isOutdated) != false) return null
        if (downloads.state(video.entry) != PlexQueueState.PREPARING) return null
        return waitFor(video)
    }

    /** Null when the server can be asked to prepare [key], as far as is known without asking it anything. */
    private fun notYet(key: DownloadKey): DownloadStep? {
        val now = state.nowMillis()
        val rest = entries.restAfterLoss(key, now)
        return when {
            entries.of(key) != null -> null
            rest > 0 -> DownloadStep.Later(rest, DownloadPhase.PREPARING_AGAIN)
            entries.waitsForRoom(key) && !hasRoom(key, now) -> DownloadStep.Later(NO_ROOM_WAIT_MS, phase = null)
            else -> null
        }
    }

    private fun hasRoom(
        key: DownloadKey,
        now: Long,
    ): Boolean = entries.underWay(key.serverId, now) < PlexDownloadEntries.MOST_UNDER_WAY

    override fun outOfPatience(key: DownloadKey): DownloadError? {
        val since = entries.waitedSince(key) ?: return null
        return DownloadError.Reason.NOT_READY_UNREACHABLE.takeIf { state.nowMillis() - since >= PlexDownloadEntries.PATIENCE_MS }
    }

    private fun waitFor(video: PlexPreparedVideo): DownloadStep {
        val waited = state.nowMillis() - video.added
        if (waited >= PlexDownloadEntries.PATIENCE_MS) throw PlexDownloadRefused(PlexDownloadRefusal.TOOK_TOO_LONG)
        return DownloadStep.Later((waited / 4).coerceIn(SHORTEST_WAIT_MS, LONGEST_WAIT_MS), DownloadPhase.PREPARING_ON_SERVER)
    }

    private suspend fun prepared(
        row: DownloadedItemEntity,
        title: PlexDownloadable,
        quality: DownloadQuality,
    ): DownloadStep {
        val key = row.key
        val subtitle = title.chosenSubtitle?.let(::inVideo)
        entries.of(key)?.takeIf { it.quality != quality.wireName || it.subtitle != subtitle }?.let { entries.end(key) }
        entries.of(key)?.let { video ->
            when (downloads.state(video.entry)) {
                PlexQueueState.PREPARING -> return waitFor(video)
                PlexQueueState.READY -> return fetch(key, video, quality)
                PlexQueueState.GONE -> {
                    val rest = lost(key)
                    if (rest > 0) return DownloadStep.Later(rest, DownloadPhase.PREPARING_AGAIN)
                }
            }
        }
        val now = state.nowMillis()
        // After the one that is gone has made room, or it would wait for itself.
        if (!hasRoom(key, now)) {
            entries.waitForRoom(key)
            return DownloadStep.Later(NO_ROOM_WAIT_MS, phase = null)
        }
        val limits = quality.encode
        val entry =
            downloads.add(
                itemId = row.itemId,
                profile = state.player.profile,
                keepsHevc = limits == null && state.player.keepsHevc(title.source),
                withSubtitle = subtitle != null,
                maxWidth = limits?.maxWidth,
                videoBitrate = limits?.videoBitrate,
            )
        val video = PlexPreparedVideo(entry.queue, entry.item, quality.wireName, entries.waitingSince(key, now), subtitle)
        entries.keep(key, video)
        return waitFor(video)
    }

    /** How long the server is left alone before it is asked again. Throws when it has been asked often enough. */
    private fun lost(key: DownloadKey): Long =
        entries.lose(key, state.nowMillis()) ?: throw PlexDownloadRefused(PlexDownloadRefusal.NOT_PREPARED)

    private fun fetch(
        key: DownloadKey,
        video: PlexPreparedVideo,
        quality: DownloadQuality,
    ): DownloadStep {
        val path = downloads.preparedPath(video.entry)
        return DownloadStep.Fetch("video.mp4", quality, canResume = true, origin = path) {
            try {
                downloads.open(path, it, isPrepared = true)
            } catch (e: PlexPreparedVideoGone) {
                lost(key)
                throw e
            }
        }
    }

    override suspend fun failure(e: Exception): DownloadFailure =
        when (e) {
            is PlexDownloadRefused -> DownloadFailure.Lasting(DownloadError.PlexRefused(e.reason))
            is PlexPreparedVideoGone -> DownloadFailure.AskAgain
            PlexError.NotSignedIn -> DownloadFailure.Lasting(DownloadError.Reason.PLEX_NOT_SIGNED_IN)
            PlexError.Unauthorized, PlexError.NoLongerShared ->
                DownloadFailure.Lasting(DownloadError.Reason.SIGNED_OUT)
            PlexError.Forbidden -> DownloadFailure.Lasting(DownloadError.Reason.FORBIDDEN)
            // A hotel's sign-in page isn't Plex's answer.
            PlexError.Decoding ->
                if (downloads.isPlexThere()) {
                    DownloadFailure.Lasting(DownloadError.Reason.PLEX_UNREADABLE)
                } else {
                    DownloadFailure.Passing(DownloadError.Reason.PLEX_UNREACHABLE)
                }
            is PlexError.HttpStatus ->
                DownloadError.PlexStatus(e.code).let {
                    if (e.code >= SERVER_TROUBLE) DownloadFailure.Passing(it) else DownloadFailure.Lasting(it)
                }
            is PlexError.Network -> DownloadFailure.Passing(DownloadError.Reason.PLEX_UNREACHABLE)
            PlexError.Unsupported -> DownloadFailure.Lasting(DownloadError.Reason.PLEX_UNSUPPORTED)
            PlexError.NotSignedIn -> DownloadFailure.Lasting(DownloadError.Reason.PLEX_NOT_SIGNED_IN)
            PlexError.Unauthorized -> DownloadFailure.Lasting(DownloadError.Reason.PLEX_UNAUTHORIZED)
            PlexError.NoLongerShared -> DownloadFailure.Lasting(DownloadError.Reason.PLEX_NOT_SHARED)
            PlexError.Forbidden -> DownloadFailure.Lasting(DownloadError.Reason.PLEX_ACCOUNT_FORBIDDEN)
            // Plex's own words where it gave any.
            is PlexError.PlaybackRefused ->
                DownloadFailure.Lasting(e.text?.let(DownloadError::Said) ?: DownloadError.PlexDecision(e.code))
            is DownloadNotWritten -> DownloadFailure.Passing(DownloadError.Reason.NOT_SAVED)
            // Never its own message: OkHttp's can have the address in it.
            is IOException -> DownloadFailure.Passing(DownloadError.Reason.PLEX_UNREACHABLE)
            else -> DownloadFailure.Lasting(DownloadError.Reason.FAILED)
        }

    override suspend fun savePicture(
        itemId: String,
        type: String,
        maxWidth: Int,
        target: File,
    ): Boolean {
        val url = client.imageURL(itemId, type, maxWidth) ?: return false
        return runCatchingCancellable { downloads.picture(url) }
            .map { picture -> picture == null || DownloadFileManager.writeAtomically(target) { it.write(picture) } }
            .getOrDefault(false)
    }

    override suspend fun chapters(itemId: String): List<ChapterInfo>? = client.chapters(itemId)

    /** Those that are files of their own are saved; those inside the video are only named, for the player to find them there. */
    override suspend fun saveSubtitles(
        row: DownloadedItemEntity,
        videoName: String,
        mayFetch: () -> Boolean,
        target: (fileName: String) -> File,
    ): List<DownloadedSubtitle>? {
        if (!mayFetch()) return null
        val prepared = entries.of(row.key)
        val source = runCatchingCancellable { client.getPlaybackInfo(row.itemId) }.getOrNull()?.mediaSources?.firstOrNull() ?: return null
        val (files, inside) = source.subtitleStreams.partition { it.isExternal == true }
        val saved =
            files.filter { SubtitleCodecs.isText(it.codec) }.mapNotNull { stream ->
                val index = stream.index ?: return@mapNotNull null
                if (!mayFetch()) return null
                val vtt = client.fetchSubtitleVtt(row.itemId, index, source.id)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val described = inVideo(stream) ?: return@mapNotNull null
                val name = DownloadLayout.subtitleFileName(index, described.language)
                if (!DownloadFileManager.writeAtomically(target(name)) { it.write(vtt) }) return@mapNotNull null
                described.copy(fileName = name, isInVideo = false)
            }
        return saved + if (prepared != null) listOfNotNull(prepared.subtitle) else inside.mapNotNull(::inVideo)
    }

    override fun knownSubtitles(key: DownloadKey): List<DownloadedSubtitle> = listOfNotNull(entries.of(key)?.subtitle)

    private fun inVideo(stream: MediaStream): DownloadedSubtitle? {
        val index = stream.index ?: return null
        val language = stream.language ?: "und"
        return DownloadedSubtitle(
            index,
            language,
            stream.displayTitle ?: stream.title ?: languageName(language) ?: "Subtitle",
            fileName = "",
            isInVideo = true,
        )
    }

    companion object {
        private const val SHORTEST_WAIT_MS = 5_000L
        private const val LONGEST_WAIT_MS = 120_000L
        private const val NO_ROOM_WAIT_MS = 30_000L
        private const val SERVER_TROUBLE = 500
        private val EXTENSIONS = setOf("mp4", "m4v", "mov", "mkv", "webm")

        /** A name of ours, whatever the server says. */
        private fun extension(container: String?): String = container?.lowercase()?.split(',')?.firstOrNull { it in EXTENSIONS } ?: "mkv"
    }
}
