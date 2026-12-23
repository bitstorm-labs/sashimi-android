package dev.bitstorm.sashimi.ui.player

import androidx.media3.common.C
import androidx.media3.common.Tracks
import dev.bitstorm.sashimi.core.playback.AudioTrack

/**
 * The index of the listed audio track that the player plays, or null when that
 * can't be told: the Nth audio track of a file is the Nth one listed, but a
 * conversion carries only one, whichever the server picked.
 */
internal fun playingAudio(
    tracks: Tracks,
    listed: List<AudioTrack>,
): Int? {
    val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    if (audio.size != listed.size) return null
    return listed.getOrNull(audio.indexOfFirst { it.isSelected })?.index
}
