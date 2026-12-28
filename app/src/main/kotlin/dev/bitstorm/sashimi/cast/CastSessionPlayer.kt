package dev.bitstorm.sashimi.cast

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastState
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.ui.player.NowPlaying
import dev.bitstorm.sashimi.ui.player.PlayerViewModel
import kotlin.math.roundToInt

/**
 * The TV as the system's own controls see it: the notification, the lock screen, a headset and the volume keys. It plays
 * nothing itself. What it says of the title is read by other apps, so no address is in it.
 */
@OptIn(UnstableApi::class)
internal class CastSessionPlayer(
    private val playback: CastPlayback,
    looper: Looper,
    private val connectingLine: (tvName: String) -> String,
    private val episodeLetters: () -> EpisodeLetters,
) : SimpleBasePlayer(looper) {
    /** The picture, and the title it is of. */
    private var picture: Pair<String, ByteArray?>? = null

    fun refresh() = invalidateState()

    fun show(
        itemId: String,
        jpeg: ByteArray?,
    ) {
        picture = itemId to jpeg
        invalidateState()
    }

    override fun getState(): State {
        val current = playback.state.value ?: return playback.connectingTo.value?.let(::connecting) ?: nothing()
        val isWaiting = current.isLoading || current.isLost
        return State
            .Builder()
            .setAvailableCommands(commands(current))
            .setPlaybackState(if (isWaiting) Player.STATE_BUFFERING else Player.STATE_READY)
            .setPlayWhenReady(current.isPlaying || isWaiting, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaylist(listOf(title(current)))
            .setCurrentMediaItemIndex(0)
            .setContentPositionMs { playback.positionMs }
            .setSeekBackIncrementMs(PlayerViewModel.SEEK_INCREMENT_MS)
            .setSeekForwardIncrementMs(PlayerViewModel.SEEK_INCREMENT_MS)
            .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMaxVolume(VOLUME_STEPS).build())
            .setDeviceVolume((playback.volume * VOLUME_STEPS).roundToInt())
            .build()
    }

    private fun nothing() = State.Builder().setAvailableCommands(Player.Commands.EMPTY).build()

    /** The TV has been picked: there is nothing to steer yet, but it can be called off. */
    private fun connecting(tvName: String): State {
        val line = MediaMetadata.Builder().setTitle(connectingLine(tvName)).build()
        return State
            .Builder()
            .setAvailableCommands(
                Player.Commands
                    .Builder()
                    .addAll(
                        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_GET_TIMELINE,
                        Player.COMMAND_GET_METADATA,
                        Player.COMMAND_STOP,
                        Player.COMMAND_RELEASE,
                    ).build(),
            ).setPlaybackState(Player.STATE_BUFFERING)
            .setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaylist(
                listOf(
                    MediaItemData
                        .Builder("connecting")
                        .setMediaItem(
                            MediaItem
                                .Builder()
                                .setMediaId("cast")
                                .setMediaMetadata(line)
                                .build(),
                        ).build(),
                ),
            ).setCurrentMediaItemIndex(0)
            .build()
    }

    private fun commands(state: CastState): Player.Commands {
        val isOn = state.upNext == null
        return Player.Commands
            .Builder()
            .addAll(
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_DEVICE_VOLUME,
                Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS,
                Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
                Player.COMMAND_STOP,
                Player.COMMAND_RELEASE,
            ).addIf(Player.COMMAND_PLAY_PAUSE, isOn)
            .addIf(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, isOn)
            .addIf(Player.COMMAND_SEEK_BACK, isOn)
            .addIf(Player.COMMAND_SEEK_FORWARD, isOn)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, isOn && state.neighbours.previous != null)
            .addIf(Player.COMMAND_SEEK_TO_NEXT, state.neighbours.next != null)
            .build()
    }

    private fun title(state: CastState): MediaItemData {
        // The address of the picture is left out on purpose.
        val now = state.item?.let { item -> NowPlaying.from(item, episodeLetters()) { null } }
        val line = listOfNotNull(now?.subtitle, state.tvName).joinToString(" · ")
        val words =
            MediaMetadata
                .Builder()
                .setTitle(now?.title.orEmpty())
                .setDisplayTitle(now?.title.orEmpty())
                .setSubtitle(line)
                .setArtist(line)
        picture?.takeIf { it.first == state.itemId }?.second?.let { words.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        return MediaItemData
            .Builder(state.itemId)
            .setMediaItem(
                MediaItem
                    .Builder()
                    .setMediaId("cast")
                    .setMediaMetadata(words.build())
                    .build(),
            ).setDurationUs(if (state.durationMs > 0) state.durationMs * MICROS else C.TIME_UNSET)
            .setIsSeekable(true)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean) = done { if (playWhenReady) playback.play() else playback.pause() }

    override fun handleStop() = done { playback.stop(bringsBack = false) }

    override fun handleRelease() = done {}

    override fun handleSeek(
        mediaItemIndex: Int,
        positionMs: Long,
        seekCommand: Int,
    ) = done {
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT -> playback.playNext()
            Player.COMMAND_SEEK_TO_PREVIOUS -> playback.playPrevious()
            Player.COMMAND_SEEK_BACK -> playback.skipBy(-PlayerViewModel.SEEK_INCREMENT_MS)
            Player.COMMAND_SEEK_FORWARD -> playback.skipBy(PlayerViewModel.SEEK_INCREMENT_MS)
            else -> playback.seekTo(if (positionMs == C.TIME_UNSET) 0 else positionMs)
        }
    }

    override fun handleSetDeviceVolume(
        deviceVolume: Int,
        flags: Int,
    ) = done { playback.volume = deviceVolume.toFloat() / VOLUME_STEPS }

    override fun handleIncreaseDeviceVolume(flags: Int) = done { playback.volume += 1f / VOLUME_STEPS }

    override fun handleDecreaseDeviceVolume(flags: Int) = done { playback.volume -= 1f / VOLUME_STEPS }

    private inline fun done(act: () -> Unit): ListenableFuture<*> {
        act()
        return Futures.immediateVoidFuture()
    }

    private companion object {
        const val VOLUME_STEPS = 20
        const val MICROS = 1_000L
    }
}
