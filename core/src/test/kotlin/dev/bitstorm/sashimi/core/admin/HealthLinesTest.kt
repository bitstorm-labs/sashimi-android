package dev.bitstorm.sashimi.core.admin

import dev.bitstorm.sashimi.core.en
import dev.bitstorm.sashimi.core.model.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class HealthLinesTest {
    private val now = Instant.parse("2026-12-23T20:00:00Z")

    private fun task(
        name: String,
        status: String,
        key: String? = null,
    ) = ScheduledTaskDto(name = name, key = key, lastExecutionResult = TaskResultDto(status, "2026-12-23T16:00:00Z"))

    private fun health(
        tasks: List<ScheduledTaskDto> = emptyList(),
        storage: List<StorageRow> = emptyList(),
        hardware: String? = null,
    ) = HealthSnapshot(SystemInfoDto(), tasks, emptyList(), storage, hardware?.let(::EncodingOptionsDto))

    private fun lines(
        health: HealthSnapshot,
        sessions: List<SessionInfoDto> = emptyList(),
        limit: Int = 5,
    ) = HealthLines.of(health, sessions, now, limit).map { Triple(it.label.en, it.value.en, it.level) }

    private fun encoding(id: String) =
        SessionInfoDto(
            id = id,
            nowPlayingItem = BaseItemDto(id = id, name = id),
            transcodingInfo = TranscodingInfoDto(isVideoDirect = false, hardwareAccelerationType = "qsv"),
        )

    @Test
    fun `storage says what is free, or how full it is`() {
        assertEquals(
            listOf(
                Triple("Movies", "8.0 TB free of 40.0 TB", HealthLevel.GOOD),
                Triple("Shows", "90% full", HealthLevel.WARNING),
            ),
            lines(
                health(
                    storage =
                        listOf(
                            StorageRow(AdminText.Raw("Movies"), 32_000_000_000_000, 40_000_000_000_000),
                            StorageRow(AdminText.Raw("Shows"), 90, 100),
                        ),
                ),
            ),
        )
    }

    @Test
    fun `hardware transcoding is ready, in use or off`() {
        val name = "Hardware transcoding (Intel Quick Sync)"
        assertEquals(listOf(Triple(name, "Ready", HealthLevel.GOOD)), lines(health(hardware = "qsv")))
        assertEquals(listOf(Triple(name, "In use · 1 stream", HealthLevel.GOOD)), lines(health(hardware = "qsv"), listOf(encoding("a"))))
        assertEquals("In use · 2 streams", lines(health(hardware = "qsv"), listOf(encoding("a"), encoding("b"))).single().second)
        assertEquals(listOf(Triple("Hardware transcoding", "Off", HealthLevel.WARNING)), lines(health(hardware = "none")))
    }

    @Test
    fun `with too much to show, what is wrong stays`() {
        val health =
            health(
                tasks = listOf(task("Scan", "Completed", "RefreshLibrary"), task("Trickplay", "Failed"), task("Clean up", "Completed")),
                storage = List(5) { StorageRow(AdminText.Raw("Disk $it"), if (it == 4) 95 else 10, 100) },
                hardware = "qsv",
            )
        val shown = lines(health, limit = 4)
        assertEquals(4, shown.size)
        assertEquals(listOf("Disk 0", "Disk 1", "Disk 4", "Trickplay failed"), shown.map { it.first })
        assertEquals("4 h", shown.last().second)
    }
}
