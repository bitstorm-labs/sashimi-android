package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import kotlinx.serialization.Serializable

/** An audio track the viewer picked, by what it is: stream indices differ between episodes. */
@Serializable
data class AudioPick(
    val language: String?,
    val name: String,
) {
    constructor(track: AudioTrack) : this(track.languageCode, track.displayName)

    /** The same track by name, else one in its language: a commentary only when there is nothing else. */
    fun findIn(tracks: List<AudioTrack>): AudioTrack? {
        tracks.firstOrNull { it.displayName == name }?.let { return it }
        val sameLanguage = tracks.filter { LanguageMatcher.matches(it.languageCode, language) }
        return sameLanguage.firstOrNull { !isExtra(it.displayName) } ?: sameLanguage.firstOrNull()
    }

    private fun isExtra(name: String) =
        listOf("commentary", "descriptive", "audio description").any { name.contains(it, ignoreCase = true) }
}

/** A subtitle track the viewer picked, or that they turned subtitles off. */
@Serializable
data class SubtitlePick(
    val language: String? = null,
    val name: String = "",
    val isExternal: Boolean = false,
    val isImage: Boolean = false,
    val isOff: Boolean = false,
) {
    constructor(track: SubtitleTrack) : this(
        language = track.languageCode,
        name = track.displayName,
        isExternal = track.isExternal,
        isImage = track.delivery == SubtitleDelivery.BURN_IN,
        isOff = track.isOff,
    )

    /**
     * The same track by name, else one in its language. An image track can mean
     * a transcode, so only a viewer who picked one gets one.
     */
    fun findIn(tracks: List<SubtitleTrack>): SubtitleTrack? {
        if (isOff) return SubtitleTrack.OFF
        val candidates = tracks.filter { !it.isOff && (isImage || it.delivery != SubtitleDelivery.BURN_IN) }
        val sameName = candidates.filter { it.displayName == name }
        val sameLanguage = candidates.filter { LanguageMatcher.matches(it.languageCode, language) }
        return sameName.firstOrNull { it.isExternal == isExternal }
            ?: sameName.firstOrNull()
            ?: sameLanguage.firstOrNull { it.isExternal == isExternal }
            ?: sameLanguage.firstOrNull()
    }
}

/** What the viewer picked in the player; null where they left it alone. */
@Serializable
data class TrackPicks(
    val audio: AudioPick? = null,
    val subtitle: SubtitlePick? = null,
) {
    val isEmpty: Boolean get() = audio == null && subtitle == null
}

@Serializable
data class RememberedPicks(
    val key: String,
    val picks: TrackPicks,
    val savedAtMillis: Long,
)

/** Persistence seam for [TrackMemory]. */
interface TrackMemoryStore {
    fun load(): List<RememberedPicks>

    fun save(entries: List<RememberedPicks>)
}

class InMemoryTrackMemoryStore : TrackMemoryStore {
    private var entries = emptyList<RememberedPicks>()

    override fun load() = entries

    override fun save(entries: List<RememberedPicks>) {
        this.entries = entries
    }
}

/**
 * The audio and subtitle picks for a title and its series, for when the player
 * is opened again: the settings know only a language, not which track of it.
 * Port of Apple's PlaybackTrackMemory, and per user.
 */
class TrackMemory(
    private val store: TrackMemoryStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun remember(
        userId: String?,
        item: BaseItemDto,
        picks: TrackPicks,
    ) {
        if (picks.isEmpty) return
        val keys = keys(userId, item)
        val latest = keys.map { RememberedPicks(it, picks, now()) }
        store.save((latest + current().filter { it.key !in keys }).take(CAPACITY))
    }

    /** The latest picks for the title or its series; empty when there are none, or they are too old. */
    fun recall(
        userId: String?,
        item: BaseItemDto,
    ): TrackPicks {
        val keys = keys(userId, item)
        return current().filter { it.key in keys }.maxByOrNull { it.savedAtMillis }?.picks ?: TrackPicks()
    }

    private fun current() = store.load().filter { now() - it.savedAtMillis < LIFETIME_MS }

    private fun keys(
        userId: String?,
        item: BaseItemDto,
    ) = listOfNotNull(item.id, item.seriesId).map { "$userId|$it" }

    companion object {
        /** An evening away from the app, and yet a change in Settings decides tomorrow. */
        const val LIFETIME_MS = 12 * 60 * 60 * 1000L
        const val CAPACITY = 20
    }
}
