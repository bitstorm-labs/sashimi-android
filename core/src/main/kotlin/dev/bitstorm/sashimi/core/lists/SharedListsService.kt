package dev.bitstorm.sashimi.core.lists

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** One card on a list: what it shows, and the playlist entries behind it. */
data class ListItem(
    val display: DisplayEntry,
    /** The item to draw and open. For a series card, a series built from its S1:E1 entry. */
    val item: BaseItemDto,
    /** The entries (PlaylistItemId) this card stands for; remove takes them all. */
    val entryIds: List<String>,
    /** The library item ids behind those entries, for the duplicate check. */
    val itemIds: List<String>,
    /** Position of this card's first entry in the playlist; move takes it. */
    val firstEntryIndex: Int,
)

/** A list as the viewer can see it. Counts and "new" come only from [items]. */
data class SharedList(
    val id: String,
    val name: String,
    val isPublic: Boolean,
    /** Null for a list made outside Sashimi (no self-share): "Shared list". */
    val ownerId: String?,
    val ownerName: String?,
    val isMine: Boolean,
    val items: List<ListItem>,
) {
    val count: Int get() = items.size
    val displayIds: List<String> get() = items.map { it.display.id }

    /**
     * "From Marge: Christmas Movies"; "Your list: Date Night"; an unattributed list uses the name alone.
     * The form Home keeps in its row settings: a fixed code, not the viewer's language. The app reads it
     * back into words.
     */
    val rowTitle: String
        get() =
            when {
                isMine -> "Your list: $name"
                ownerName == null -> name
                else -> "From $ownerName: $name"
            }

    /** The cover drawn for this list (see [SharedLists.cover]). */
    val cover: ListCover get() = SharedLists.cover(items)
}

/**
 * The Sashimi Lists plugin's owners for a set of lists, fetched in one call.
 * [owners] is null when the plugin is not there (404 or a network error); a
 * list missing from a non-null map falls back the same way a single list does.
 */
class PluginOwners internal constructor(
    internal val owners: Map<String, ListOwner>?,
) {
    fun ownerOf(id: String): ListOwner? = owners?.get(SharedLists.normalizeId(id))
}

/** What Add to List did. */
enum class AddResult { ADDED, ALREADY_ON_LIST }

/**
 * Shared lists over the Jellyfin API (shared lists design 2026-10-27,
 * Milestone 2). Lists are playlists; the creator is recorded by a self-share;
 * each user's subscriptions live in DisplayPreferences so they follow the
 * user to every device and platform.
 *
 * Rules that hold here:
 * - Counts and "new" come only from `/Playlists/{id}/Items?userId=`, which
 *   honours parental limits. `PlaylistDto.ItemIds` is never read.
 * - A series is stored as its first regular episode, never as a series id.
 * - A subscribed list that answers 404 is remembered in [missing]. That can be
 *   a proxy whose server is down, so the next save asks again before it drops
 *   the subscription, and keeps it when in doubt.
 */
