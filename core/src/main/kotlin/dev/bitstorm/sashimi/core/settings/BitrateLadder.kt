package dev.bitstorm.sashimi.core.settings

/**
 * The Maximum Bitrate list shared by every Sashimi app (plans/sashimi/2026-12-20-bitrate-ladder.md,
 * sashimi-android#349 B8). Values are bits per second; 0 is Auto.
 */
object BitrateLadder {
    /**
     * One rung: [maxWidth] is the label's resolution as a real pixel-width cap,
     * null for the 4K rungs (20 Mbps and above never downscale).
     */
    data class Tier(
        val label: String,
        val bitrate: Int,
        val maxWidth: Int?,
    )

    /** Highest first. */
    val TIERS: List<Tier> =
        listOf(
            Tier("4K · 120 Mbps", 120_000_000, null),
            Tier("4K · 80 Mbps", 80_000_000, null),
            Tier("4K · 40 Mbps", 40_000_000, null),
            Tier("4K · 20 Mbps", 20_000_000, null),
            Tier("1080p · 8 Mbps", 8_000_000, 1920),
            Tier("720p · 4 Mbps", 4_000_000, 1280),
            Tier("720p · 2 Mbps", 2_000_000, 1280),
            Tier("480p · 1 Mbps", 1_000_000, 854),
            Tier("360p · 720 kbps", 720_000, 640),
        )

    val OPTIONS: Map<String, Int> =
        linkedMapOf("Auto (measures your connection)" to 0).apply {
            TIERS.forEach { put(it.label, it.bitrate) }
        }

    private const val FLOOR = 720_000

    /**
     * The width cap that goes with a bitrate cap: the highest rung not above it
     * (an in-between cap never gets a wider picture than its rung), 640 below the
     * floor, null for 20 Mbps and above. 0 or negative (Auto) is null.
     */
    fun maxWidth(bitrate: Int): Int? {
        if (bitrate <= 0) return null
        return (TIERS.firstOrNull { it.bitrate <= bitrate } ?: TIERS.last()).maxWidth
    }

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
