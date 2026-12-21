package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.settings.BitrateLadder

/**
 * Player Quality menu options: the shared Maximum Bitrate list ([BitrateLadder]),
 * same steps and same resolution caps (20 Mbps and above say 4K and never cap). Any non-
 * Auto pick forces a transcode at the given cap (so the cap visibly takes effect
 * even when the source would otherwise direct-play under it). Auto defers to the
 * Settings maxBitrate (0 = measured link, see [AutoBitrate]).
 *
 * The three low-bandwidth tiers exist so a weak remote link has something to
 * step down to: Plex played where Sashimi could not.
 */
enum class QualityOption(
    /** Resolution part of the label ("720p"); two tiers can share it. */
    val label: String,
    val maxBitrate: Int?,
    /**
     * Output width cap sent as a device-profile Width condition. Without this
     * the labels were cosmetic: MaxStreamingBitrate is a bitrate ceiling only,
     * so picking "720p" delivered 1080p at a lower bitrate.
     */
    val maxWidth: Int?,
    /** Shown under a "Low bandwidth" heading in the quality menu. */
    val lowBandwidth: Boolean = false,
) {
    AUTO("Auto", null, null),
    K4_120("4K", 120_000_000, null),
    K4_80("4K", 80_000_000, null),
    K4_40("4K", 40_000_000, null),
    K4_20("4K", 20_000_000, null),
    P1080("1080p", 8_000_000, 1920),
    P720("720p", 4_000_000, 1280),
    P720_LOW("720p", 2_000_000, 1280, lowBandwidth = true),
    P480("480p", 1_000_000, 854, lowBandwidth = true),
    P360("360p", 720_000, 640, lowBandwidth = true),
    ;

    /** A non-Auto pick forces a transcode. */
    val forcesTranscode: Boolean get() = this != AUTO

    /** Menu wording: "Auto", "720p · 8 Mbps", "360p · 720 kbps". */
    val menuLabel: String
        get() = maxBitrate?.let { "$label · ${BitrateLabel.of(it)}" } ?: label

    companion object {
        /** The lowest tier's bitrate; nothing steps below it. */
        val floorBitrate: Int = entries.mapNotNull { it.maxBitrate }.min()

        private val tiersDescending: List<QualityOption> =
            entries.filter { it.maxBitrate != null }.sortedByDescending { it.maxBitrate }

        /**
         * The tier to step down to from a stream running at [fromBitrate]
         * bits/second: the highest tier at or under half that rate, so each
         * recovery roughly halves the load on the link (120 → 40 → 20 → 8 → 4 → 2
         * → 1 Mbps → 720 kbps; a 9.5 Mbps Auto stream steps to 4 Mbps). Null at or
         * below the floor, where there is nothing left to try.
         */
        fun steppedDown(fromBitrate: Int): QualityOption? {
            if (fromBitrate <= floorBitrate) return null
            val half = fromBitrate / 2
            return tiersDescending.firstOrNull { (it.maxBitrate ?: Int.MAX_VALUE) <= half }
                ?: tiersDescending.last()
        }
    }
}

/** Viewer-facing bitrate text: "20 Mbps", "9.5 Mbps", "720 kbps". */
object BitrateLabel {
    fun of(bitsPerSecond: Int): String {
        if (bitsPerSecond < 1_000_000) return "${bitsPerSecond.coerceAtLeast(0) / 1000} kbps"
        val tenths = Math.round(bitsPerSecond / 100_000.0)
        return if (tenths % 10 == 0L) "${tenths / 10} Mbps" else "${tenths / 10}.${tenths % 10} Mbps"
    }

    /**
     * The quality in force, for the player: "Auto · 4 Mbps", "720p · 2 Mbps",
     * or plain "Auto" when the cap is effectively unlimited.
     */
    fun active(
        quality: QualityOption,
        capBitsPerSecond: Int,
    ): String =
        when {
            quality != QualityOption.AUTO -> quality.menuLabel
            capBitsPerSecond >= AutoBitrate.MAXIMUM_MEASURED_CAP -> "Auto"
            else -> "Auto · ${of(capBitsPerSecond)}"
        }
}

/**
 * Resolves the effective streaming bitrate cap. A per-session Quality override
 * wins; otherwise the Settings value. Ported from Swift
 * `PlaybackSelection.effectiveMaxBitrate`.
 *
 * Three distinct settings values, which is the part worth being careful about:
 *  - 0 (Auto) -> null, and the caller asks [AutoBitrate] for a measured cap
 *  - [AppSettings.UNLIMITED_BITRATE] -> [NO_CAP], an explicit "do not limit me",
 *    for a LAN where transcoding a 4K remux is pure waste
 *  - anything else -> that exact ceiling
 */
object BitrateResolver {
    /**
     * Effectively no ceiling. A concrete number rather than null because the
     * DeviceProfile field is non-nullable, and Jellyfin treats a value above any
     * real source bitrate as no constraint at all.
     */
    const val NO_CAP = 1_000_000_000

    fun effectiveMaxBitrate(
        sessionOverride: Int?,
        settingsMaxBitrate: Int,
    ): Int? {
        sessionOverride?.let { return it }
        return when {
            settingsMaxBitrate == AppSettings.UNLIMITED_BITRATE -> NO_CAP
            settingsMaxBitrate > 0 -> settingsMaxBitrate
            else -> null
        }
    }
}

/**
 * The Auto cap, ported from the Apple client's `PlaybackSelection`: the
 * measured link with headroom, or a default keyed on where the server is when
 * nothing has been measured yet.
 *
 * The old Android Auto was a constant 20 Mbps. On a LAN that needlessly
 * transcoded 4K remuxes; on a weak remote link it asked for five times what
 * the connection carried and there was no way down.
 */
