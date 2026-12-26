package dev.bitstorm.sashimi.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import dev.bitstorm.sashimi.core.server.ServerKind

/**
 * The app's colour follows the server it shows: purple for Jellyfin and while nobody is signed in,
 * gold for Plex. Whatever reads a colour from here is drawn again when it changes, so a colour that
 * depends on it is read where it is used, and never kept in a `val` of a file.
 */
object ServerAccent {
    var kind by mutableStateOf(ServerKind.JELLYFIN)

    val isPlex: Boolean get() = kind == ServerKind.PLEX
}

/** A shade that goes with the accent: [jellyfin] beside the purple, [plex] beside the gold. */
internal fun accentShade(
    jellyfin: Color,
    plex: Color = PlexGoldLight,
): Color = if (ServerAccent.isPlex) plex else jellyfin

/** Each kind of server's own colour, whatever is signed in to. */
val JellyfinPurple = Color(0xFF8C5CC7)
val PlexGold = Color(0xFFE5A00D)

/** Words on [PlexGold]: white can't be read there. */
val OnPlexGold = Color(0xFF1A1200)

/** The gold, light enough for words on a dark panel. */
val PlexGoldLight = Color(0xFFEEC264)

/** The gold, dark enough for white words. */
val PlexGoldDeep = Color(0xFF956D1D)

/** Behind the tab that is selected. */
internal val PlexSelected = Color(0xFF4F4531)
