package dev.bitstorm.sashimi.core.cast

import android.content.Context
import androidx.core.content.edit
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What is being cast, so that it can be ended should the app not live to do it. No address and no sign-in. */
@Serializable
data class CastRecord(
    val serverId: String,
    val itemId: String,
    val playSessionId: String?,
    val positionMs: Long,
)

interface CastLedger {
    fun load(): CastRecord?

    fun save(record: CastRecord?)
}

class PrefsCastLedger(
    context: Context,
) : CastLedger {
    private val prefs = context.applicationContext.getSharedPreferences("sashimi_cast", Context.MODE_PRIVATE)

    override fun load(): CastRecord? {
        val raw = prefs.getString(KEY, null) ?: return null
        return try {
            Json.decodeFromString<CastRecord>(raw)
        } catch (_: IllegalArgumentException) {
            // An older version's. The server ends its stream by itself in the end.
            null
        }
    }

    override fun save(record: CastRecord?) = prefs.edit { if (record == null) remove(KEY) else putString(KEY, Json.encodeToString(record)) }

    private companion object {
        const val KEY = "current"
    }
}

/**
 * For the next start of the app after it was ended while it cast: the server still converts for a TV that has nobody to
 * get it from, and may not know the last few seconds.
 */
suspend fun endLastCast(
    ledger: CastLedger,
    clientFor: (serverId: String) -> MediaServerClient?,
    engineFor: (MediaServerClient) -> PlaybackEngine,
) {
    val last = ledger.load() ?: return
    // Once: later on, somebody may be further on another device.
    ledger.save(null)
    val client = clientFor(last.serverId) ?: return
    last.playSessionId?.let { engineFor(client).stopTranscode(it) }
    val seen = runCatchingCancellable { client.getItem(last.itemId) }.getOrNull()?.userData
    val serverMs = (seen?.playbackPositionTicks ?: return) / Ticks.PER_MS
    // It was told every few seconds, so anything else is from somewhere else.
    if (seen.played == true || last.positionMs - serverMs !in 0..FRESH_MS) return
    runCatchingCancellable { client.reportPlaybackStopped(last.itemId, last.positionMs * Ticks.PER_MS, last.playSessionId) }
}

private const val FRESH_MS = 60_000L
