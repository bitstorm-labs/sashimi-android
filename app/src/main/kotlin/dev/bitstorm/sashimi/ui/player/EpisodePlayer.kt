package dev.bitstorm.sashimi.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/** The player's previous and next episode buttons. Each is there but dimmed while there is nowhere to go. */
data class EpisodeButtons(
    val canPlayPrevious: Boolean = false,
    val canPlayNext: Boolean = false,
)

/**
 * The player as the system's own controls see it: a headset, a remote's media keys, the launcher and
 * picture-in-picture. The player holds one title at a time, so what is before and after it is told here.
 */
@OptIn(UnstableApi::class)
internal class EpisodePlayer(
    player: Player,
    /** Null for what isn't an episode. */
    private val buttons: () -> EpisodeButtons?,
    private val onSkipBy: (deltaMs: Long) -> Unit,
    private val onPrevious: () -> Unit,
    private val onNext: () -> Unit,
) : ForwardingPlayer(player) {
    private val listeners = LinkedHashSet<Player.Listener>()

    /** The player tells its listeners what it can do by itself. Last of them all, this corrects it. */
    private val correction =
        object : Player.Listener {
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) = onButtonsChanged()
        }

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        listeners += listener
        super.removeListener(correction)
        super.addListener(correction)
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        listeners -= listener
    }

    /** Whoever draws controls draws them again. */
    fun onButtonsChanged() {
        val commands = availableCommands
        listeners.toList().forEach { it.onAvailableCommandsChanged(commands) }
    }

    override fun getAvailableCommands(): Player.Commands =
        super
            .getAvailableCommands()
            .buildUpon()
            // Taken away as well: the player itself offers the start of the title as what is before it.
            .remove(Player.COMMAND_SEEK_TO_PREVIOUS)
            .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, buttons()?.canPlayPrevious == true)
            .addIf(Player.COMMAND_SEEK_TO_NEXT, buttons()?.canPlayNext == true)
            .build()

    override fun isCommandAvailable(command: Int) = availableCommands.contains(command)

    override fun seekBack() = onSkipBy(-PlayerViewModel.SEEK_INCREMENT_MS)

    override fun seekForward() = onSkipBy(PlayerViewModel.SEEK_INCREMENT_MS)

    override fun seekToNext() = onNext()

    override fun seekToPrevious() = onPrevious()
}