object AutoBitrate {
    /**
     * Unmeasured, server on the local network: assume fast. A failed probe is
     * not evidence of a slow link, and a LAN path is fast until proven otherwise.
     */
    const val UNMEASURED_LOCAL_CAP = 100_000_000

    /**
     * Unmeasured, server reached over the internet on an unmetered link: 20
     * Mbps (4K), the same starting point as the Apple client. 4 Mbps here
     * left the first remote title of a session at 480p until a probe and a
     * 16 MB throughput reading landed; a link that can't hold 20 stalls and
     * Auto steps down on the player's failure signal.
     */
    const val UNMEASURED_REMOTE_CAP = 20_000_000

    /** Unmeasured on mobile data or a metered hotspot: 4 Mbps (720p). Spending data is not the player's call. */
    const val UNMEASURED_METERED_CAP = 4_000_000

    /** Fraction of the measured bandwidth to request: headroom for overhead and other traffic. */
    const val MEASURED_HEADROOM = 0.85

    const val MAXIMUM_MEASURED_CAP = 100_000_000

    /** A badly timed probe must not pin quality below the lowest tier. */
    val MINIMUM_MEASURED_CAP: Int = QualityOption.floorBitrate

    fun cap(
        measuredBitrate: Int?,
        isLocalServer: Boolean,
        metered: Boolean = false,
    ): Int {
        if (measuredBitrate == null || measuredBitrate <= 0) {
            return when {
                isLocalServer -> UNMEASURED_LOCAL_CAP
                metered -> UNMEASURED_METERED_CAP
                else -> UNMEASURED_REMOTE_CAP
            }
        }
        val withHeadroom = (measuredBitrate * MEASURED_HEADROOM).toInt()
        return withHeadroom.coerceIn(MINIMUM_MEASURED_CAP, MAXIMUM_MEASURED_CAP)
    }

    /**
     * Width to pair with a bitrate cap when no resolution tier was picked. A
     * cap alone is only a ceiling: with no width condition the server re-encodes
     * at the source resolution, so a 4K source capped at 2 Mbps is a blocky 4K
     * encode rather than a watchable 720p one. The ladder's width for the cap:
     * null from 20 Mbps up, where 4K is plausible and nothing is downscaled.
     */
    fun maxWidth(capBitsPerSecond: Int): Int? = BitrateLadder.maxWidth(capBitsPerSecond)

    /**
     * Whether the server's transcode reasons mean the VIDEO is re-encoded, as
     * opposed to a remux or an audio-only conversion where the video is copied
     * and a width condition would force a needless encode.
     */
    fun reencodesVideo(transcodeReasons: List<String>?): Boolean =
        transcodeReasons.orEmpty().any { reason ->
            reason.startsWith("Video") ||
                reason == "ContainerBitrateExceedsLimit" ||
                reason == "InterlacedVideoNotSupported" ||
                reason == "AnamorphicVideoNotSupported" ||
                reason == "RefFramesNotSupported" ||
                reason == "DirectPlayError"
        }

    /**
     * Second-pass width for an Auto negotiation that came back as a video
     * re-encode: the first request carries no width (a width condition also
     * applies to direct play, and would push a 4K source that fits under the
     * cap down to 1080p), so the re-encode would run at the source resolution.
     * Null when the video is only copied, when the cap needs no downscale, or
     * when the source is already that narrow.
     */
    fun reencodeWidth(
        capBitsPerSecond: Int,
        sourceWidth: Int?,
        transcodeReasons: List<String>?,
    ): Int? {
        if (!reencodesVideo(transcodeReasons)) return null
        val width = maxWidth(capBitsPerSecond) ?: return null
        if (sourceWidth == null || sourceWidth <= width) return null
        return width
    }
}

/**
 * Whether a server is reached over the local network, from its URL host. This
 * is what separates "the probe has not landed" from "the link is slow" without
 * a measurement. Loopback, RFC 1918, link-local and unique-local addresses,
 * `.local` names and single-label hostnames never resolve anywhere but the LAN.
 * A Tailscale (100.64/10) or public address counts as remote: it may well be
 * relayed over a weak link, which is exactly the case that needs the
 * conservative default.
 */
object ServerLocality {
    fun isLocal(serverUrl: String?): Boolean {
        val host = hostOf(serverUrl)?.lowercase()?.trim('[', ']') ?: return false
        if (host.isEmpty()) return false
        if (host.contains(':')) return host == "::1" || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")
        if (host == "localhost" || host.endsWith(".local")) return true
        ipv4Octets(host)?.let { return isPrivateIpv4(it) }
        return !host.contains('.')
    }

    private fun hostOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val afterScheme = url.substringAfter("://", url)
        val authority = afterScheme.substringBefore('/').substringAfterLast('@')
        // IPv6 literal: [::1]:8096
        if (authority.startsWith("[")) return authority.substringBefore(']').removePrefix("[")
        return authority.substringBefore(':')
    }

    private fun ipv4Octets(host: String): List<Int>? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = parts.map { it.toIntOrNull() ?: return null }
        return octets.takeIf { o -> o.all { it in 0..255 } }
    }

    private fun isPrivateIpv4(o: List<Int>): Boolean =
        when {
            o[0] == 127 || o[0] == 10 -> true
            o[0] == 192 && o[1] == 168 -> true
            o[0] == 169 && o[1] == 254 -> true
            o[0] == 172 && o[1] in 16..31 -> true
            else -> false
        }
}
