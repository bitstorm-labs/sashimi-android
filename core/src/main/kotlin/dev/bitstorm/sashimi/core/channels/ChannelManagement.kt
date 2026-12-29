package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Whether the channels can be managed from the app: by an administrator, on a server whose Channels
 * plugin has it. Also tells whatever shows channels that they have changed.
 */
class ChannelManagement(
    private val client: JellyfinClient,
    private val scope: CoroutineScope,
    private val isAdmin: StateFlow<Boolean>,
    /** The server refused: this is not an administrator, or no longer. */
    private val onNotAdmin: () -> Unit,
) {
    private val hasRoutes = MutableStateFlow(false)

    val isOffered: StateFlow<Boolean> =
        combine(isAdmin, hasRoutes) { admin, routes -> admin && routes }.stateIn(scope, SharingStarted.Eagerly, false)

    private val _changes = MutableSharedFlow<Unit>()
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    private val _deleted = MutableSharedFlow<String>()

    /** The ids of channels as they go. */
    val deleted: SharedFlow<String> = _deleted.asSharedFlow()

    private var telling: Job? = null

    /** Somebody else has signed in, or on another server. */
    fun clear() {
        hasRoutes.value = false
        telling?.cancel()
    }

    /** Asks the server, unless it has said yes. Throws when it doesn't answer: that isn't a no. */
    suspend fun check() {
        if (hasRoutes.value || !isAdmin.value) return
        client.inThisSession {
            val answer =
                try {
                    client.getManagedChannels()
                    true
                } catch (e: JellyfinError.HttpError) {
                    if (e.statusCode != NOT_FOUND) throw e
                    false
                } catch (e: JellyfinError.Forbidden) {
                    onNotAdmin()
                    false
                }
            client.checkSession()
            hasRoutes.value = answer
        }
    }

    /** [title] is what Add to Channel is about; null for the channels themselves. */
    fun editor(title: ChannelTitle? = null) = ChannelEditor(client, title, scope, ::trouble, ::changed)

    private fun trouble(trouble: ChannelTrouble) {
        if (trouble == ChannelTrouble.NotAdmin) onNotAdmin()
    }

    private fun changed(deletedId: String?) {
        telling?.cancel()
        telling =
            scope.launch(client.forThisSession()) {
                deletedId?.let { _deleted.emit(it) }
                _changes.emit(Unit)
                // The guide right after a change can still be the one from before it.
                delay(REBUILD_MS)
                client.checkSession()
                _changes.emit(Unit)
            }
    }

    private companion object {
        const val NOT_FOUND = 404

        /** What the plugin needs to plan a channel's days again, and a little more. */
        const val REBUILD_MS = 35_000L
    }
}

data class ChannelEditorState(
    val channels: List<ManagedChannel> = emptyList(),
    /** Where the title airs. Empty without one. */
    val memberships: List<ChannelMembership> = emptyList(),
    /** The logos to choose from; empty when there are none, or none could be read. */
    val logos: List<String> = emptyList(),
    val isLoading: Boolean = true,
    /** Why there is nothing to show. */
    val cannotLoad: ChannelTrouble? = null,
    /** A change is on its way. */
    val isWorking: Boolean = false,
    /** Why the last change came to nothing, until [ChannelEditor.failureSeen]. */
    val failure: ChannelTrouble? = null,
) {
    val choices: List<ChannelChoices> get() = ChannelChoices.of(channels, memberships)

    fun channel(id: String): ManagedChannel? = channels.firstOrNull { it.isSameAs(id) }
}

/**
 * The channels, to change them; and with [title], to put that on them. One change at a time: a second
 * press while one is on its way does nothing.
 */
