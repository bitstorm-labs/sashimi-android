package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.MediaSourceInfo

/**
 * The preferred audio language, as a Jellyfin audio-stream index the
 * negotiation can send.
 *
 * ExoPlayer's preferred-language parameter only chooses among the tracks it is
 * given. On a transcode or remux the server has already picked the ONE audio
 * track the stream carries, so with no AudioStreamIndex the preference was
 * ignored there, while the detail page's chip ([AudioLanguageSummary]) said the
 * preferred language would play.
 */
object PreferredAudioTrack {
    /**
     * The stream index to ask for when [source] was negotiated without one, or
     * null when nothing needs to change: no preference, no matching track,
     * direct play (the player picks among every track itself), or the server
     * already chose the matching track. Picks the same track the chip names:
     * the first one whose language matches.
     */
    fun indexToRequest(
        source: MediaSourceInfo,
        preferredLanguage: String?,
    ): Int? {
        if (preferredLanguage.isNullOrBlank()) return null
        val wanted =
            source.audioStreams
                .firstOrNull { !it.language.isNullOrBlank() && LanguageMatcher.matches(it.language, preferredLanguage) }
                ?.index ?: return null
        return unlessCarried(source, wanted)
    }

    /** [wanted], unless the player gets every track itself or the server chose this one already. */
    fun unlessCarried(
        source: MediaSourceInfo,
        wanted: Int,
    ): Int? {
        val url = source.transcodingUrl ?: source.directStreamUrl ?: return null
        val chosen =
            Regex("[?&]AudioStreamIndex=(\\d+)", RegexOption.IGNORE_CASE)
                .find(url)
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
        return wanted.takeIf { it != chosen }
    }
}
