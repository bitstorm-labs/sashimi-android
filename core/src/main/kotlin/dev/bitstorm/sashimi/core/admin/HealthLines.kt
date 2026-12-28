package dev.bitstorm.sashimi.core.admin

import dev.bitstorm.sashimi.core.downloads.DownloadProgress
import java.time.Instant
import kotlin.math.roundToInt

enum class HealthLevel { GOOD, WARNING, BAD }

data class HealthLine(
    val label: AdminText,
    val value: AdminText,
    val level: HealthLevel,
)

/** The server's health in a few lines: storage, the library scan, failed tasks and hardware transcoding. */
object HealthLines {
    private val FAILED = setOf("Failed", "Aborted")

    /** No more than [limit]; what is wrong is never among those left out while something that is fine stays. */
    fun of(
        health: HealthSnapshot,
        sessions: List<SessionInfoDto>,
        now: Instant,
        limit: Int,
    ): List<HealthLine> {
        val lines =
            storage(health) + listOfNotNull(scan(health, now)) + failedTasks(health, now) + listOfNotNull(hardware(health, sessions))
        if (lines.size <= limit) return lines
        val kept = lines.sortedByDescending { it.level }.take(limit)
        return lines.filter { it in kept }
    }

    private fun storage(health: HealthSnapshot) =
        health.storage.map { row ->
            val value =
                if (row.isWarning) {
                    words(AdminWord.STORAGE_PERCENT_FULL, count = ((row.fraction ?: 0.0) * 100).roundToInt())
                } else {
                    words(
                        AdminWord.STORAGE_FREE_OF,
                        AdminText.Raw(DownloadProgress.formatBytes(row.totalBytes - row.usedBytes)),
                        AdminText.Raw(DownloadProgress.formatBytes(row.totalBytes)),
                    )
                }
            HealthLine(row.label, value, if (row.isWarning) HealthLevel.WARNING else HealthLevel.GOOD)
        }

    private fun scan(
        health: HealthSnapshot,
        now: Instant,
    ) = LibraryScan.summary(health.tasks, now)?.let { summary ->
        HealthLine(
            words(AdminWord.LIBRARY_SCAN),
            summary,
            if (LibraryScan.hasFailed(health.tasks)) HealthLevel.BAD else HealthLevel.GOOD,
        )
    }

    private fun failedTasks(
        health: HealthSnapshot,
        now: Instant,
    ) = health.tasks
        .filter { it.lastExecutionResult?.status in FAILED && !LibraryScan.isScan(it) }
        .map {
            HealthLine(
                words(AdminWord.TASK_FAILED, AdminText.Raw(it.name)),
                RelativeTime.short(it.lastExecutionResult?.endTimeUtc, now),
                HealthLevel.BAD,
            )
        }

    private fun hardware(
        health: HealthSnapshot,
        sessions: List<SessionInfoDto>,
    ): HealthLine? {
        val type = (health.encoding ?: return null).hardwareAccelerationType
        if (!HardwareTranscoding.isOn(type)) {
            return HealthLine(words(AdminWord.HARDWARE_TRANSCODING), words(AdminWord.HARDWARE_OFF), HealthLevel.WARNING)
        }
        val inUse = ServerSummary.playing(sessions).count(StreamCards::isHardware)
        val value =
            if (inUse == 0) words(AdminWord.HARDWARE_READY) else words(AdminWord.HARDWARE_IN_USE, count = inUse)
        val label = words(AdminWord.HARDWARE_TRANSCODING_NAMED, HardwareTranscoding.label(type))
        return HealthLine(label, value, HealthLevel.GOOD)
    }
}