class ChannelEditor internal constructor(
    private val client: JellyfinClient,
    private val title: ChannelTitle?,
    private val scope: CoroutineScope,
    private val onTrouble: (ChannelTrouble) -> Unit,
    private val onChange: (deletedId: String?) -> Unit,
) {
    private val _state = MutableStateFlow(ChannelEditorState())
    val state: StateFlow<ChannelEditorState> = _state.asStateFlow()

    /** How many changes were made: what was asked before one is out of date after it. */
    private var changes = 0
    private var laterLook: Job? = null

    suspend fun load() {
        _state.update { it.copy(isLoading = true, cannotLoad = null) }
        runCatchingCancellable { read() }
            .onFailure { error ->
                val trouble = ChannelTrouble.of(error, isLoading = true)
                _state.update { it.copy(cannotLoad = trouble.takeIf { _ -> it.channels.isEmpty() }) }
                onTrouble(trouble)
            }
        _state.update { it.copy(isLoading = false) }
    }

    /** Both or neither: channels without what is on them would look as if the title were on none. */
    private suspend fun read() {
        while (true) {
            val before = changes
            val (channels, memberships) =
                coroutineScope {
                    val memberships = title?.let { async { client.getChannelMembership(it.id) } }
                    client.getManagedChannels() to memberships?.await().orEmpty()
                }
            if (before == changes) {
                _state.update { it.copy(channels = channels, memberships = memberships) }
                return
            }
        }
    }

    /** Without them a channel can still be made: it only has no logo. */
    suspend fun loadLogos() {
        if (_state.value.logos.isNotEmpty()) return
        val logos = runCatchingCancellable { client.getChannelLogoKeys() }.getOrDefault(emptyList())
        _state.update { it.copy(logos = logos) }
    }

    fun failureSeen() = _state.update { it.copy(failure = null) }

    /** Puts the title on, or takes it off. False when that came to nothing. */
    suspend fun toggle(choice: ChannelChoice): Boolean {
        val title = title ?: return false
        return when (choice.onAir) {
            TitleOnAir.ADDED -> change { client.removeFromChannel(choice.channelId, title.id, choice.daypart) }
            TitleOnAir.NOT -> change { client.addToChannel(choice.channelId, title.id, choice.daypart) }
            TitleOnAir.BY_RULE -> false
        }
    }

    suspend fun remove(
        channelId: String,
        added: ManagedTitle,
        daypart: Int,
    ): Boolean = change { client.removeFromChannel(channelId, added.id, daypart) }

    /** With the title on it, when there is one. Null when that came to nothing. */
    suspend fun create(
        name: String,
        logo: String?,
    ): ManagedChannel? {
        val wanted = name.trim().ifEmpty { return null }
        var made: ManagedChannel? = null
        change { client.createManagedChannel(wanted, logo, title?.id).also { made = it } }
        return made
    }

    suspend fun rename(
        channelId: String,
        name: String,
    ): Boolean {
        val wanted = name.trim().ifEmpty { return false }
        if (_state.value.channel(channelId)?.name == wanted) return true
        return change { client.updateManagedChannel(channelId, name = wanted) }
    }

    /** Null takes the logo away. */
    suspend fun setLogo(
        channelId: String,
        logo: String?,
    ): Boolean {
        if (_state.value
                .channel(channelId)
                ?.logo
                ?.ifEmpty { null } == logo
        ) {
            return true
        }
        return change { client.updateManagedChannel(channelId, logo = logo.orEmpty()) }
    }

    suspend fun delete(channelId: String): Boolean =
        change(deletedId = channelId) {
            client.deleteManagedChannel(channelId)
            null
        }

    private suspend fun change(
        deletedId: String? = null,
        /** Answers with the channel as it is now. */
        send: suspend () -> ManagedChannel?,
    ): Boolean {
        if (_state.value.isWorking) return false
        _state.update { it.copy(isWorking = true, failure = null) }
        try {
            val answer = runCatchingCancellable { send() }
            val error = answer.exceptionOrNull()
            changes++
            if (error == null) {
                _state.update { it.with(answer.getOrNull(), deletedId) }
                onChange(deletedId)
                lookAtTitle()
                lookAgainLater()
            } else {
                val trouble = ChannelTrouble.of(error, isLoading = false)
                _state.update { it.copy(failure = trouble) }
                onTrouble(trouble)
                // It may have happened all the same, or somebody else has changed the channel.
                runCatchingCancellable { read() }
            }
            return error == null
        } finally {
            _state.update { it.copy(isWorking = false) }
        }
    }

    private fun ChannelEditorState.with(
        changed: ManagedChannel?,
        deletedId: String?,
    ): ChannelEditorState {
        val left = if (deletedId == null) channels else channels.filterNot { it.isSameAs(deletedId) }
        val isKnown = changed != null && left.any { it.isSameAs(changed.id) }
        return copy(
            channels =
                when {
                    changed == null -> left
                    isKnown -> left.map { if (it.isSameAs(changed.id)) changed else it }
                    else -> left + changed
                },
            memberships = memberships.filterNot { deletedId != null && channelKey(it.channelId) == channelKey(deletedId) },
        )
    }

    /** The server's word on where the title airs now. */
    private suspend fun lookAtTitle() {
        val title = title ?: return
        val before = changes
        runCatchingCancellable { client.getChannelMembership(title.id) }
            .onSuccess { found -> if (before == changes) _state.update { it.copy(memberships = found) } }
    }

    /** What a rule airs is only known once the server has planned the channel's day again. */
    private fun lookAgainLater() {
        if (title == null) return
        laterLook?.cancel()
        laterLook =
            scope.launch(client.forThisSession()) {
                delay(LATER_LOOK_MS)
                lookAtTitle()
            }
    }

    private companion object {
        const val LATER_LOOK_MS = 5_000L
    }
}
