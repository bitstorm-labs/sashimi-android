package dev.bitstorm.sashimi.core.admin

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** How long ago a server timestamp is: now, or a number of minutes, hours or days. */
object RelativeTime {
    fun parse(raw: String?): Instant? =
        try {
            raw?.let { OffsetDateTime.parse(it).toInstant() }
        } catch (e: DateTimeParseException) {
            null
        }

    /** Empty when there is no timestamp. */
    fun short(
        raw: String?,
        now: Instant,
    ): AdminText = parse(raw)?.let { short(it, now) } ?: AdminText.EMPTY

    fun short(
        at: Instant,
        now: Instant,
    ): AdminText {
        val seconds = Duration.between(at, now).seconds
        return when {
            seconds < 60 -> words(AdminWord.NOW)
            seconds < 3600 -> words(AdminWord.AGE_MINUTES, count = (seconds / 60).toInt())
            seconds < 86_400 -> words(AdminWord.AGE_HOURS, count = (seconds / 3600).toInt())
            else -> words(AdminWord.AGE_DAYS, count = (seconds / 86_400).toInt())
        }
    }
}

/** An activity-log entry ready to show: text redacted, failures flagged. */
data class ActivityRow(
    val id: Long,
    val text: String,
    val detail: String?,
    val `when`: AdminText,
    val isFailure: Boolean,
    val kind: ActivityKind,
)

/** What an entry is about, for the colour of its dot. */
enum class ActivityKind { PLAYBACK, PEOPLE, SERVER, FAILURE }

object ActivityRows {
    fun isFailure(entry: ActivityLogEntryDto): Boolean =
        entry.type == "AuthenticationFailed" || entry.severity == "Error" || entry.severity == "Critical"

    fun of(
        entries: List<ActivityLogEntryDto>,
        now: Instant,
    ): List<ActivityRow> =
        entries.map { e ->
            ActivityRow(
                id = e.id,
                text = IpRedaction.redact(e.name).orEmpty(),
                detail = IpRedaction.redact(e.shortOverview ?: e.overview),
                `when` = RelativeTime.short(e.date, now),
                isFailure = isFailure(e),
                kind = kind(e),
            )
        }

    private fun kind(entry: ActivityLogEntryDto): ActivityKind {
        val type = entry.type.orEmpty()
        return when {
            isFailure(entry) -> ActivityKind.FAILURE
            "Playback" in type -> ActivityKind.PLAYBACK
            PEOPLE.any { type.startsWith(it) } -> ActivityKind.PEOPLE
            else -> ActivityKind.SERVER
        }
    }

    private val PEOPLE = listOf("Session", "User", "Authentication")
}

/** Whether the server has hardware transcoding set up, and by what name. */
object HardwareTranscoding {
    fun isOn(type: String?): Boolean = !type.isNullOrBlank() && !type.equals("none", ignoreCase = true)

    fun label(type: String?): AdminText = if (isOn(type)) AdminText.Raw(name(type.orEmpty())) else words(AdminWord.HARDWARE_OFF)

    private fun name(type: String): String =
        when {
            type == "qsv" -> "Intel Quick Sync"
            type == "nvenc" -> "NVIDIA NVENC"
            type == "vaapi" -> "VA-API"
            type == "amf" -> "AMD AMF"
            type == "videotoolbox" -> "VideoToolbox"
            type == "v4l2m2m" -> "V4L2"
            else -> type.replaceFirstChar { it.uppercase() }
        }
}

/** The library scan's last result, from the RefreshLibrary scheduled task. */
object LibraryScan {
    private const val KEY = "RefreshLibrary"

    fun isScan(task: ScheduledTaskDto): Boolean = task.key == KEY

    /** Whether the last scan went wrong. */
    fun hasFailed(tasks: List<ScheduledTaskDto>): Boolean =
        tasks
            .firstOrNull(::isScan)
            ?.lastExecutionResult
            ?.status in setOf("Failed", "Aborted")

    /** The status is the server's own word. */
    fun summary(
        tasks: List<ScheduledTaskDto>,
        now: Instant,
    ): AdminText? {
        val task = tasks.firstOrNull(::isScan) ?: return null
        val result = task.lastExecutionResult ?: return words(AdminWord.SCAN_NEVER_RUN)
        val status = result.status?.let(AdminText::Raw) ?: return words(AdminWord.SCAN_NEVER_RUN)
        val ago = RelativeTime.parse(result.endTimeUtc)?.let { RelativeTime.short(it, now) }
        return when (ago) {
            null -> status
            words(AdminWord.NOW) -> words(AdminWord.SCAN_JUST_NOW, status)
            else -> words(AdminWord.SCAN_AGO, status, ago)
        }
    }
}
