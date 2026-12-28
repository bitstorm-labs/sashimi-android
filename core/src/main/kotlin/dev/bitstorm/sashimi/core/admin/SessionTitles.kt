package dev.bitstorm.sashimi.core.admin

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.time.ClockFormat
import dev.bitstorm.sashimi.core.time.Ticks
import java.util.Locale

/** Card and Details text for a playing session. */
object SessionTitles {
    /** The series for an episode, else the item's own name. */
    fun title(item: BaseItemDto?): AdminText {
        if (item == null) return words(AdminWord.NOTHING_PLAYING)
        val name = if (item.type == ItemType.EPISODE && !item.seriesName.isNullOrBlank()) item.seriesName else item.name
        return AdminText.Raw(name)
    }

    /** "S6:E10 · Matryoshka" for an episode; null otherwise. */
    fun episodeLine(
        item: BaseItemDto?,
        letters: EpisodeLetters,
    ): String? {
        if (item?.type != ItemType.EPISODE || item.seriesName.isNullOrBlank()) return null
        val season = item.parentIndexNumber
        val episode = item.indexNumber
        val code =
            when {
                season != null && episode != null -> letters.code(season, episode, ":")
                episode != null -> letters.episode(episode)
                else -> null
            }
        return listOfNotNull(code, item.name.takeIf { it.isNotBlank() }).joinToString(" · ").ifEmpty { null }
    }

    /** Played fraction in 0..1; null without a runtime. */
    fun progress(
        positionTicks: Long?,
        runtimeTicks: Long?,
    ): Float? {
        if (positionTicks == null || runtimeTicks == null || runtimeTicks <= 0) return null
        return (positionTicks.toDouble() / runtimeTicks).coerceIn(0.0, 1.0).toFloat()
    }

    /** "12:04 / 42:24", or "1:02:03 / 2:10:00" past an hour; null without a position. */
    fun position(
        positionTicks: Long?,
        runtimeTicks: Long?,
    ): String? {
        positionTicks ?: return null
        val pos = clock(positionTicks)
        return if (runtimeTicks != null && runtimeTicks > 0) "$pos / ${clock(runtimeTicks)}" else pos
    }

    private fun clock(ticks: Long): String = ClockFormat.elapsed(ticks / Ticks.PER_SECOND)

    /** The Details sheet, as label/value pairs. Nothing here is secret: no ids, tokens or addresses. */
    fun details(session: SessionInfoDto): List<Pair<AdminText, AdminText>> =
        buildList {
            fun row(
                label: AdminWord,
                value: AdminText,
            ) = add(words(label) to value)

            fun raw(
                label: AdminWord,
                value: String,
            ) = row(label, AdminText.Raw(value))

            session.userName?.let { raw(AdminWord.USER, it) }
            listOfNotNull(
                session.deviceName,
                session.client,
            ).distinct().joinToString(" · ").takeIf { it.isNotEmpty() }?.let { raw(AdminWord.DEVICE, it) }
            row(AdminWord.PLAY_MODE, PlayModes.of(session.transcodingInfo).words)
            PlayModes.detail(session).takeUnless { it.isEmpty }?.let { row(AdminWord.DETAIL, it) }
            ServerSummary.bitrate(session)?.let { raw(AdminWord.BITRATE, ServerSummary.mbps(it)) }
            session.transcodingInfo?.let { t ->
                val stream =
                    listOfNotNull(
                        t.container?.uppercase(Locale.US),
                        t.videoCodec?.uppercase(Locale.US),
                        t.audioCodec?.uppercase(Locale.US),
                        if (t.width != null && t.height != null) "${t.width}×${t.height}" else null,
                    ).joinToString(" · ")
                if (stream.isNotEmpty()) raw(AdminWord.SENDING, stream)
                // Only a video encode uses the GPU; a remux or audio conversion reports the type anyway.
                val encodesVideo = PlayModes.of(t) == PlayMode.CONVERTING_VIDEO
                if (encodesVideo && HardwareTranscoding.isOn(t.hardwareAccelerationType)) {
                    row(AdminWord.HARDWARE, HardwareTranscoding.label(t.hardwareAccelerationType))
                }
            }
            position(session.playState?.positionTicks, session.nowPlayingItem?.runTimeTicks)?.let { raw(AdminWord.POSITION, it) }
            if (session.playState?.isPaused == true) row(AdminWord.STATE, words(AdminWord.PAUSED))
            val control = if (session.supportsRemoteControl) AdminWord.YES else AdminWord.NOT_SUPPORTED_BY_APP
            row(AdminWord.REMOTE_CONTROL, words(control))
        }
}
