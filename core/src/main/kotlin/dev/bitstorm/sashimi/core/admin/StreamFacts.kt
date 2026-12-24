package dev.bitstorm.sashimi.core.admin

import java.util.Locale

/** What a TV shows about one stream, as label and value. Nothing here is secret: no ids, tokens or addresses. */
object StreamFacts {
    fun of(session: SessionInfoDto): List<Pair<String, String>> {
        val item = session.nowPlayingItem
        val info = session.transcodingInfo
        val mode = PlayModes.of(info)
        val position = SessionTitles.position(session.playState?.positionTicks, item?.runTimeTicks)
        val paused = "Paused".takeIf { session.playState?.isPaused == true }
        val encodes = mode == PlayMode.CONVERTING_VIDEO
        return listOf(
            "Viewer" to session.userName,
            "Device" to joined(session.deviceName, StreamCards.whereLabel(session)),
            "App" to listOfNotNull(session.client, session.applicationVersion).joinToString(" "),
            "Progress" to joined(position, paused),
            "Play mode" to mode.label,
            "Why" to StreamCards.footerReason(session).takeIf { info != null },
            "Source video" to (PlayModes.videoStream(item)?.displayTitle ?: PlayModes.sourceFormat(item)),
            "Source audio" to PlayModes.audioStream(session)?.displayTitle,
            "Sent as" to info?.let(::sent),
            // Only a video encode uses it; the server names it for a copied picture too.
            "Hardware" to
                info?.hardwareAccelerationType?.takeIf { encodes && HardwareTranscoding.isOn(it) }?.let(HardwareTranscoding::label),
        ).mapNotNull { (label, value) -> value?.takeIf { it.isNotBlank() }?.let { label to it } }
    }

    private fun sent(info: TranscodingInfoDto): String =
        joined(
            StreamCards.resolutionLabel(info.width, info.height),
            info.videoCodec?.uppercase(Locale.US),
            info.audioCodec?.uppercase(Locale.US),
            info.bitrate?.takeIf { it > 0 }?.let(ServerSummary::mbps),
        )

    private fun joined(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }.joinToString(" · ")
}
