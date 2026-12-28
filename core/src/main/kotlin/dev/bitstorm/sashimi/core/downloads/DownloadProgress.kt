package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.time.Ticks
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * Progress for a download whose size may not be known.
 *
 * A transcoded download has no Content-Length (Jellyfin streams the encode as
 * it is produced), so the old row could only say "Downloading…" with an
 * indeterminate spinner for the whole of a long encode. The total is estimated
 * instead from what the tier asks the server for: (video + audio bitrate) ×
 * runtime, with the video part capped at the source's own video bitrate when
 * known (Jellyfin never encodes above the source). An estimate is marked "~",
 * never reads 100% before the file is actually complete, and grows when the
 * bytes received pass it.
 */
object DownloadProgress {
    /** The most an estimate-based download can read before it completes. */
    const val MAX_ESTIMATED_FRACTION = 0.99

    /**
     * Estimated file size in bytes for a transcoded [quality], or null for
     * Original (which reports its real size) or when the runtime is unknown.
     */
    fun estimatedTotalBytes(
        quality: DownloadQuality,
        runTimeTicks: Long?,
        sourceVideoBitrate: Long? = null,
    ): Long? {
        val encode = quality.encode ?: return null
        val seconds = (runTimeTicks ?: return null) / Ticks.PER_SECOND.toDouble()
        if (seconds <= 0) return null
        val video = sourceVideoBitrate?.takeIf { it > 0 }?.coerceAtMost(encode.videoBitrate.toLong()) ?: encode.videoBitrate.toLong()
        val bits = (video + encode.audioBitrate) * seconds
        return (bits / 8).roundToLong()
    }

    data class Snapshot(
        /** 0..1; capped at [MAX_ESTIMATED_FRACTION] while [isEstimate]. */
        val fraction: Double,
        val totalBytes: Long,
        val isEstimate: Boolean,
    )

    /**
     * @param reportedTotal the real total from Content-Length, or <= 0 when unknown.
     * @param estimatedTotal from [estimatedTotalBytes]; null when there is none.
     * @return null when neither total exists (an honest indeterminate bar).
     */
    fun snapshot(
        receivedBytes: Long,
        reportedTotal: Long,
        estimatedTotal: Long?,
    ): Snapshot? {
        if (reportedTotal > 0) {
            return Snapshot((receivedBytes.toDouble() / reportedTotal).coerceIn(0.0, 1.0), reportedTotal, isEstimate = false)
        }
        val estimate = estimatedTotal?.takeIf { it > 0 } ?: return null
        // Received bytes passed the estimate: the encode is bigger than the
        // tier's nominal rate (VBR peaks, a long runtime). Grow the estimate
        // so the bar sits at the cap instead of running past it.
        val total = maxOf(estimate, ceil(receivedBytes / MAX_ESTIMATED_FRACTION).toLong())
        val fraction = (receivedBytes.toDouble() / total).coerceIn(0.0, MAX_ESTIMATED_FRACTION)
        return Snapshot(fraction, total, isEstimate = true)
    }

    /**
     * What the Downloads row tells: "43% · 182 MB of ~420 MB · 3.1 MB/s · about 1 min left".
     * Parts with no data are null; with no total at all there is only what has arrived and the rate.
     */
    fun line(
        receivedBytes: Long,
        snapshot: Snapshot?,
        bytesPerSecond: Long?,
    ): Line {
        val rate = bytesPerSecond?.takeIf { it > 0 }
        return Line(
            receivedBytes = receivedBytes,
            percent = snapshot?.let { (it.fraction * 100).toInt() },
            totalBytes = snapshot?.totalBytes,
            isEstimate = snapshot?.isEstimate == true,
            bytesPerSecond = rate,
            timeLeft =
                if (rate != null && snapshot != null) {
                    timeLeft((snapshot.totalBytes - receivedBytes).coerceAtLeast(0) / rate)
                } else {
                    null
                },
        )
    }

    data class Line(
        val receivedBytes: Long,
        val percent: Int?,
        val totalBytes: Long?,
        val isEstimate: Boolean,
        val bytesPerSecond: Long?,
        val timeLeft: TimeLeft?,
    )

    /** Roughly how long is left. */
    sealed interface TimeLeft {
        data object UnderAMinute : TimeLeft

        data class Minutes(
            val minutes: Long,
        ) : TimeLeft

        data class Hours(
            val hours: Long,
            val minutes: Long,
        ) : TimeLeft
    }

    fun timeLeft(seconds: Long): TimeLeft =
        when {
            seconds < 60 -> TimeLeft.UnderAMinute
            seconds < 90 -> TimeLeft.Minutes(1)
            seconds < 3600 -> TimeLeft.Minutes((seconds + 30) / 60)
            else -> TimeLeft.Hours(seconds / 3600, (seconds % 3600 + 30) / 60)
        }