class SharedListsService(
    private val client: JellyfinClient,
    /** How long to wait before re-reading OpenAccess after a Public switch. */
    private val publicRecheckDelayMs: Long = PUBLIC_RECHECK_DELAY_MS,
) {
    /** See [JellyfinClient.forThisSession]. */
    fun forThisSession() = client.forThisSession()

    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    /** Per user: a list one person can't see is not missing for the next. */
    private val missingIds = mutableMapOf<String, Set<String>>()

    /** Subscribed lists that last answered 404. */
    val missing: Set<String> get() = synchronized(missingIds) { missingIds[client.currentUserId].orEmpty() }

    @Volatile private var userNames: Pair<String, Map<String, String>>? = null
    private val userNamesLock = Mutex()

    private fun me(): String = client.listsUserId()

    // MARK: - Reading

    /** Your lists and everyone's public lists, each with its visible items. */
    suspend fun allLists(): List<SharedList> {
        val playlists = playlists()
        val owners = owners(playlists.map { it.id })
        return coroutineScope {
            playlists.map { dto -> async { runCatching404 { build(dto, owners.ownerOf(dto.id)) } } }.awaitAll().filterNotNull()
        }
    }

    private suspend fun playlists(): List<BaseItemDto> {
        val query = listOf("Recursive" to "true", "IncludeItemTypes" to "Playlist", "userId" to me(), "SortBy" to "SortName")
        return decodeItems(client.listsRequest("GET", "/Items", query))
    }

    /**
     * One list, or null when it is gone or private to someone else (404).
     * [owners] comes from one batch [owners] call for a whole page (Home);
     * without it the plugin is asked about this list alone.
     */
    suspend fun list(
        id: String,
        owners: PluginOwners? = null,
    ): SharedList? {
        val uid = me()
        val dto =
            try {
                decodeItem(client.listsRequest("GET", "/Users/$uid/Items/$id"))
            } catch (e: JellyfinError.HttpError) {
                if (e.statusCode == 404) {
                    markMissing(id, uid)
                    return null
                }
                throw e
            }
        val plugin = if (owners != null) owners.ownerOf(id) else pluginOwner(id)
        return runCatching404 { build(dto, plugin) }.also { if (it == null) markMissing(id, uid) else clearMissing(uid, setOf(id)) }
    }

    /**
     * Who made each of [ids], from the Sashimi Lists plugin in one call. The
     * plugin only answers for lists this user can see. Never throws: without
     * the plugin the lists fall back to the self-share.
     */
    suspend fun owners(ids: List<String>): PluginOwners {
        if (ids.isEmpty()) return PluginOwners(emptyMap())
        val map =
            runCatchingCancellable {
                json
                    .decodeFromString<Map<String, ListOwner>>(
                        client.listsRequest("GET", "/SashimiLists/Owners", listOf("ids" to ids.joinToString(","))),
                    ).mapKeys { SharedLists.normalizeId(it.key) }
            }.getOrNull()
        return PluginOwners(map)
    }

    /** The plugin's owner of one list; null when it has none for it or is not installed. */
    private suspend fun pluginOwner(id: String): ListOwner? =
        runCatchingCancellable {
            json.decodeFromString<ListOwner>(client.listsRequest("GET", "/SashimiLists/Playlists/$id/Owner"))
        }.getOrNull()

    /**
     * Jellyfin 12.4 wipes the self-share from every public playlist whenever
     * ANY user is deleted, so the self-share alone cannot be trusted. The owner
     * comes from the plugin; without it, the self-share; failing that, the
     * owner self-check (Jellyfin answers CanEdit for a playlist's real owner
     * even with no share). An owner whose self-share is gone gets it back.
     */
    private suspend fun build(
        dto: BaseItemDto,
        plugin: ListOwner?,
    ): SharedList =
        coroutineScope {
            val sharing = async { sharing(dto.id) }
            val items = async { items(dto.id) }
            val (isPublic, shares) = sharing.await()
            val uid = me()
            val shareOwner = SharedLists.owner(shares)
            val isMine =
                when {
                    plugin != null -> SharedLists.sameId(plugin.userId, uid)
                    shareOwner != null -> SharedLists.sameId(shareOwner, uid)
                    else -> ownerSelfCheck(dto.id)
                }
            val ownerId = if (isMine) uid else plugin?.userId ?: shareOwner
            if (isMine && shares.none { it.canEdit && SharedLists.sameId(it.userId, uid) }) {
                // Put the self-share back so clients without the plugin still see the creator.
                runCatchingCancellable { shareWithCreator(dto.id) }
            }
            SharedList(
                id = dto.id,
                name = dto.name,
                isPublic = isPublic,
                ownerId = ownerId,
                ownerName = plugin?.name ?: ownerId?.let { userName(it) },
                isMine = isMine,
                items = items.await(),
            )
        }

    /**
     * `GET /Playlists/{id}/Users/{me}`: 200 with CanEdit for the owner (or an
     * editor). CanDelete is not read: every admin has it. Any failure is "not mine".
     */
    private suspend fun ownerSelfCheck(id: String): Boolean =
        runCatchingCancellable {
            json.decodeFromString<PlaylistShare>(client.listsRequest("GET", "/Playlists/$id/Users/${me()}")).canEdit
        }.getOrDefault(false)

    private suspend fun shareWithCreator(id: String) {
        client.listsRequest("POST", "/Playlists/$id/Users/${me()}", jsonBody = """{"CanEdit":true}""")
    }

    private suspend fun sharing(id: String): Pair<Boolean, List<PlaylistShare>> {
        val dto = json.decodeFromString<PlaylistDto>(client.listsRequest("GET", "/Playlists/$id"))
        return dto.openAccess to dto.shares
    }

    /** The cards a list shows this viewer, after the series and repeat rules. */
    suspend fun items(id: String): List<ListItem> {
        val raw =
            client.listsRequest(
                "GET",
                "/Playlists/$id/Items",
                listOf(
                    "userId" to me(),
                    "Fields" to "PrimaryImageAspectRatio,CommunityRating,OfficialRating,MediaStreams,ParentId",
                    "EnableImageTypes" to "Primary,Backdrop,Thumb",
                    "EnableUserData" to "true",
                ),
            )
        return cards(decodeItems(raw))
    }

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** A list or a subscription was changed, perhaps from a page that has been left: what shows the lists reads them again. */
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    // MARK: - Subscriptions

    suspend fun subscriptions(): List<ListSubscription> = SharedLists.decodeSubscriptions(customPrefs(loadPrefs())[SUBSCRIPTIONS_KEY])

    /**
     * Read, change and write back the subscriptions; the last write wins.
     * Lists that are really gone are pruned on the way. Every other DisplayPreferences
     * field and CustomPrefs key is written back as it was read.
     */
    suspend fun updateSubscriptions(change: (List<ListSubscription>) -> List<ListSubscription>): List<ListSubscription> {
        val uid = me()
        val gone = reallyGone()
        val prefs = loadPrefs()
        val current = SharedLists.decodeSubscriptions(customPrefs(prefs)[SUBSCRIPTIONS_KEY])
        val updated = SharedLists.prune(change(current), gone.toList())
        // The raw elements go back untouched: another client's number, boolean or object
        // must not come back as null.
        val newCustom =
            JsonObject(
                rawCustomPrefs(prefs) + (SUBSCRIPTIONS_KEY to JsonPrimitive(SharedLists.encodeSubscriptions(updated))),
            )
        val body = JsonObject(prefs + (CUSTOM_PREFS to newCustom))
        client.listsRequest("POST", "/DisplayPreferences/$PREFS_ID", prefsQuery(), json.encodeToString(body))
        clearMissing(uid, gone)
        _changes.tryEmit(Unit)
        return updated
    }

    suspend fun subscribe(list: SharedList) = updateSubscriptions { SharedLists.subscribe(it, list.id, list.displayIds) }

    suspend fun unsubscribe(id: String) = updateSubscriptions { SharedLists.unsubscribe(it, id) }

    /** Opening a subscribed list: what it shows now has been seen. */
    suspend fun markSeen(list: SharedList) = updateSubscriptions { SharedLists.markSeen(it, list.id, list.displayIds) }

    private suspend fun loadPrefs(): JsonObject =
        json.parseToJsonElement(client.listsRequest("GET", "/DisplayPreferences/$PREFS_ID", prefsQuery())).jsonObject

    private fun prefsQuery() = listOf("userId" to me(), "client" to PREFS_CLIENT)

    private fun customPrefs(prefs: JsonObject): Map<String, String?> =
        (prefs[CUSTOM_PREFS] as? JsonObject)?.mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.content } ?: emptyMap()

    private fun rawCustomPrefs(prefs: JsonObject): Map<String, JsonElement> = (prefs[CUSTOM_PREFS] as? JsonObject) ?: emptyMap()

    // MARK: - Changing lists (the owner's)

    /**
     * A new list holding [firstItem] (when given), shared with its creator so
     * every viewer can tell who made it. If the self-share fails the list is
     * deleted again and the error thrown: an unattributed list must not be left.
     * If only the title fails the list stays: [ListMadeWithoutTitleException].
     *
     * The list is created EMPTY and the first title added after the share.
     * Jellyfin 12.4 saves a playlist created with `Ids` again a moment later
     * from its pre-share state, so a share made in between silently vanishes
     * within ~3 s (verified live 2026-10-27; an empty create keeps it).
     */
    suspend fun create(
        name: String,
        isPublic: Boolean,
        firstItem: BaseItemDto? = null,
    ): String {
        val uid = me()
        val first = firstItem?.let { storedId(it) ?: throw NoEpisodesException() }
        val body = CreatePlaylistBody(name = name, ids = emptyList(), userId = uid, mediaType = "Video", isPublic = isPublic)
        val id = json.decodeFromString<CreatedPlaylist>(client.listsRequest("POST", "/Playlists", jsonBody = json.encodeToString(body))).id
        try {
            shareWithCreator(id)
        } catch (e: Exception) {
            runCatchingCancellable { client.listsRequest("DELETE", "/Items/$id") }
            throw e
        }
        try {
            if (first != null) client.listsRequest("POST", "/Playlists/$id/Items", listOf("ids" to first, "userId" to uid))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ListMadeWithoutTitleException(name, e)
        } finally {
            // The list is there, with its title or without.
            _changes.tryEmit(Unit)
        }
        return id
    }

    /** Adds [item] unless it is already there. A series goes in as its first episode. */
    suspend fun add(
        listId: String,
        item: BaseItemDto,
    ): AddResult {
        val stored = storedId(item) ?: throw NoEpisodesException()
        if (contains(items(listId), item, stored)) return AddResult.ALREADY_ON_LIST
        client.listsRequest("POST", "/Playlists/$listId/Items", listOf("ids" to stored, "userId" to me()))
        _changes.tryEmit(Unit)
        return AddResult.ADDED
    }

    /** The id Add to List stores for [item]; null for a series with no regular episode. */
    suspend fun storedId(item: BaseItemDto): String? =
        if (item.type == ItemType.SERIES) SharedLists.seriesAnchor(client.getEpisodes(item.id))?.id else item.id

    suspend fun remove(
        listId: String,
        card: ListItem,
    ) {
        client.listsRequest("DELETE", "/Playlists/$listId/Items", listOf("entryIds" to card.entryIds.joinToString(",")))
        _changes.tryEmit(Unit)
    }

    /**
     * Moves [card]'s first entry to where [target]'s first entry is. `Move/{index}` counts
     * every entry on the playlist, but the cards come from the viewer-filtered items, so
     * with a parental limit hiding entries [ListItem.firstEntryIndex] is off. The playlist's
     * own ItemIds are unfiltered and in order: the index is looked up there, and the
     * filtered one is used only when the server doesn't list it.
     */
    suspend fun move(
        listId: String,
        card: ListItem,
        target: ListItem,
    ) {
        val entry = card.entryIds.firstOrNull() ?: return
        val all =
            runCatchingCancellable {
                json.decodeFromString<PlaylistDto>(client.listsRequest("GET", "/Playlists/$listId")).itemIds
            }.getOrNull()
        val index =
            target.itemIds
                .firstOrNull()
                ?.let { id -> all?.indexOfFirst { SharedLists.sameId(it, id) } }
                ?.takeIf { it >= 0 } ?: target.firstEntryIndex
        client.listsRequest("POST", "/Playlists/$listId/Items/$entry/Move/$index")
        _changes.tryEmit(Unit)
    }

    suspend fun rename(
        listId: String,
        name: String,
    ) {
        client.listsRequest("POST", "/Playlists/$listId", jsonBody = json.encodeToString(UpdatePlaylistBody(name = name)))
        _changes.tryEmit(Unit)
    }

    /**
     * Sets Public/Private and returns what the SERVER then says. Jellyfin can
     * undo the change about a second later (a queued refresh after an add
     * saves the playlist from its earlier state), so OpenAccess is read again
     * after [publicRecheckDelayMs]; if it was reverted, the change is sent once
     * more and read again. Callers show the returned value, never their own.
     */
    suspend fun setPublic(
        listId: String,
        isPublic: Boolean,
    ): Boolean {
        sendPublic(listId, isPublic)
        delay(publicRecheckDelayMs)
        val now = sharing(listId).first
        if (now == isPublic) {
            _changes.tryEmit(Unit)
            return now
        }
        sendPublic(listId, isPublic)
        delay(publicRecheckDelayMs)
        return sharing(listId).first.also { _changes.tryEmit(Unit) }
    }

    /** The server's OpenAccess for a list. */
    suspend fun isPublic(listId: String): Boolean = sharing(listId).first

    private suspend fun sendPublic(
        listId: String,
        isPublic: Boolean,
    ) {
        client.listsRequest("POST", "/Playlists/$listId", jsonBody = json.encodeToString(UpdatePlaylistBody(isPublic = isPublic)))
    }

    suspend fun delete(listId: String) {
        client.listsRequest("DELETE", "/Items/$listId")
        _changes.tryEmit(Unit)
    }

    // MARK: - Helpers

    private suspend fun userName(id: String): String? {
        val key = "${client.currentServerUrl}|${me()}"
        // One ask at a time: the lists of a page are built in parallel and would all miss the cache.
        val names =
            userNamesLock.withLock {
                userNames?.takeIf { it.first == key }?.second ?: try {
                    json
                        .decodeFromString<List<UserName>>(client.listsRequest("GET", "/Users"))
                        .associate { it.id to it.name }
                        .also { userNames = key to it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: JellyfinError.Forbidden) {
                    // GET /Users needs an administrator. A non-admin's answer won't change this
                    // session, so it is kept: no names, and no failing request per list.
                    emptyMap<String, String>().also { userNames = key to it }
                } catch (_: Exception) {
                    // Offline or a server error: no name this time; the next load asks again.
                    null
                }
            }
        return names?.get(id)
    }

    private fun markMissing(
        id: String,
        uid: String,
    ) {
        synchronized(missingIds) { missingIds[uid] = missingIds[uid].orEmpty() + id }
    }

    private fun clearMissing(
        uid: String,
        ids: Set<String>,
    ) {
        synchronized(missingIds) { missingIds[uid] = missingIds[uid].orEmpty() - ids }
    }

    /**
     * Those of [missing] that the server, asked again, really doesn't have for this user:
     * its lists load, this one isn't among them, and it is still not found by itself.
     * None when that can't be told.
     */
    private suspend fun reallyGone(): Set<String> {
        val uid = me()
        val asked = missing
        if (asked.isEmpty()) return emptySet()
        return runCatchingCancellable {
            val there = playlists()
            asked.filterTo(mutableSetOf()) { id ->
                there.none { SharedLists.sameId(it.id, id) } &&
                    runCatching404 { client.listsRequest("GET", "/Users/$uid/Items/$id") } == null
            }
        }.getOrDefault(emptySet())
    }

    private inline fun <T> runCatching404(block: () -> T): T? =
        try {
            block()
        } catch (e: JellyfinError.HttpError) {
            if (e.statusCode == 404) null else throw e
        }

    private fun decodeItems(raw: String): List<BaseItemDto> = json.decodeFromString<ItemsResponse>(raw).items

    private fun decodeItem(raw: String): BaseItemDto = json.decodeFromString(raw)

    companion object {
        /** The same literals on every platform, so subscriptions sync between them. */
        const val PREFS_ID = "sashimi-lists"
        const val PREFS_CLIENT = "sashimi"
        const val SUBSCRIPTIONS_KEY = "subscriptions"

        /** The lost update lands about 1 s after the change; 2 s clears it. */
        const val PUBLIC_RECHECK_DELAY_MS = 2_000L
        private const val CUSTOM_PREFS = "CustomPrefs"

        /** Groups playlist entries into cards: S1:E1 as its series, repeats once. */
        fun cards(entries: List<BaseItemDto>): List<ListItem> {
            val cards = linkedMapOf<String, ListItem>()
            entries.forEachIndexed { index, entry ->
                val display = SharedLists.displayEntry(ListEntry(entry))
                val entryId = entry.playlistItemId ?: entry.id
                val existing = cards[display.id]
                cards[display.id] =
                    existing?.copy(entryIds = existing.entryIds + entryId, itemIds = existing.itemIds + entry.id)
                        ?: ListItem(display, if (display.isSeries) seriesCard(entry) else entry, listOf(entryId), listOf(entry.id), index)
            }
            return cards.values.toList()
        }

        /** Whether [item] is already on a list showing [cards]; [storedId] is what Add would store. */
        fun contains(
            cards: List<ListItem>,
            item: BaseItemDto,
            storedId: String?,
        ): Boolean =
            cards.any { card -> card.display.id == item.id || item.id in card.itemIds || (storedId != null && storedId in card.itemIds) }

        private fun seriesCard(episode: BaseItemDto): BaseItemDto =
            BaseItemDto(
                id = episode.seriesId ?: episode.id,
                name = episode.seriesName ?: episode.name,
                type = ItemType.SERIES,
                imageTags = episode.seriesPrimaryImageTag?.let { mapOf("Primary" to it) },
                productionYear = episode.productionYear,
                officialRating = episode.officialRating,
            )
    }
}

/** The list is there, without the title it was made for: making it again would make a second one. */
class ListMadeWithoutTitleException(
    val listName: String,
    cause: Throwable,
) : Exception(cause)

/** Thrown by Add to List for a series without a regular episode to stand for it. */
class NoEpisodesException : Exception()

@Serializable
private data class PlaylistDto(
    @SerialName("OpenAccess") val openAccess: Boolean = false,
    @SerialName("Shares") val shares: List<PlaylistShare> = emptyList(),
    /** Every entry's item id, in playlist order, whatever this viewer may see. */
    @SerialName("ItemIds") val itemIds: List<String>? = null,
)

@Serializable
private data class CreatePlaylistBody(
    @SerialName("Name") val name: String,
    @SerialName("Ids") val ids: List<String>,
    @SerialName("UserId") val userId: String,
    @SerialName("MediaType") val mediaType: String,
    @SerialName("IsPublic") val isPublic: Boolean,
)

@Serializable
private data class CreatedPlaylist(
    @SerialName("Id") val id: String,
)

@Serializable
private data class UpdatePlaylistBody(
    @SerialName("Name") val name: String? = null,
    @SerialName("IsPublic") val isPublic: Boolean? = null,
)

@Serializable
private data class UserName(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
)
