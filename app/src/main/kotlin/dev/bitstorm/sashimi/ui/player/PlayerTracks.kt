package dev.bitstorm.sashimi.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import dev.bitstorm.sashimi.core.playback.LanguageMatcher

/** Finds the track the viewer picked, as the server lists it, among those the player has. */
@OptIn(UnstableApi::class)
internal object PlayerTracks {
    /** A track inside the file, listed in the file's order: its index among all the server lists, and its language. */
    data class Listed(
        val index: Int,
        val language: String?,
    )

    private const val ADDED = "sub-"
    private val addedId = Regex("(.*:)?$ADDED-?\\d+")

    /** The id given to a subtitle that is added to the stream as a file of its own. */
    fun addedSubtitleId(index: Int): String = "$ADDED$index"

    /** A subtitle that was added to the stream. The player puts "1:" and so on before the ids of everything it merges. */
    fun addedSubtitle(
        tracks: Tracks,
        index: Int,
    ): Tracks.Group? {
        val id = addedSubtitleId(index)
        return tracks.of(C.TRACK_TYPE_TEXT).firstOrNull { it.id == id || it.id?.endsWith(":$id") == true }
    }

    /** The one subtitle a converted stream was asked for with. */
    fun inStream(tracks: Tracks): Tracks.Group? =
        tracks.of(C.TRACK_TYPE_TEXT).firstOrNull { it.id?.matches(addedId) != true && !it.isCaptions }

    /**
     * A track inside the file. The player numbers those its own way, so it is told by its place:
     * the third one the server lists is the player's third. When the player couldn't read them all,
     * or found captions the server doesn't list, the place counts among those of one language.
     * Null when that can't be told either.
     */
    fun inFile(
        tracks: Tracks,
        type: @C.TrackType Int,
        listed: List<Listed>,
        index: Int,
    ): Tracks.Group? {
        val wanted = listed.firstOrNull { it.index == index } ?: return null
        val groups = tracks.of(type).filterNot { it.id?.matches(addedId) == true }
        // Captions can stand in for one the player couldn't read. Then the numbers match, and the places don't.
        val isSameList =
            groups.size == listed.size &&
                (groups.none { it.isCaptions } || listed.zip(groups).all { (one, group) -> one.speaks(group.language) })
        if (isSameList) return groups[listed.indexOf(wanted)]
        val alike = listed.filter { it.speaks(wanted.language) }
        val alikeGroups = groups.filter { !it.isCaptions && wanted.speaks(it.language) }
        return if (alikeGroups.size == alike.size) alikeGroups[alike.indexOf(wanted)] else null
    }

    private fun Listed.speaks(other: String?): Boolean =
        LanguageMatcher.normalize(language).orUnknown() == LanguageMatcher.normalize(other).orUnknown()

    private fun String?.orUnknown() = this ?: C.LANGUAGE_UNDETERMINED

    private fun Tracks.of(type: @C.TrackType Int) = groups.filter { it.type == type }

    private val Tracks.Group.id: String? get() = getTrackFormat(0).id

    private val Tracks.Group.language: String? get() = getTrackFormat(0).language

    /** Captions hidden in the picture itself. */
    private val Tracks.Group.isCaptions: Boolean
        get() = getTrackFormat(0).let { it.sampleMimeType.isCaptionType() || it.wasCaptions() }

    /** A subtitle the player has parsed names what it was in [Format.codecs]. */
    private fun Format.wasCaptions() = codecs.isCaptionType()

    private fun String?.isCaptionType() = this == MimeTypes.APPLICATION_CEA608 || this == MimeTypes.APPLICATION_CEA708
}
