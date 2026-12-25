package dev.bitstorm.sashimi.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.bitstorm.sashimi.core.channels.OnAir
import dev.bitstorm.sashimi.core.channels.TunedChannel
import dev.bitstorm.sashimi.core.channels.VirtualChannel

/** The channel a player is on, or on its way to. */
data class ChannelUi(
    val channel: VirtualChannel,
    /** For the bar. Null until the server has said. */
    val onAir: OnAir? = null,
    val showsBar: Boolean = false,
    /** During the break before a programme. */
    val upNext: TunedChannel? = null,
)

/**
 * A channel's player as the system's own controls see it: a headset, the launcher or
 * picture-in-picture can pause it, and not wind it.
 */
@OptIn(UnstableApi::class)
internal class UnseekablePlayer(
    player: Player,
) : ForwardingPlayer(player) {
    override fun getAvailableCommands(): Player.Commands =
        super
            .getAvailableCommands()
            .buildUpon()
            .removeAll(*SEEKING)
            .build()

    override fun isCommandAvailable(command: Int) = command !in SEEKING && super.isCommandAvailable(command)

    override fun seekTo(positionMs: Long) = Unit

    override fun seekTo(
        mediaItemIndex: Int,
        positionMs: Long,
    ) = Unit

    override fun seekToDefaultPosition() = Unit

    override fun seekToDefaultPosition(mediaItemIndex: Int) = Unit

    override fun seekBack() = Unit

    override fun seekForward() = Unit

    override fun seekToNext() = Unit

    override fun seekToPrevious() = Unit

    private companion object {
        val SEEKING =
            intArrayOf(
                Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                Player.COMMAND_SEEK_BACK,
                Player.COMMAND_SEEK_FORWARD,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SET_SPEED_AND_PITCH,
            )
    }
}
