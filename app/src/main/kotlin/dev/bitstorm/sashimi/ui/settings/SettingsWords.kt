package dev.bitstorm.sashimi.ui.settings

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.shuffle.HomeShuffleButton
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** "Jellyfin", "Plex", "Plex · Shared by Sam": what kind of server it is. */
internal val ServerConfig.originWords: UiText
    get() =
        when (kind) {
            ServerKind.JELLYFIN -> UiText.Raw("Jellyfin")
            ServerKind.PLEX -> sharedBy?.let { uiText(R.string.settings_plex_shared_by, it) } ?: UiText.Raw("Plex")
        }

/** Its [originWords], where that tells anything: null while all of [servers] are Jellyfin's. */
internal fun ServerConfig.originAmong(servers: List<ServerConfig>): UiText? = originWords.takeIf { showsOriginAmong(servers) }

/** A list's choices under the words the viewer reads for them, in the same order. */
internal fun <T> Map<UiText, T>.worded(resources: Resources): Map<String, T> =
    entries.associate { (words, value) -> words.resolve(resources) to value }

@Composable
internal fun <T> Map<UiText, T>.worded(): Map<String, T> {
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    return worded(LocalResources.current)
}

private val VideoViewMode.words: UiText
    get() =
        uiText(
            when (this) {
                VideoViewMode.NORMAL -> R.string.settings_view_mode_normal
                VideoViewMode.ZOOM -> R.string.settings_view_mode_zoom
                VideoViewMode.STRETCH -> R.string.settings_view_mode_stretch
            },
        )

private val HomeShuffleButton.words: UiText
    get() =
        uiText(
            when (this) {
                HomeShuffleButton.ALWAYS -> R.string.settings_home_shuffle_always
                HomeShuffleButton.PORTRAIT -> R.string.settings_home_shuffle_portrait
                HomeShuffleButton.OFF -> R.string.settings_home_shuffle_off
            },
        )

private val TvShuffleMode.words: UiText
    get() =
        uiText(
            when (this) {
                TvShuffleMode.RANDOM_EPISODE -> R.string.settings_tv_shuffle_episode
                TvShuffleMode.RANDOM_SHOW_NEXT_EPISODE -> R.string.settings_tv_shuffle_show
            },
        )

// Normal / Zoom / Stretch, in the same order as the player and the other clients.
internal val ViewModeOptions: Map<UiText, VideoViewMode> = VideoViewMode.entries.associateBy { it.words }

internal val HomeShuffleOptions: Map<UiText, HomeShuffleButton> = HomeShuffleButton.entries.associateBy { it.words }

// What a TV library's Shuffle plays. A series' own Shuffle is always random.
internal val TvShuffleOptions: Map<UiText, TvShuffleMode> = TvShuffleMode.entries.associateBy { it.words }

/** The ladder's rungs are numbers; only Auto, which is 0, has words. */
internal val MaxBitrateOptions: Map<UiText, Int> =
    AppSettings.MAX_BITRATE_OPTIONS.entries.associate { (label, value) ->
        (if (value == 0) uiText(R.string.settings_bitrate_auto) else UiText.Raw(label)) to value
    }
