package dev.bitstorm.sashimi.core.settings

/**
 * The Maximum Bitrate list shared by every Sashimi app (plans/sashimi/2026-12-20-bitrate-ladder.md,
 * sashimi-android#349 B8). Values are bits per second; 0 is Auto.
 */
object BitrateLadder {
    val OPTIONS: Map<String, Int> =
        linkedMapOf(
            "Auto (measures your connection)" to 0,
            "4K · 120 Mbps" to 120_000_000,
            "4K · 80 Mbps" to 80_000_000,
            "1080p · 40 Mbps" to 40_000_000,
            "1080p · 20 Mbps" to 20_000_000,
            "720p · 8 Mbps" to 8_000_000,
            "480p · 4 Mbps" to 4_000_000,
            "720p · 2 Mbps" to 2_000_000,
            "480p · 1 Mbps" to 1_000_000,
            "360p · 720 kbps" to 720_000,
        )

    private const val FLOOR = 720_000

    /**
     * Maps a saved value onto the ladder, never raising anyone's cap: the nearest
     * option that is not higher, 720 kbps for anything below it. Exceptions: 3 Mbps
     * is already played as the 4 Mbps tier, and the old Unlimited (-1) becomes 120 Mbps.
     * 0 stays Auto.
     */
    fun normalize(saved: Int): Int =
        when {
            saved == 0 -> 0
            saved == AppSettings.UNLIMITED_BITRATE -> 120_000_000
            saved < 0 -> 0
            saved == 3_000_000 -> 4_000_000
            else -> OPTIONS.values.filter { it > 0 && it <= saved }.maxOrNull() ?: FLOOR
        }
}
