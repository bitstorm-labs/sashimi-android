package dev.bitstorm.sashimi.core.playback

/**
 * How much of a video may wait in memory. Media3 allows itself 125 MB and more,
 * all of it on the app's own heap, which on a cheap TV box is that size in full.
 */
object PlaybackMemory {
    private const val MB = 1024 * 1024L

    /** Left for everything else on the heap: the app uses some 30 MB while playing, and more on a long page. */
    private const val RESERVED = 96 * MB

    /** 2.6 seconds of a 100 Mbps film: more than Media3 waits for before it plays, also after a stall. */
    private const val LEAST = 32 * MB

    /** The heap may be large enough where the device itself has little to give. */
    private const val MOST_ON_LOW_MEMORY = 48 * MB

    /** The most bytes to load ahead, given the app's [heapLimit]. A normal phone's is never reached. */
    fun bufferLimit(
        heapLimit: Long,
        isLowOnMemory: Boolean,
    ): Int {
        val most = if (isLowOnMemory) MOST_ON_LOW_MEMORY else Int.MAX_VALUE.toLong()
        return (heapLimit - RESERVED).coerceAtLeast(LEAST).coerceAtMost(most).toInt()
    }

    /**
     * Whether a device has too little memory for decoration. Android's own flag
     * stops at 1 GB, and the cheap TV sticks have 1.5. Those with 2 report less than that,
     * but more than 1.5. Not Android 14's advertised size: it can be rounded up to the next power of two.
     * A [totalMemory] of 0 is not known.
     */
    fun isLow(
        totalMemory: Long,
        isLowRamDevice: Boolean,
    ): Boolean = isLowRamDevice || totalMemory in 1..1536 * MB
}