    /** The one file size: decimal units, matching the iOS ByteCountFormatter .file style ("182 MB", "1.2 GB"). */
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 MB"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1000 && unit < units.lastIndex) {
            value /= 1000
            unit++
        }
        return String.format(Locale.getDefault(), if (value >= 100 || unit == 0) "%.0f %s" else "%.1f %s", value, units[unit])
    }
}

/**
 * Smoothed transfer rate from (bytes so far, time) samples. Exponentially
 * weighted so one slow or fast second does not swing the ETA. Clock-free: the
 * caller passes timestamps, so it is unit tested.
 */
class TransferRate(
    private val smoothing: Double = 0.3,
) {
    private var lastBytes = -1L
    private var lastMs = 0L
    private var rate: Double? = null

    fun sample(
        totalBytes: Long,
        nowMs: Long,
    ): Long? {
        if (lastBytes >= 0 && nowMs > lastMs && totalBytes >= lastBytes) {
            val instant = (totalBytes - lastBytes) * 1000.0 / (nowMs - lastMs)
            rate = rate?.let { it + smoothing * (instant - it) } ?: instant
        }
        lastBytes = totalBytes
        lastMs = nowMs
        return rate?.roundToLong()
    }
}

/** What a download is doing right now, beyond its persisted status. In memory only. */
enum class DownloadPhase {
    /** A previous attempt was interrupted and this one is starting again. */
    RETRYING,

    /**
     * A transcoded download was interrupted and restarted from the beginning:
     * the server cannot resume a live encode by byte range, so the bytes
     * already received are discarded.
     */
    RESTARTING,

    /** The server is making the video; there is nothing to fetch until it has. */
    PREPARING_ON_SERVER,

    /** The server gave up on the video, and is asked for it again in a while. */
    PREPARING_AGAIN,
}

/** What an in-flight row in the Downloads screen says, from its row and live state. Pure. */
data class ActiveDownloadText(
    val status: Status,
    /** A retry or restart, explained on a second line; null when there is nothing to explain. */
    val note: DownloadPhase?,
    /** Determinate bar position, or null for an indeterminate bar (or none before the download starts). */
    val fraction: Float?,
) {
    sealed interface Status {
        data object Queued : Status

        data object PreparingOnServer : Status

        data object PreparingAgain : Status

        data object Retrying : Status

        data object Preparing : Status

        /** [downloadedBytes] is what has arrived, for one that had begun. */
        data class Waiting(
            val wait: DownloadWait,
            val downloadedBytes: Long? = null,
        ) : Status

        data class Transfer(
            val line: DownloadProgress.Line,
        ) : Status
    }

    companion object {
        fun of(
            row: DownloadedItemEntity,
            live: LiveTransfer?,
            wait: DownloadWait?,
        ): ActiveDownloadText {
            val known = row.progress.takeIf { it >= 0 }?.toFloat()
            val note = live?.phase?.takeIf { it == DownloadPhase.RESTARTING || it == DownloadPhase.RETRYING }
            return when (row.downloadStatus) {
                DownloadStatus.QUEUED ->
                    ActiveDownloadText(
                        when {
                            wait != null -> Status.Waiting(wait)
                            live?.phase == DownloadPhase.PREPARING_ON_SERVER -> Status.PreparingOnServer
                            live?.phase == DownloadPhase.PREPARING_AGAIN -> Status.PreparingAgain
                            else -> Status.Queued
                        },
                        note,
                        known,
                    )
                DownloadStatus.PREPARING ->
                    ActiveDownloadText(
                        when {
                            wait != null -> Status.Waiting(wait)
                            live?.phase == DownloadPhase.RETRYING -> Status.Retrying
                            else -> Status.Preparing
                        },
                        note,
                        known,
                    )
                else -> {
                    // A tier Jellyfin converts never has a real Content-Length, so
                    // its total is always the estimate (marked "~"). One that a Plex
                    // server has prepared is a file, and has.
                    val isEstimate = row.downloadQuality.encode != null && live?.hasRealSize != true
                    val snapshot =
                        if (known != null && row.totalBytes > 0) {
                            DownloadProgress.Snapshot(known.toDouble(), row.totalBytes, isEstimate = isEstimate)
                        } else {
                            null
                        }
                    val status =
                        if (wait != null) {
                            Status.Waiting(wait, row.downloadedBytes)
                        } else {
                            Status.Transfer(DownloadProgress.line(row.downloadedBytes, snapshot, live?.bytesPerSecond))
                        }
                    ActiveDownloadText(status, note, snapshot?.fraction?.toFloat())
                }
            }
        }
    }
}

/** The live (not persisted) state the Downloads screen shows for an in-flight download. */
data class LiveTransfer(
    val bytesPerSecond: Long? = null,
    val phase: DownloadPhase? = null,
    /** The total came from the server, whatever the quality. */
    val hasRealSize: Boolean = false,
)
