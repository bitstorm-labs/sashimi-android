package dev.bitstorm.sashimi.core.admin

import java.util.Locale

/** What a TV shows about one stream, as label and value. Nothing here is secret: no ids, tokens or addresses. */
object StreamFacts {
    fun of(session: SessionInfoDto): List<Pair<AdminText, AdminText>> {
        val item = session.nowPlayingItem
        val info = session.transcodingInfo
        val mode = PlayModes.of(info)
        val position = SessionTitles.position(session.playState?.positionTicks, item?.runTimeTicks)
        val paused = words(AdminWord.PAUSED).takeIf { session.playState?.isPaused == true }
        val encodes = mode == PlayMode.CONVERTING_VIDEO
        return listOf(
            AdminWord.VIEWER to raw(session.userName),
            AdminWord.DEVICE to joined(raw(session.deviceName), StreamCards.whereLabel(session)),
            AdminWord.APP to raw(listOfNotNull(session.client, session.applicationVersion).joinToString(" ")),
            AdminWord.PROGRESS to joined(raw(position), paused),
            AdminWord.PLAY_MODE to mode.words,
            AdminWord.WHY to StreamCards.footerReason(session).takeIf { info != null },
            AdminWord.SOURCE_VIDEO to raw(PlayModes.videoStream(item)?.displayTitle ?: PlayModes.sourceFormat(item)),
            AdminWord.SOURCE_AUDIO to raw(PlayModes.audioStream(session)?.displayTitle),
            AdminWord.SENT_AS to info?.let(::sent),
            // Only a video encode uses it; the server names it for a copied picture too.
            AdminWord.HARDWARE to
                info?.hardwareAccelerationType?.takeIf { encodes && HardwareTranscoding.isOn(it) }?.let(HardwareTranscoding::label),
        ).mapNotNull { (label, value) ->
            value?.takeUnless { it is AdminText.Raw && it.value.isBlank() }?.let { words(label) to it }
        }
    }

    private fun sent(info: TranscodingInfoDto): AdminText =
        joined(
            raw(StreamCards.resolutionLabel(info.width, info.height)),
            raw(info.videoCodec?.uppercase(Locale.US)),
            raw(info.audioCodec?.uppercase(Locale.US)),
            raw(info.bitrate?.takeIf { it > 0 }?.let(ServerSummary::mbps)),
        )

    private fun raw(value: String?): AdminText = value?.takeIf { it.isNotBlank() }?.let(AdminText::Raw) ?: AdminText.EMPTY

    private fun joined(vararg parts: AdminText?): AdminText = AdminText.join(parts.filterNotNull())
}
